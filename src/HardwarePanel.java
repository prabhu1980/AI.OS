// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;

import dev.aios.mobile.hal.LabOverride;

/** Android hardware checks. No stream is opened and no sample is saved by this screen. */
final class HardwarePanel {
    private static final int REQUEST = 0x414a;
    private static final int LOCATION = 0x414c;
    private static final int BLUE = 0xff2856d6;
    private static final String[] NAMES = {"Accelerometer", "Gyroscope", "Compass field", "Rotation"};
    private static final String[] UNITS = {"m/s²", "rad/s", "µT"};

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final boolean dark;
    private final LinearLayout panel;
    private final Switch camera;
    private final TextView access, lenses, place, reading, power, haptic, labStatus, registry, feedHealth, feedLog;
    private final Button allow, settings, locate, test;
    private final SensorManager manager;
    private final RotationSource rotationSource;
    private final Sensor[] sensors = new Sensor[NAMES.length];
    private final TextView[] rows = new TextView[NAMES.length];
    private final boolean[] pending = new boolean[NAMES.length];
    private final Runnable timeout = () -> finish("No reading");
    private SensorEventListener listener;
    private boolean denied, refreshing;
    private int lensCheck;
    private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
        if (focused) {
            updateAccess();
            updateLocation();
            updateBattery();
            updateRegistry();
            updateFeed();
        }
    };

    HardwarePanel(Activity a, boolean dark) {
        activity = a;
        this.dark = dark;
        prefs = a.getSharedPreferences("panel", Context.MODE_PRIVATE);
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout capture = section();
        camera = new Switch(a);
        camera.setText("Camera on next boot");
        camera.setTextSize(18);
        camera.setTextColor(ink());
        camera.setTypeface(Typeface.DEFAULT_BOLD);
        camera.setMinHeight(dp(48));
        camera.setSwitchPadding(dp(12));
        glyph(camera, 6, false);
        add(capture, camera, 0);
        access = line(capture, "", false, 4);
        access.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        lenses = line(capture, "Checking lenses…", false, 8);
        allow = button(capture, "Allow camera", 6, false, v -> requestCamera());
        settings = button(capture, "App settings", 12, false, v -> openSettings());
        camera.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing) return;
            prefs.edit().putBoolean(CameraLink.ENABLED, checked).apply();
            updateAccess();
            if (checked && !granted()) requestCamera();
        });

        LinearLayout motion = section();
        glyph(line(motion, "Motion sensors", true, 0), 3, false);
        manager = a.getSystemService(SensorManager.class);
        rotationSource = new RotationSource(manager, ui);
        // Match MotionSensors' source preference. This test never touches the active panel link.
        sensors[MotionSensors.ACCELEROMETER - 1] = find(Sensor.TYPE_ACCELEROMETER);
        sensors[MotionSensors.GYRO - 1] = find(Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_GYROSCOPE);
        sensors[MotionSensors.MAGNETOMETER - 1] = find(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
                Sensor.TYPE_MAGNETIC_FIELD);
        sensors[MotionSensors.DEVICE_MOTION - 1] = find(Sensor.TYPE_GAME_ROTATION_VECTOR,
                Sensor.TYPE_ROTATION_VECTOR);
        for (int i = 0; i < rows.length; i++) {
            rows[i] = line(motion, "", false, 5);
            row(i, sensors[i] == null ? "Unavailable" : "Available");
        }
        reading = line(motion, "One reading per sensor. Nothing is saved.", false, 8);
        reading.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        test = button(motion, "Test motion sensors", 1, true, v -> {
            if (listener == null) sample();
            else finish("Cancelled");
        });

        LinearLayout device = section();
        glyph(line(device, "Battery and touch", true, 0), 3, false);
        power = line(device, "", false, 8);
        haptic = line(device, "", false, 8);
        haptic.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Vibrator vibrator = a.getSystemService(Vibrator.class);
        if (vibrator != null && vibrator.hasVibrator()) {
            haptic.setText("Vibration motor detected");
            button(device, "Test haptics", 3, false, v -> haptic.setText(
                    v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            ? "Tap requested. Check whether you felt it."
                            : "No response. Check Android touch feedback settings."));
        } else {
            haptic.setText("No vibration motor detected");
        }
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                v.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
                LabPipes.hardwareVisible(activity, true);
                refresh();
            }
            @Override public void onViewDetachedFromWindow(View v) {
                v.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
                LabPipes.hardwareVisible(activity, false);
                ++lensCheck;
                stop();
            }
        });
        LinearLayout where = section();
        glyph(line(where, "Location", true, 0), 4, false);
        place = line(where, "", false, 4);
        place.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        locate = button(where, "Allow location", 4, false, v -> requestLocation());

        LinearLayout lab = section();
        glyph(line(lab, "Lab values", true, 0), 12, false);
        labStatus = line(lab, "", false, 4);
        labStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        line(lab, "One tap sets several phone readings and sends them to iOS.", false, 6);
        button(lab, "Low battery, weak signal", 3, false, v -> applyPreset(
                LabOverride.lowBatteryWeakSignal(), "Low battery, weak signal · pushed to guest"));
        button(lab, "Airplane mode", 5, false, v -> applyPreset(
                LabOverride.airplaneMode(), "Airplane mode · pushed to guest"));
        button(lab, "Full charge, 5G", 8, true, v -> applyPreset(
                LabOverride.fullCharge5g(), "Full charge, 5G · pushed to guest"));
        button(lab, "Use the real phone", 12, false, v -> applyPreset(
                LabOverride.none(), "Real phone · lab overrides cleared"));
        button(lab, "Cycle airplane", 5, false, v -> cycleAirplane());
        button(lab, "Cycle signal bars", 8, false, v -> cycleBars());
        button(lab, "Cycle battery", 3, false, v -> cycleBattery());
        button(lab, "Cycle charging", 3, false, v -> cycleCharge());
        button(lab, "Cycle network", 8, false, v -> cycleRat());
        button(lab, "Cycle lab GPS", 4, false, v -> cycleFix());
        button(lab, "Simulate walk", 4, false, v -> toggleWalk());

        LinearLayout live = section();
        glyph(line(live, "Live Lab Feed", true, 0), 12, false);
        feedHealth = line(live, "", false, 4);
        feedHealth.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedLog = line(live, "", false, 6);
        feedLog.setTypeface(Typeface.MONOSPACE);
        feedLog.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        button(live, "Copy lab snapshot", 12, false, v -> copySnapshot());
        line(live, "Shows which phone bridges are ready and the latest lab actions. No personal location.", false, 6);

        LinearLayout board = section();
        glyph(line(board, "Hardware registry", true, 0), 12, false);
        registry = line(board, "", false, 4);
        registry.setTypeface(Typeface.MONOSPACE);
        registry.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        line(board, "Same status board written to AIOS-hardware.txt while AIOS Link is open. No coordinates.", false, 6);

        updateAccess();
        updateLocation();
        updateBattery();
        updateLab();
        updateRegistry();
        updateFeed();
    }

    private LabOverride labNow() {
        return LabPipes.current(activity);
    }

    private void saveLab(LabOverride next, String action) {
        if (!LabPipes.save(activity, next, action)) {
            labStatus.setText("Lab file could not be saved.");
            return;
        }
        updateLab();
        updateRegistry();
        updateFeed();
    }

    private void applyPreset(LabOverride next, String action) {
        saveLab(next, action);
    }

    private void updateLab() {
        LabOverride current = LabPipes.current(activity);
        labStatus.setText(current.summary()
                + " Airplane, bars, network, battery and charging reach the guest. GPS uses the location pipe and needs AIOS Link open. Sensor samples are unchanged.");
    }

    private void updateRegistry() {
        if (registry == null) return;
        String snapshot = dev.aios.mobile.hal.AndroidHost.snapshot(activity);
        registry.setText(snapshot.isEmpty() ? "Registry unavailable." : snapshot.trim());
    }

    private void updateFeed() {
        if (feedHealth == null || feedLog == null) return;
        feedHealth.setText(LabPipes.health(activity));
        feedLog.setText(LabPipes.FEED.recent());
    }

    private void cycleAirplane() {
        Boolean current = labNow().airplane();
        Boolean next = current == null ? Boolean.TRUE : current ? Boolean.FALSE : null;
        saveLab(labNow().withAirplane(next), next == null ? "Airplane -> real phone · pushed to guest"
                : next ? "Airplane -> on · pushed to guest" : "Airplane -> off · pushed to guest");
    }

    private void cycleBars() {
        Integer next = LabOverride.nextBars(labNow().bars());
        saveLab(labNow().withBars(next), next == null ? "Signal -> real phone · pushed to guest"
                : "Signal -> " + next + " bars · pushed to guest");
    }

    private void cycleBattery() {
        Integer next = LabOverride.nextBattery(labNow().batteryPercent());
        saveLab(labNow().withBattery(next), next == null ? "Battery -> real phone · pushed to guest"
                : "Battery -> " + next + "% · pushed to guest");
    }

    private void cycleCharge() {
        String next = LabOverride.nextCharge(labNow().charge());
        saveLab(labNow().withCharge(next), "Charging -> " + LabOverride.chargeLabel(next) + " · pushed to guest");
    }

    private void cycleRat() {
        String next = LabOverride.nextRat(labNow().rat());
        saveLab(labNow().withRat(next), "Network -> " + LabOverride.ratLabel(next) + " · pushed to guest");
    }

    private void cycleFix() {
        String next = LabOverride.nextPlace(labNow().place());
        LabOverride updated = labNow().withPlace(next);
        if (next != null && labNow().walk()) updated = updated.withWalk(true);
        saveLab(updated, next == null ? "GPS -> real phone"
                : "GPS -> " + LabOverride.placeLabel(next) + (updated.walk() ? " (walk on)" : ""));
    }

    private void toggleWalk() {
        boolean on = !labNow().walk();
        LabOverride updated = labNow().withWalk(on);
        String where = LabOverride.placeLabel(updated.place());
        saveLab(updated, on ? "GPS -> " + where + " (walk on)" : "GPS walk off");
    }

    private void copySnapshot() {
        String registryText = registry == null ? "" : registry.getText().toString();
        String snapshot = LabPipes.FEED.snapshot(registryText, LabPipes.health(activity));
        try {
            ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
            if (clipboard == null) {
                labStatus.setText("Clipboard unavailable.");
                return;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("AIOS lab snapshot", snapshot));
            LabPipes.note("Lab snapshot copied");
            updateFeed();
        } catch (RuntimeException unavailable) {
            labStatus.setText("Clipboard unavailable.");
        }
    }

    View view() { return panel; }

    void sync() {
        updateAccess();
        updateLocation();
        updateBattery();
        updateLab();
        updateRegistry();
        updateFeed();
    }

    void refresh() {
        sync();
        // Read the same filtered stream inventory that GuestFiles prepares for the iPhone profile.
        int check = ++lensCheck;
        new Thread(() -> {
            String result;
            try {
                JSONObject inventory = CameraLink.capabilities(activity);
                StringBuilder list = new StringBuilder();
                for (String lens : new String[]{"Back Camera", CameraLink.ULTRA_WIDE, "Front Camera"}) {
                    JSONObject info = inventory.optJSONObject(lens);
                    if (info == null) continue;
                    if (list.length() > 0) list.append('\n');
                    String label = lens.equals(CameraLink.ULTRA_WIDE) ? "Rear wide view"
                            : lens.equals("Back Camera") ? "Rear" : "Front";
                    list.append(label).append(" · ").append(info.getInt("width"))
                            .append(" × ").append(info.getInt("height")).append(" px");
                }
                result = list.length() == 0 ? "No compatible camera streams found." : list.toString();
            } catch (Exception unavailable) {
                result = "Lens details unavailable. Check access and reopen Hardware.";
            }
            String value = result;
            ui.post(() -> {
                if (check == lensCheck && !activity.isDestroyed() && !activity.isFinishing()) {
                    lenses.setText(value);
                }
            });
        }, "AIOS-lenses").start();
    }

    private boolean granted() {
        return activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void updateAccess() {
        refreshing = true;
        boolean enabled = prefs.getBoolean(CameraLink.ENABLED, true);
        camera.setChecked(enabled);
        refreshing = false;
        boolean permitted = granted();
        boolean needed = enabled && !permitted;
        if (permitted) denied = false;
        String status = !enabled ? "Off for the next iOS boot."
                : permitted ? "Access granted. Restart iOS after changing this switch."
                : denied ? "Access denied. Retry or allow Camera in settings."
                : "Android permission needed for iOS apps to use the camera.";
        access.setText(status);
        allow.setText(denied ? "Retry permission" : "Allow camera");
        allow.setVisibility(needed ? View.VISIBLE : View.GONE);
        settings.setVisibility(enabled && (denied || permitted) ? View.VISIBLE : View.GONE);
    }

    private void requestCamera() {
        if (granted()) { updateAccess(); return; }
        try {
            activity.requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST);
        } catch (RuntimeException unavailable) {
            denied = true;
            updateAccess();
        }
    }

    void permission(int request, int[] results) {
        if (request == LOCATION) {
            updateLocation();
            return;
        }
        if (request != REQUEST) return;
        denied = results == null || results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED;
        refresh();
    }

    private boolean locationGranted() {
        return activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void updateLocation() {
        boolean granted = locationGranted();
        place.setText(granted
                ? "Permission granted. A fresh fix can reach Core Location while AIOS is open. Coordinates stay on the phone."
                : "Permission needed before a host fix can reach Core Location.");
        locate.setVisibility(granted ? View.GONE : View.VISIBLE);
    }

    private void requestLocation() {
        if (locationGranted()) { updateLocation(); return; }
        try {
            activity.requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION);
        } catch (RuntimeException unavailable) {
            place.setText("Location permission could not be requested.");
        }
    }

    private void openSettings() {
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.getPackageName(), null)));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            access.setText("Open Android Settings → Apps → AIOS → Permissions → Camera.");
        }
    }

    private void updateBattery() {
        BatteryManager battery = activity.getSystemService(BatteryManager.class);
        try {
            int level = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            power.setText(level < 0 || level > 100 ? "Charge level unavailable"
                    : "Battery · " + level + "%" + (battery.isCharging() ? " · Charging" : ""));
        } catch (RuntimeException unavailable) {
            power.setText("Charge level unavailable");
        }
    }

    private Sensor find(int... types) {
        if (manager == null) return null;
        for (int type : types) {
            Sensor sensor = manager.getDefaultSensor(type);
            if (sensor != null) return sensor;
        }
        return null;
    }

    private void row(int i, String status) {
        rows[i].setText(NAMES[i] + " · " + status);
    }

    private void sample() {
        reading.setText("Waiting up to four seconds for readings…");
        test.setText("Stop test");
        listener = new SensorEventListener() {
            @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
            @Override public void onSensorChanged(SensorEvent event) {
                if (listener != this) return;
                for (int i = 0; i < sensors.length; i++) {
                    boolean alternate = i == MotionSensors.DEVICE_MOTION - 1
                            && event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR;
                    if (!pending[i] || (event.sensor != sensors[i] && !alternate)) continue;
                    pending[i] = false;
                    if (i == MotionSensors.DEVICE_MOTION - 1) rotationSource.stop();
                    else manager.unregisterListener(this, sensors[i]);
                    row(i, value(i, event.values) + (alternate ? " (fused)" : ""));
                    if (!waiting()) finish(null);
                    return;
                }
            }
        };
        for (int i = 0; i < sensors.length; i++) {
            if (sensors[i] == null) continue;
            try {
                pending[i] = i == MotionSensors.DEVICE_MOTION - 1
                        ? rotationSource.start(listener, 20_000)
                        : manager.registerListener(listener, sensors[i], SensorManager.SENSOR_DELAY_NORMAL, ui);
            } catch (RuntimeException denied) {
                pending[i] = false;
            }
            row(i, pending[i] ? "Waiting…" : "Could not start");
        }
        if (waiting()) ui.postDelayed(timeout, 4000);
        else finish("Could not start");
    }

    private static String value(int index, float[] values) {
        if (values == null || values.length < 3) return "Incomplete reading";
        float x = values[0], y = values[1], z = values[2];
        if (index == MotionSensors.DEVICE_MOTION - 1) {
            float[] matrix = new float[9];
            SensorManager.getRotationMatrixFromVector(matrix, values);
            double pitch = Math.toDegrees(SensorManager.getOrientation(matrix, new float[3])[1]);
            return Double.isFinite(pitch) ? String.format(Locale.getDefault(), "Pitch %.1f°", pitch)
                    : "Invalid angle";
        }
        double magnitude = Math.sqrt(x * x + y * y + z * z);
        return Double.isFinite(magnitude) ? String.format(Locale.getDefault(), "%.2f %s", magnitude, UNITS[index])
                : "Invalid reading";
    }

    private boolean waiting() {
        for (boolean active : pending) if (active) return true;
        return false;
    }

    private void finish(String reason) {
        ui.removeCallbacks(timeout);
        rotationSource.stop();
        if (listener == null) return;
        if (manager != null) manager.unregisterListener(listener);
        listener = null;
        for (int i = 0; i < pending.length; i++) {
            if (pending[i]) row(i, reason);
            pending[i] = false;
        }
        reading.setText(reason == null ? "Snapshot · Motion and field values cover all three axes."
                : "No reading".equals(reason) ? "Timed out waiting for a sensor. You can retry."
                : "Cancelled".equals(reason) ? "Test stopped." : "No sensors could be started.");
        test.setText("Test motion sensors");
    }

    void stop() {
        LabPipes.hardwareVisible(activity, false);
        finish("Cancelled");
        for (int i = 0; i < rows.length; i++) row(i, sensors[i] == null ? "Unavailable" : "Available");
        reading.setText("One reading per sensor. Nothing is saved.");
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
    private int ink() { return dark ? 0xfff6f8ff : 0xff161e30; }

    private GradientDrawable round(int fill, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }

    private LinearLayout section() {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(14), dp(12), dp(14), dp(12));
        group.setBackground(round(dark ? 0xff171c28 : Color.WHITE, 20));
        add(panel, group, panel.getChildCount() == 0 ? 0 : 12);
        return group;
    }

    private TextView line(LinearLayout group, String text, boolean title, int top) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(title ? 18 : 15);
        label.setTextColor(title ? ink() : dark ? 0xffb9c4d9 : 0xff495772);
        if (title) label.setTypeface(Typeface.DEFAULT_BOLD);
        add(group, label, top);
        return label;
    }

    private void glyph(TextView text, int kind, boolean primary) {
        int color = primary ? Color.WHITE : dark ? 0xffa7c5ff : BLUE;
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(kind, color, dp(20)), null, null, null);
        text.setCompoundDrawablePadding(dp(8));
    }

    private Button button(LinearLayout parent, String text, int icon, boolean primary, View.OnClickListener listener) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.WHITE : dark ? 0xffa7c5ff : BLUE);
        glyph(b, icon, primary);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x24000000 : 0x222856d6),
                round(primary ? BLUE : dark ? 0xff23304a : 0xffedf2ff, 12), null));
        b.setOnClickListener(listener);
        add(parent, b, 8);
        return b;
    }
}
