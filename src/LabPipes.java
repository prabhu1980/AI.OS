// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Calendar;

import dev.aios.mobile.hal.LabOverride;

/**
 * Pushes lab overrides onto the pipes that already exist and keeps a simulated
 * walk moving while the Hardware screen or AIOS Link is open.
 */
final class LabPipes {
    static final LabFeed FEED = new LabFeed();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long WALK_MS = 4000L;
    private static final LabWalkSession WALK = new LabWalkSession();
    private static Context app;
    private static final Runnable TICK = LabPipes::tick;

    private LabPipes() {}

    static Path labFile(Context context) {
        return context.getApplicationContext().getFilesDir().toPath().resolve("aios-lab.txt");
    }

    static LabOverride current(Context context) {
        LabOverride lab = LabOverride.read(labFile(context));
        return lab.valid() ? lab : LabOverride.none();
    }

    static void hardwareVisible(Context context, boolean visible) {
        app = context.getApplicationContext();
        WALK.setHardwareVisible(visible);
        syncWalk();
    }

    static void linkOpen(Context context, boolean open) {
        app = context.getApplicationContext();
        WALK.setLinkOpen(open);
        syncWalk();
    }

    static boolean save(Context context, LabOverride next, String action) {
        app = context.getApplicationContext();
        try {
            next.store(labFile(app));
        } catch (IOException unavailable) {
            note("Lab save failed");
            return false;
        }
        WALK.afterSave(next);
        push();
        note(action);
        syncWalk();
        return true;
    }

    static void push() {
        BatteryLink.refreshLab();
        RadioLink.refreshLab();
        GuestRequests.republish();
    }

    static void note(String action) {
        Calendar now = Calendar.getInstance();
        FEED.add(LabFeed.event(LabFeed.clock(now.get(Calendar.HOUR_OF_DAY),
                now.get(Calendar.MINUTE), now.get(Calendar.SECOND)), action));
    }

    static String health(Context context) {
        boolean[] ready = bridges(context);
        return LabFeed.health(ready[0], ready[1], ready[2], ready[3], ready[4], ready[5]);
    }

    static boolean[] bridges(Context context) {
        Context host = context.getApplicationContext();
        boolean battery = BatteryLink.running();
        boolean radio = RadioLink.listening();
        LabOverride lab = current(host);
        boolean location = lab.hasFix() || permitted(host);
        boolean motion = false;
        try {
            SensorManager sensors = host.getSystemService(SensorManager.class);
            motion = sensors != null && sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
        } catch (RuntimeException unavailable) {
            motion = false;
        }
        boolean camera = host.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean link = GuestRequests.connected();
        return new boolean[]{battery, radio, location, motion, camera, link};
    }

    private static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static void syncWalk() {
        LabOverride lab = app == null ? LabOverride.none() : current(app);
        MAIN.removeCallbacks(TICK);
        if (WALK.shouldRun(lab)) {
            WALK.resumeClock(lab);
            MAIN.postDelayed(TICK, WALK_MS);
        } else {
            WALK.pauseClock();
        }
    }

    private static void tick() {
        if (app == null) return;
        LabOverride lab = current(app);
        if (!WALK.shouldRun(lab)) {
            WALK.pauseClock();
            return;
        }
        if (!WALK.walking()) WALK.resumeClock(lab);
        double[] moved = WALK.advance();
        try {
            lab.withFix(moved[0], moved[1]).store(labFile(app));
        } catch (IOException unavailable) {
            WALK.pauseClock();
            return;
        }
        GuestRequests.republish();
        MAIN.postDelayed(TICK, WALK_MS);
    }
}
