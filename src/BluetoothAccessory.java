// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.UUID;

/** One foreground, user-selected Battery Service read. No scan, writes, subscriptions or history. */
final class BluetoothAccessory extends BluetoothGattCallback {
    private static final UUID SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final int REQUEST = 0x414b;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static BluetoothAccessory current;
    private static final String DENIED = "Allow Nearby devices to read a battery.";
    private static final String FAILED = "Could not read the battery. Check the accessory and retry.";
    private static final String UNSUPPORTED = "This accessory has no readable Bluetooth battery level.";

    // The connection publisher can read this on a worker. No name, address or device reference.
    private static final class Report {
        final String line;
        final long until;
        Report(String line, long lifetime) {
            this.line = line;
            until = SystemClock.elapsedRealtime() + lifetime;
        }
    }
    private static volatile Report latest;
    private static final Runnable expire = () -> {
        latest = null;
        Connections.changed();
    };

    static String status() {
        Report sample = latest;
        return sample != null && SystemClock.elapsedRealtime() < sample.until ? sample.line : "";
    }

    private static void publish(String text, long ttl) {
        MAIN.removeCallbacks(expire);
        latest = text == null ? null : new Report("Accessory battery · " + text, ttl);
        if (latest != null) MAIN.postDelayed(expire, ttl);
        Connections.changed();
    }

    private final Activity owner;
    private AlertDialog dialog;
    private BluetoothGatt client;
    private boolean awaitingGrant, discovering, requested, reading, finished;
    private final Runnable timeout = () -> fail("Battery check timed out. Keep the accessory nearby and retry.");
    private final Runnable dismiss = this::close;

    private BluetoothAccessory(Activity a) { owner = a; }

    private boolean visible() {
        KeyguardManager lock = owner.getSystemService(KeyguardManager.class);
        return current == this && !owner.isDestroyed() && !owner.isFinishing()
                && !owner.isInPictureInPictureMode() && lock != null && !lock.isKeyguardLocked();
    }

    private boolean permitted() {
        return Build.VERSION.SDK_INT < 31 || owner.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    static void choose(Activity a) {
        if (!a.hasWindowFocus() || current != null) return;
        BluetoothAccessory session = new BluetoothAccessory(a);
        current = session;
        if (!session.visible()) { session.close(); return; }
        if (session.permitted()) { session.picker(); return; }
        session.dialog = new AlertDialog.Builder(a)
                .setTitle("Read accessory battery")
                .setMessage("Allow Nearby devices to list paired accessories. You choose which battery to read. "
                        + "AIOS shares the percentage with Link for 90 seconds and saves no pairing history.")
                .setPositiveButton("Continue", (d, i) -> {
                    if (!session.visible()) { session.close(); return; }
                    session.awaitingGrant = true;
                    try {
                        a.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST);
                    } catch (RuntimeException denied) {
                        session.fail(DENIED);
                    }
                })
                .setNegativeButton(android.R.string.cancel, (d, i) -> session.close())
                .setOnCancelListener(d -> session.close()).show();
    }

    static void permission(Activity a, int code, int[] results) {
        BluetoothAccessory session = current;
        if (code != REQUEST || session == null || session.owner != a || !session.awaitingGrant) return;
        session.awaitingGrant = false;
        if (!session.visible()) { session.close(); return; }
        if (results != null && results.length == 1 && results[0] == PackageManager.PERMISSION_GRANTED
                && session.permitted()) session.picker();
        else session.fail(DENIED);
    }

    static void stop(Activity a) {
        if (current != null && current.owner == a) current.close();
    }

    private AlertDialog progress(String message) {
        return new AlertDialog.Builder(owner).setTitle("Accessory battery").setMessage(message)
                .setNegativeButton(android.R.string.cancel, (d, i) -> close())
                .setOnCancelListener(d -> close()).show();
    }

    private void picker() {
        dialog = progress("Checking paired accessories…");
        MAIN.postDelayed(timeout, 8_000);
        new Thread(() -> {
            ArrayList<BluetoothDevice> devices = new ArrayList<>();
            ArrayList<String> labels = new ArrayList<>();
            try {
                BluetoothManager manager = owner.getSystemService(BluetoothManager.class);
                BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
                if (adapter == null || !adapter.isEnabled()) {
                    MAIN.post(() -> fail(adapter == null ? "Bluetooth unavailable." : "Turn on Bluetooth and retry."));
                    return;
                }
                for (BluetoothDevice device : adapter.getBondedDevices()) {
                    int type = device.getType();
                    if (type != BluetoothDevice.DEVICE_TYPE_LE && type != BluetoothDevice.DEVICE_TYPE_DUAL) continue;
                    String name = device.getName();
                    name = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").trim();
                    devices.add(device);
                    labels.add(name.isEmpty() ? "Paired accessory " + devices.size() : name);
                }
                MAIN.post(() -> select(devices, labels));
            } catch (RuntimeException error) {
                MAIN.post(() -> fail(error instanceof SecurityException ? DENIED : FAILED));
            }
        }, "AIOS paired accessories").start();
    }

    private void select(ArrayList<BluetoothDevice> devices, ArrayList<String> labels) {
        if (current != this || finished) return;
        if (!visible()) { close(); return; }
        MAIN.removeCallbacks(timeout);
        if (devices.isEmpty()) { fail("Pair a Bluetooth LE accessory in Android first."); return; }
        dialog.dismiss();
        dialog = new AlertDialog.Builder(owner).setTitle("Choose a paired accessory")
                .setSingleChoiceItems(labels.toArray(new String[0]), -1,
                        (d, index) -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true))
                .setPositiveButton("Read battery", (d, i) -> {
                    int index = ((AlertDialog) d).getListView().getCheckedItemPosition();
                    if (index < 0 || index >= devices.size()) { close(); return; }
                    connect(devices.get(index));
                })
                .setNegativeButton(android.R.string.cancel, (d, i) -> close())
                .setOnCancelListener(d -> close()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }

    private void connect(BluetoothDevice device) {
        if (!visible()) { close(); return; }
        if (!permitted()) { fail(DENIED); return; }
        dialog = progress("Reading the selected battery…");
        publish("Reading…", 18_000);
        reading = true;
        MAIN.postDelayed(timeout, 18_000);
        try {
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                fail("Accessory no longer paired.");
                return;
            }
            client = device.connectGatt(owner.getApplicationContext(), false, this, BluetoothDevice.TRANSPORT_LE);
            if (client == null) fail(FAILED);
        } catch (RuntimeException error) {
            fail(error instanceof SecurityException ? DENIED : FAILED);
        }
    }

    // Android may deliver callbacks from a binder thread or after closing the client.
    private boolean active(BluetoothGatt gatt) {
        if (gatt != client || current != this || !reading || finished) return false;
        if (!visible()) { close(); return false; }
        if (!permitted()) { fail(DENIED); return false; }
        return true;
    }

    @Override public void onConnectionStateChange(BluetoothGatt gatt, int status, int state) {
        MAIN.post(() -> {
            if (!active(gatt)) return;
            if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                fail(FAILED);
            } else if (state == BluetoothProfile.STATE_CONNECTED && !discovering) {
                discovering = true;
                try {
                    if (!gatt.discoverServices()) fail(FAILED);
                } catch (RuntimeException error) {
                    fail(error instanceof SecurityException ? DENIED : FAILED);
                }
            }
        });
    }

    @Override public void onServicesDiscovered(BluetoothGatt gatt, int status) {
        MAIN.post(() -> {
            if (!active(gatt) || !discovering || requested) return;
            if (status != BluetoothGatt.GATT_SUCCESS) { fail(FAILED); return; }
            try {
                for (BluetoothGattService service : gatt.getServices()) {
                    if (!SERVICE.equals(service.getUuid())) continue;
                    BluetoothGattCharacteristic level = service.getCharacteristic(LEVEL);
                    if (level != null && (level.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        requested = true;
                        if (!gatt.readCharacteristic(level)) fail(FAILED);
                        return;
                    }
                }
                fail(UNSUPPORTED);
            } catch (RuntimeException error) {
                fail(error instanceof SecurityException ? DENIED : FAILED);
            }
        });
    }

    @Override public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic level,
                                                byte[] bytes, int status) {
        int percent = bytes == null || bytes.length != 1 ? -1 : bytes[0] & 0xff;
        MAIN.post(() -> {
            if (!active(gatt) || !requested) return;
            if (status != BluetoothGatt.GATT_SUCCESS || percent < 0 || percent > 100
                    || level == null || !LEVEL.equals(level.getUuid()) || level.getService() == null
                    || !SERVICE.equals(level.getService().getUuid())) { fail(FAILED); return; }
            finish(percent + "%", true);
        });
    }

    @SuppressWarnings("deprecation")
    @Override public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic level, int status) {
        onCharacteristicRead(gatt, level, level == null ? null : level.getValue(), status);
    }

    private void release() {
        MAIN.removeCallbacks(timeout);
        BluetoothGatt gatt = client;
        client = null;
        if (gatt == null) return;
        try { gatt.disconnect(); } catch (RuntimeException ignored) {}
        try { gatt.close(); } catch (RuntimeException ignored) {}
    }

    private void fail(String reason) { finish(reason, false); }

    private void finish(String result, boolean success) {
        if (current != this || finished) return;
        if (!visible()) { close(); return; }
        finished = true;
        release();
        long ttl = success ? 90_000 : 20_000;
        publish(result, ttl);
        if (dialog != null) dialog.dismiss();
        dialog = new AlertDialog.Builder(owner).setTitle("Accessory battery")
                .setMessage(success ? result + " · Available to Link for 90 seconds." : result)
                .setPositiveButton(android.R.string.ok, null).setOnDismissListener(d -> close()).show();
        MAIN.postDelayed(dismiss, ttl);
    }

    private void close() {
        if (current != this) return;
        current = null;
        MAIN.removeCallbacks(dismiss);
        release();
        if (reading && !finished) publish(null, 0);
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }
}
