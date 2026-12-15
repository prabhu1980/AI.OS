// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Telephony;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/** Foreground-only carrier delivery. Independent of notification previews and their consent. */
final class CarrierSms extends BroadcastReceiver {
    private static final int REQUEST = 0x414e;
    private static final String SMS = Telephony.Sms.Intents.SMS_RECEIVED_ACTION;
    private static final String PERMISSION = Manifest.permission.RECEIVE_SMS;
    private static final int MAX_PARTS = 16;
    private static volatile CarrierSms active;
    private static WeakReference<Control> displayed = new WeakReference<>(null);
    private final MainActivity owner;

    private CarrierSms(MainActivity owner) { this.owner = owner; }

    private static SharedPreferences preferences(Context c) {
        return c.getSharedPreferences("aios-carrier-sms", Context.MODE_PRIVATE);
    }

    private static boolean optedIn(Context c) {
        return preferences(c).getBoolean("enabled", false);
    }

    private static boolean granted(Context c) {
        return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean visible(Activity a) {
        if (a.isFinishing() || a.isDestroyed() || a.isInPictureInPictureMode() || !a.hasWindowFocus())
            return false;
        KeyguardManager lock = a.getSystemService(KeyguardManager.class);
        PowerManager power = a.getSystemService(PowerManager.class);
        return power != null && power.isInteractive() && lock != null
                && !lock.isDeviceLocked() && !lock.isKeyguardLocked();
    }

    private static boolean eligible(MainActivity a) {
        return optedIn(a) && granted(a) && visible(a)
                && Device.current(a) == Device.PHONE && RadioLink.smsReady();
    }

    /** Check again on the modem worker immediately before forwarding, including each segment. */
    static boolean allowed(MainActivity a) {
        CarrierSms current = active;
        return current != null && current.owner == a && eligible(a) && active == current;
    }

    /** Called on the main thread on resume, focus and WMS subscription changes. */
    static void reconcile(MainActivity a, boolean clientReady) {
        Control control = displayed.get();
        if (control != null) control.refresh();
        if (a == null) return; // Sync is visible, without a resumed guest panel.
        if (!clientReady || !eligible(a)) { pause(a); return; }
        CarrierSms current = active;
        if (current != null) {
            if (current.owner == a) return;
            pause(current.owner);
        }
        CarrierSms receiver = new CarrierSms(a);
        IntentFilter filter = new IntentFilter(SMS);
        // Telephony can run under a separate privileged UID. Require its signature-level
        // sender permission as well as the protected action. Never claim the default SMS role.
        try {
            if (Build.VERSION.SDK_INT >= 33)
                a.registerReceiver(receiver, filter, Manifest.permission.BROADCAST_SMS, null,
                        Context.RECEIVER_EXPORTED);
            else a.registerReceiver(receiver, filter, Manifest.permission.BROADCAST_SMS, null);
            active = receiver;
        } catch (SecurityException unavailable) {
            // A restricted installer or device policy can prohibit SMS reception.
        }
    }

    static void pause(MainActivity a) {
        CarrierSms current = active;
        if (current == null || current.owner != a) return;
        active = null;
        try { a.unregisterReceiver(current); }
        catch (IllegalArgumentException alreadyRemoved) { /* Any late callback is inert. */ }
    }

    @SuppressWarnings("deprecation") // Android sends an Object[] of byte[]s in a Bundle.
    @Override public void onReceive(Context context, Intent intent) {
        if (active != this || intent == null || !SMS.equals(intent.getAction())
                || isInitialStickyBroadcast() || !allowed(owner)) return;
        byte[][] parts = null;
        try {
            if (!"3gpp".equals(intent.getStringExtra("format")) || intent.getData() != null) return;
            Bundle extras = intent.getExtras();
            if (extras == null) return;
            parts = segments(extras.get("pdus"));
            if (parts == null || active != this || !allowed(owner)) return;
            RadioLink.incoming(owner, parts);
            parts = null; // RadioLink clears its owned arrays on every outcome.
        } catch (RuntimeException invalid) {
            // Do not log message data, retry delivery or change the system broadcast result.
        } finally {
            clear(parts);
        }
    }

    private static void clear(byte[][] parts) {
        if (parts != null) for (byte[] pdu : parts) if (pdu != null) Arrays.fill(pdu, (byte) 0);
    }

    /** Android supplies one complete, ordered broadcast. Never combine separate arrivals. */
    static byte[][] segments(Object raw) {
        if (!(raw instanceof Object[])) return null;
        Object[] source = (Object[]) raw;
        if (source.length == 0 || source.length > MAX_PARTS) return null;
        byte[][] parts = new byte[source.length][];
        boolean complete = false;
        try {
            for (int i = 0; i < source.length; i++) {
                if (!(source[i] instanceof byte[])) return null;
                byte[] bytes = (byte[]) source[i];
                if (bytes.length > 175) return null; // bound the allocation before copying
                byte[] p = parts[i] = bytes.clone();
                if (!QmiSms.deliver(p)) return null;
                int first = 1 + (p[0] & 255);
                if ((p[first] & 0x40) == 0) {
                    if (parts.length != 1) return null;
                    continue;
                }
                // QmiSms accepts a single concatenation IE with 8- or 16-bit reference.
                int dcs = first + 4 + ((p[first + 1] & 255) + 1) / 2;
                int ud = dcs + 9; // SCTS (7), UDL (1), then UDHL
                int sequence = ud + (p[ud] & 255);
                if ((p[sequence - 1] & 255) != parts.length || (p[sequence] & 255) != i + 1)
                    return null;
                // Match SMSC, originator, coding and reference. Timestamps and MMS bits may differ.
                if (i > 0) {
                    byte[] base = parts[0];
                    if (sequence >= base.length) return null;
                    for (int j = 0; j < sequence; j++) {
                        if (j == first || (j > dcs && j < ud)) continue;
                        if (p[j] != base[j]) return null;
                    }
                }
            }
            complete = true;
            return parts;
        } finally {
            if (!complete) clear(parts);
        }
    }

    static View control(Activity a, boolean dark) {
        Control view = new Control(a, dark);
        displayed = new WeakReference<>(view);
        return view;
    }

    static void permission(Activity a, int request, int[] grants) {
        Control c = displayed.get();
        if (request != REQUEST || c == null || c.activity != a || !c.waiting) return;
        c.waiting = false;
        if (grants != null && grants.length == 1 && grants[0] == PackageManager.PERMISSION_GRANTED
                && granted(a) && RadioLink.smsReady() && c.isAttachedToWindow()) c.enable();
        else {
            c.denied = true;
            c.refresh();
        }
    }

    private static final class Control extends LinearLayout {
        final Activity activity;
        final Switch toggle;
        final TextView summary;
        boolean waiting, denied, refreshing;

        Control(Activity a, boolean dark) {
            super(a);
            activity = a;
            setOrientation(VERTICAL);
            toggle = new Switch(a);
            toggle.setSaveEnabled(false);
            toggle.setFilterTouchesWhenObscured(true);
            toggle.setText("Copy new SMS to iOS");
            toggle.setTextColor(dark ? 0xfff6f8ff : 0xff161e30);
            toggle.setTextSize(17);
            toggle.setMinHeight(Math.round(56 * getResources().getDisplayMetrics().density));
            toggle.setSwitchPadding(Math.round(12 * getResources().getDisplayMetrics().density));
            addView(toggle);
            summary = new TextView(a);
            summary.setTextColor(dark ? 0xffb9c4d9 : 0xff495772);
            summary.setTextSize(15);
            addView(summary);
            // A thumb drag, accessibility action and tap must all use the same consent flow.
            toggle.setOnCheckedChangeListener((v, checked) -> {
                if (refreshing) return;
                if (!checked) {
                    preferences(a).edit().remove("enabled").apply();
                    CarrierSms receiver = active;
                    if (receiver != null) pause(receiver.owner);
                    denied = false;
                    refresh();
                } else {
                    refresh();
                    if (visible(a) && RadioLink.smsReady() && !waiting) confirm();
                }
            });
            refresh();
        }

        void refresh() {
            boolean enabled = optedIn(activity);
            boolean ready = RadioLink.smsReady();
            setVisibility(enabled || ready ? VISIBLE : GONE);
            refreshing = true;
            toggle.setChecked(enabled);
            refreshing = false;
            toggle.setEnabled(!waiting);
            String status = enabled && !ready ? "Paused until iOS reconnects. "
                    : enabled && !granted(activity) ? "Paused. Android SMS access is off. "
                    : denied ? "Off. Android SMS access was unavailable. " : "";
            summary.setText(status + "Only while iOS is visible and unlocked. Messages may keep copies "
                    + "even after you turn this off.");
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (focused) refresh();
        }

        void enable() {
            preferences(activity).edit().putBoolean("enabled", true).apply();
            denied = false;
            refresh();
        }

        private void confirm() {
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("Save new SMS in iOS Messages?")
                    .setMessage("AIOS will forward new carrier texts, including possible verification codes, "
                            + "only while the iOS screen is active and your phone is unlocked. "
                            + "iOS can keep the sender and full message after you switch this off. "
                            + "No earlier texts are imported. Delivery to Messages is experimental.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(granted(activity) ? "Turn on" : "Continue", (d, which) -> {
                        if (waiting || displayed.get() != this || !isAttachedToWindow()
                                || !RadioLink.smsReady() || activity.isFinishing() || activity.isDestroyed()) return;
                        if (granted(activity)) { enable(); return; }
                        waiting = true;
                        refresh();
                        try { activity.requestPermissions(new String[]{PERMISSION}, REQUEST); }
                        catch (RuntimeException unavailable) { permission(activity, REQUEST, null); }
                    }).show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
        }
    }
}
