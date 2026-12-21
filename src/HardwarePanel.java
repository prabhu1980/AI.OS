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
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.Locale;

import dev.aios.mobile.hal.AndroidHost;
import dev.aios.mobile.hal.HostFacts;
import dev.aios.mobile.hal.LabOverride;

/** Android hardware checks. No stream is opened and no sample is saved by this screen. */
final class HardwarePanel {
    private static final int REQUEST = 0x414a;
    private static final int LOCATION = 0x414c;
    private static final int BLUE = 0xff2856d6;
    private static final String[] NAMES = {"Accelerometer", "Gyroscope", "Compass", "Rotation"};
    private static final String[] UNITS = {"m/s²", "rad/s", "µT"};
    private static final String[] CONTROLS = {"airplane", "signal", "battery", "charging", "network", "gps", "walk"};

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final boolean dark;
    private final LinearLayout panel;
    private final LinearLayout labPage, sensorsPage, feedPage;
    private final Switch camera;
    private final TextView access, lenses, place, reading, power, haptic, registry, feedLog, rawToggle;
    private final TextView modeChip, signalChip, batteryChip, gpsChip;
    private final Button allow, settings, locate, test, copy;
    private final TextView[] presets = new TextView[4];
    private final TextView[] controls = new TextView[CONTROLS.length];
    private final TextView[] pills = new TextView[6];
    private final TextView[] tabs = new TextView[HardwarePages.count()];
    private final SensorManager manager;
    private final RotationSource rotationSource;
    private final Sensor[] sensors = new Sensor[NAMES.length];
    private final TextView[] rows = new TextView[NAMES.length];
    private final boolean[] pending = new boolean[NAMES.length];
    private final Runnable timeout = () -> finish("No reading");
    private SensorEventListener listener;
    private boolean denied, refreshing, rawOpen, hasHaptics;
    private int lensCheck, page = HardwarePages.DEFAULT;
    private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
        if (focused) {
            updateAccess();
            updateLocation();
            updateBattery();
            updateRegistry();
            updateFeed();
            updateLab();
        }
    };

    HardwarePanel(Activity a, boolean dark) {
        this(a, dark, HardwarePages.DEFAULT);
    }

    HardwarePanel(Activity a, boolean dark, int startPage) {
        activity = a;
        this.dark = dark;
        prefs = a.getSharedPreferences("panel", Context.MODE_PRIVATE);
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tabBar = chips();
        tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabBar.setBackground(round(dark ? 0xff171c28 : Color.WHITE, 18));
        for (int i = 0; i < tabs.length; i++) {
            final int dest = i;
            tabs[i] = tab(tabBar, HardwarePages.title(i), v -> show(dest));
        }
        add(panel, tabBar, 0);

        labPage = pageView();
        sensorsPage = pageView();
        feedPage = pageView();

        LinearLayout strip = chips();
        modeChip = chip(strip);
        batteryChip = chip(strip);
        add(labPage, strip, 0);
        LinearLayout strip2 = chips();
        signalChip = chip(strip2);
        gpsChip = chip(strip2);
        add(labPage, strip2, 6);
        modeChip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        String[] ids = LabScenario.ids();
        add(labPage, presetRow(ids[0], ids[1], 0, 1), 10);
        add(labPage, presetRow(ids[2], ids[3], 2, 3), 6);
        add(labPage, controlRow(0, 1), 10);
        add(labPage, controlRow(2, 3), 6);
        add(labPage, controlRow(4, 5), 6);
        add(labPage, controlRow(6, -1), 6);

        LinearLayout capture = section(sensorsPage);
        camera = new Switch(a);
        camera.setText("Camera");
        camera.setTextSize(16);
        camera.setTextColor(ink());
        camera.setTypeface(Typeface.DEFAULT_BOLD);
        camera.setMinHeight(dp(44));
        camera.setSwitchPadding(dp(10));
        glyph(camera, 6, false);
        add(capture, camera, 0);
        access = line(capture, "", false, 2);
        access.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        lenses = line(capture, "Lenses…", false, 2);
        allow = button(capture, "Allow camera", 6, false, v -> requestCamera());
        settings = button(capture, "Settings", 12, false, v -> openSettings());
        camera.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing) return;
            prefs.edit().putBoolean(CameraLink.ENABLED, checked).apply();
            updateAccess();
            if (checked && !granted()) requestCamera();
        });

        LinearLayout motion = section(sensorsPage);
        glyph(line(motion, "Motion", true, 0), 3, false);
        manager = a.getSystemService(SensorManager.class);
        rotationSource = new RotationSource(manager, ui);
        sensors[MotionSensors.ACCELEROMETER - 1] = find(Sensor.TYPE_ACCELEROMETER);
        sensors[MotionSensors.GYRO - 1] = find(Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_GYROSCOPE);
        sensors[MotionSensors.MAGNETOMETER - 1] = find(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
                Sensor.TYPE_MAGNETIC_FIELD);
        sensors[MotionSensors.DEVICE_MOTION - 1] = find(Sensor.TYPE_GAME_ROTATION_VECTOR,
                Sensor.TYPE_ROTATION_VECTOR);
        add(motion, sensorRow(0, 1), 8);
        add(motion, sensorRow(2, 3), 6);
        reading = line(motion, "One reading · not saved", false, 6);
        reading.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        test = button(motion, "Test", 1, true, v -> {
            if (listener == null) sample();
            else finish("Cancelled");
        });

        LinearLayout device = section(sensorsPage);
        glyph(line(device, "Battery & Haptics", true, 0), 3, false);
        power = line(device, "", false, 4);
        haptic = line(device, "", false, 2);
        haptic.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Vibrator vibrator = a.getSystemService(Vibrator.class);
        hasHaptics = vibrator != null && vibrator.hasVibrator();
        haptic.setText(hasHaptics ? "Haptics · Ready" : "Haptics · None");
        if (hasHaptics) {
            button(device, "Test", 3, false, v -> haptic.setText(
                    v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            ? "Haptic tap sent" : "No haptic response"));
        }

        LinearLayout where = section(sensorsPage);
        glyph(line(where, "Location", true, 0), 4, false);
        place = line(where, "", false, 4);
        place.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        locate = button(where, "Allow location", 4, false, v -> requestLocation());

        LinearLayout live = section(feedPage);
        glyph(line(live, "Bridge Status", true, 0), 12, false);
        String[] names = {"Battery", "Radio", "GPS", "Motion", "Camera", "Link"};
        LinearLayout pillRow = chips();
        LinearLayout pillRow2 = chips();
        for (int i = 0; i < pills.length; i++) {
            pills[i] = chip(i < 3 ? pillRow : pillRow2);
            pills[i].setText(names[i]);
        }
        add(live, pillRow, 8);
        add(live, pillRow2, 6);

        LinearLayout feed = section(feedPage);
        glyph(line(feed, "Live Lab Feed", true, 0), 12, false);
        feedLog = line(feed, "", false, 6);
        feedLog.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        copy = button(feed, "Copy", 12, false, v -> copySnapshot());

        LinearLayout board = section(feedPage);
        rawToggle = line(board, "Show raw registry", true, 0);
        rawToggle.setTextColor(dark ? 0xffa7c5ff : BLUE);
        rawToggle.setMinHeight(dp(44));
        rawToggle.setGravity(Gravity.CENTER_VERTICAL);
        rawToggle.setOnClickListener(v -> toggleRaw());
        rawToggle.setFocusable(true);
        registry = line(board, "", false, 4);
        registry.setTypeface(Typeface.MONOSPACE);
        registry.setTextSize(12);
        registry.setVisibility(View.GONE);
        registry.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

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

        updateAccess();
        updateLocation();
        updateBattery();
        updateLab();
        updateRegistry();
        updateFeed();
        show(startPage);
    }

    int page() { return page; }

    void show(int dest) {
        page = HardwarePages.clamp(dest);
        labPage.setVisibility(HardwarePages.showsLab(page) ? View.VISIBLE : View.GONE);
        sensorsPage.setVisibility(HardwarePages.showsSensors(page) ? View.VISIBLE : View.GONE);
        feedPage.setVisibility(HardwarePages.showsFeed(page) ? View.VISIBLE : View.GONE);
        for (int i = 0; i < tabs.length; i++) paintTab(tabs[i], i == page);
        if (HardwarePages.showsFeed(page)) {
            updateFeed();
            updateRegistry();
        }
    }

    private LabOverride labNow() {
        return LabPipes.current(activity);
    }

    private HostFacts hostNow() {
        try {
            return AndroidHost.read(activity);
        } catch (RuntimeException unavailable) {
            return HostFacts.builder().build();
        }
    }

    private void saveLab(LabOverride next, String action) {
        if (!LabPipes.save(activity, next, action)) {
            modeChip.setText("Save failed");
            return;
        }
        updateLab();
        updateRegistry();
        updateFeed();
        updateLocation();
    }

    private void applyPreset(String id) {
        saveLab(LabScenario.apply(id), LabScenario.action(id));
    }

    private void updateLab() {
        LabOverride current = labNow();
        HostFacts host = hostNow();
        paintChip(modeChip, LabScenario.modeChip(current), current.engaged());
        paintChip(signalChip, LabScenario.signalChip(current, host), current.airplane() != null
                || current.bars() != null || current.rat() != null);
        paintChip(batteryChip, LabScenario.batteryChip(current, host), current.batteryPercent() != null
                || current.charge() != null);
        String gps = LabScenario.gpsChip(current);
        if (current.walk()) gps = gps + " · Walk";
        paintChip(gpsChip, gps, current.hasFix() || current.walk());
        String match = LabScenario.matching(current);
        String[] ids = LabScenario.ids();
        for (int i = 0; i < presets.length; i++) {
            paintTile(presets[i], LabScenario.title(ids[i]) + "\n" + LabScenario.detail(ids[i]),
                    ids[i].equals(match));
        }
        for (int i = 0; i < controls.length; i++) {
            String value = LabScenario.controlValue(CONTROLS[i], current, host);
            paintTile(controls[i], value, overrideOn(CONTROLS[i], current));
        }
    }

    private boolean overrideOn(String control, LabOverride lab) {
        if ("airplane".equals(control)) return lab.airplane() != null;
        if ("signal".equals(control)) return lab.bars() != null;
        if ("battery".equals(control)) return lab.batteryPercent() != null;
        if ("charging".equals(control)) return lab.charge() != null;
        if ("network".equals(control)) return lab.rat() != null;
        if ("gps".equals(control)) return lab.hasFix();
        if ("walk".equals(control)) return lab.walk();
        return false;
    }

    private void updateRegistry() {
        if (registry == null) return;
        String snapshot = AndroidHost.snapshot(activity);
        registry.setText(snapshot.isEmpty() ? "Registry unavailable" : snapshot.trim());
    }

    private void updateFeed() {
        if (feedLog == null) return;
        boolean[] ready = LabPipes.bridges(activity);
        String[] names = {"Battery", "Radio", "GPS", "Motion", "Camera", "Link"};
        for (int i = 0; i < pills.length; i++) {
            boolean on = i < ready.length && ready[i];
            pills[i].setText((on ? "● " : "○ ") + names[i]);
            paintChip(pills[i], pills[i].getText().toString(), on);
        }
        feedLog.setText(LabPipes.FEED.recent(6));
    }

    private void toggleRaw() {
        rawOpen = !rawOpen;
        registry.setVisibility(rawOpen ? View.VISIBLE : View.GONE);
        rawToggle.setText(rawOpen ? "Hide raw registry" : "Show raw registry");
        if (rawOpen) updateRegistry();
    }

    private void cycleAirplane() {
        Boolean current = labNow().airplane();
        Boolean next = current == null ? Boolean.TRUE : current ? Boolean.FALSE : null;
        saveLab(labNow().withAirplane(next), next == null ? "Airplane · Phone"
                : next ? "Airplane · On" : "Airplane · Off");
    }

    private void cycleBars() {
        Integer next = LabOverride.nextBars(labNow().bars());
        saveLab(labNow().withBars(next), next == null ? "Signal · Phone" : "Signal · " + next);
    }

    private void cycleBattery() {
        Integer next = LabOverride.nextBattery(labNow().batteryPercent());
        saveLab(labNow().withBattery(next), next == null ? "Battery · Phone" : "Battery · " + next + "%");
    }

    private void cycleCharge() {
        String next = LabOverride.nextCharge(labNow().charge());
        saveLab(labNow().withCharge(next), "Charging · " + LabOverride.chargeLabel(next));
    }

    private void cycleRat() {
        String next = LabOverride.nextRat(labNow().rat());
        saveLab(labNow().withRat(next), "Network · " + LabOverride.ratLabel(next));
    }

    private void cycleFix() {
        String next = LabOverride.nextPlace(labNow().place());
        LabOverride updated = labNow().withPlace(next);
        if (next != null && labNow().walk()) updated = updated.withWalk(true);
        saveLab(updated, next == null ? "GPS · Phone"
                : "GPS · " + LabOverride.placeLabel(next) + (updated.walk() ? " · Walk" : ""));
    }

    private void toggleWalk() {
        boolean on = !labNow().walk();
        LabOverride updated = labNow().withWalk(on);
        String where = LabOverride.placeLabel(updated.place());
        saveLab(updated, on ? "Walk · " + where : "Walk · Off");
    }

    private void tapControl(String control) {
        if ("airplane".equals(control)) cycleAirplane();
        else if ("signal".equals(control)) cycleBars();
        else if ("battery".equals(control)) cycleBattery();
        else if ("charging".equals(control)) cycleCharge();
        else if ("network".equals(control)) cycleRat();
        else if ("gps".equals(control)) cycleFix();
        else if ("walk".equals(control)) toggleWalk();
    }

    private void copySnapshot() {
        String registryText = registry == null ? "" : registry.getText().toString();
        if (registryText.isEmpty()) registryText = AndroidHost.snapshot(activity);
        String snapshot = LabPipes.FEED.snapshot(registryText, LabPipes.health(activity));
        try {
            ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
            if (clipboard == null) {
                feedLog.setText("Copy failed");
                return;
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("AIOS lab snapshot", snapshot));
            LabPipes.note("Copied");
            updateFeed();
        } catch (RuntimeException unavailable) {
            feedLog.setText("Copy failed");
        }
    }

    View view() { return panel; }

    void resume() {
        if (panel.isAttachedToWindow()) LabPipes.hardwareVisible(activity, true);
        sync();
    }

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
        int check = ++lensCheck;
        new Thread(() -> {
            String result;
            try {
                JSONObject inventory = CameraLink.capabilities(activity);
                StringBuilder list = new StringBuilder();
                for (String lens : new String[]{"Back Camera", CameraLink.ULTRA_WIDE, "Front Camera"}) {
                    JSONObject info = inventory.optJSONObject(lens);
                    if (info == null) continue;
                    if (list.length() > 0) list.append(" · ");
                    String label = lens.equals(CameraLink.ULTRA_WIDE) ? "Wide"
                            : lens.equals("Back Camera") ? "Rear" : "Front";
                    list.append(label).append(' ').append(info.getInt("width"))
                            .append('×').append(info.getInt("height"));
                }
                result = list.length() == 0 ? "No camera streams" : list.toString();
            } catch (Exception unavailable) {
                result = "Lenses unavailable";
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
        String status = !enabled ? "Off · next boot"
                : permitted ? "Granted · next boot"
                : denied ? "Denied · retry"
                : "Permission needed";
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
        LabOverride lab = labNow();
        if (lab.hasFix()) {
            place.setText(LabScenario.gpsChip(lab) + (lab.walk() ? " · Walk" : ""));
            locate.setVisibility(View.GONE);
            return;
        }
        boolean granted = locationGranted();
        place.setText(granted ? "GPS · Real phone" : "GPS · Permission needed");
        locate.setVisibility(granted ? View.GONE : View.VISIBLE);
    }

    private void requestLocation() {
        if (locationGranted()) { updateLocation(); return; }
        try {
            activity.requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION);
        } catch (RuntimeException unavailable) {
            place.setText("GPS · Permission failed");
        }
    }

    private void openSettings() {
        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.getPackageName(), null)));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            access.setText("Open app settings");
        }
    }

    private void updateBattery() {
        BatteryManager battery = activity.getSystemService(BatteryManager.class);
        try {
            int level = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            power.setText(level < 0 || level > 100 ? "Charge unavailable"
                    : "Battery " + level + "%" + (battery.isCharging() ? " · Charging" : ""));
        } catch (RuntimeException unavailable) {
            power.setText("Charge unavailable");
        }
        if (!hasHaptics) haptic.setText("Haptics · None");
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
        reading.setText("Reading…");
        test.setText("Stop");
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
                    row(i, value(i, event.values) + (alternate ? " · fused" : ""));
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
        if (values == null || values.length < 3) return "Incomplete";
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
                : "Invalid";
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
        reading.setText(reason == null ? "Snapshot · 3 axes"
                : "No reading".equals(reason) ? "Timed out"
                : "Cancelled".equals(reason) ? "Test stopped" : "Could not start");
        test.setText("Test");
    }

    void stop() {
        LabPipes.hardwareVisible(activity, false);
        finish("Cancelled");
        for (int i = 0; i < rows.length; i++) row(i, sensors[i] == null ? "Unavailable" : "Ready");
        reading.setText("One reading · not saved");
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
    private int ink() { return dark ? 0xfff6f8ff : 0xff161e30; }
    private int mute() { return dark ? 0xffb9c4d9 : 0xff495772; }
    private int card() { return dark ? 0xff23304a : 0xffedf2ff; }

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

    private LinearLayout pageView() {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        add(panel, group, 10);
        return group;
    }

    private LinearLayout section(LinearLayout parent) {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(12), dp(10), dp(12), dp(10));
        group.setBackground(round(dark ? 0xff171c28 : Color.WHITE, 18));
        add(parent, group, parent.getChildCount() == 0 ? 0 : 8);
        return group;
    }

    private LinearLayout chips() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView chip(LinearLayout row) {
        TextView view = new TextView(activity);
        view.setTextSize(12);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setPadding(dp(10), dp(6), dp(10), dp(6));
        view.setMaxLines(1);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        if (row.getChildCount() > 0) params.setMarginStart(dp(6));
        row.addView(view, params);
        return view;
    }

    private TextView tab(LinearLayout row, String text, View.OnClickListener listener) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(14);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(40));
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(listener);
        view.setContentDescription(text);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo n) {
                super.onInitializeAccessibilityNodeInfo(v, n);
                n.setClassName(Button.class.getName());
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(4));
        row.addView(view, params);
        return view;
    }

    private void paintTab(TextView view, boolean on) {
        view.setTextColor(on ? Color.WHITE : mute());
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(on ? 0x24ffffff : 0x222856d6),
                round(on ? BLUE : Color.TRANSPARENT, 14), null));
        view.setSelected(on);
    }

    private void paintChip(TextView view, String text, boolean on) {
        view.setText(text);
        view.setTextColor(on ? Color.WHITE : mute());
        view.setBackground(round(on ? BLUE : card(), 14));
    }

    private LinearLayout presetRow(String left, String right, int leftIndex, int rightIndex) {
        LinearLayout row = chips();
        presets[leftIndex] = tile(row, LabScenario.title(left) + "\n" + LabScenario.detail(left),
                v -> applyPreset(left));
        presets[rightIndex] = tile(row, LabScenario.title(right) + "\n" + LabScenario.detail(right),
                v -> applyPreset(right));
        return row;
    }

    private LinearLayout controlRow(int left, int right) {
        LinearLayout row = chips();
        controls[left] = tile(row, LabScenario.controlValue(CONTROLS[left], LabOverride.none(), null),
                v -> tapControl(CONTROLS[left]));
        if (right >= 0) {
            controls[right] = tile(row, LabScenario.controlValue(CONTROLS[right], LabOverride.none(), null),
                    v -> tapControl(CONTROLS[right]));
        } else {
            View spacer = new View(activity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, 1, 1);
            params.setMarginStart(dp(8));
            row.addView(spacer, params);
        }
        return row;
    }

    private LinearLayout sensorRow(int left, int right) {
        LinearLayout row = chips();
        rows[left] = statusTile(row);
        rows[right] = statusTile(row);
        row(left, sensors[left] == null ? "Unavailable" : "Ready");
        row(right, sensors[right] == null ? "Unavailable" : "Ready");
        return row;
    }

    private TextView statusTile(LinearLayout row) {
        TextView view = new TextView(activity);
        view.setTextSize(13);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(mute());
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(44));
        view.setPadding(dp(6), dp(8), dp(6), dp(8));
        view.setBackground(round(card(), 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(6));
        row.addView(view, params);
        return view;
    }

    private TextView tile(LinearLayout row, String text, View.OnClickListener listener) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(13);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(6), dp(8), dp(6), dp(8));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(listener);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo n) {
                super.onInitializeAccessibilityNodeInfo(v, n);
                n.setClassName(Button.class.getName());
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() > 0) params.setMarginStart(dp(8));
        row.addView(view, params);
        paintTile(view, text, false);
        return view;
    }

    private void paintTile(TextView view, String text, boolean on) {
        view.setText(text);
        view.setTextColor(on ? Color.WHITE : dark ? 0xffa7c5ff : BLUE);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(on ? 0x24ffffff : 0x222856d6),
                round(on ? BLUE : card(), 14), null));
    }

    private TextView line(LinearLayout group, String text, boolean title, int top) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(title ? 16 : 14);
        label.setTextColor(title ? ink() : mute());
        if (title) label.setTypeface(Typeface.DEFAULT_BOLD);
        add(group, label, top);
        return label;
    }

    private void glyph(TextView text, int kind, boolean primary) {
        int color = primary ? Color.WHITE : dark ? 0xffa7c5ff : BLUE;
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(kind, color, dp(18)), null, null, null);
        text.setCompoundDrawablePadding(dp(8));
    }

    private Button button(LinearLayout parent, String text, int icon, boolean primary, View.OnClickListener listener) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : dark ? 0xffa7c5ff : BLUE);
        glyph(b, icon, primary);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x24000000 : 0x222856d6),
                round(primary ? BLUE : card(), 12), null));
        b.setOnClickListener(listener);
        add(parent, b, 6);
        return b;
    }
}
