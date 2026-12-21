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
    private static Context app;
    private static boolean hardwareVisible;
    private static boolean linkOpen;
    private static int walkStep;
    private static double originLat;
    private static double originLon;
    private static boolean walking;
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
        hardwareVisible = visible;
        syncWalk();
    }

    static void linkOpen(Context context, boolean open) {
        app = context.getApplicationContext();
        linkOpen = open;
        syncWalk();
    }

    static boolean save(Context context, LabOverride next, String action) {
        app = context.getApplicationContext();
        try {
            next.store(labFile(app));
        } catch (IOException unavailable) {
            note("Lab file could not be saved.");
            return false;
        }
        if (next.walk() && next.hasFix()) {
            if (!walking) {
                originLat = originOf(next);
                originLon = originLonOf(next);
                walkStep = 0;
            }
        } else {
            walking = false;
            walkStep = 0;
        }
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
        return LabFeed.health(battery, radio, location, motion, camera, link);
    }

    private static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static void syncWalk() {
        LabOverride lab = app == null ? LabOverride.none() : current(app);
        boolean should = lab.walk() && lab.hasFix() && (hardwareVisible || linkOpen);
        if (should) startWalkClock(lab);
        else stopWalkClock();
    }

    private static void startWalkClock(LabOverride lab) {
        if (!walking) {
            originLat = originOf(lab);
            originLon = originLonOf(lab);
            walkStep = 0;
            walking = true;
        }
        MAIN.removeCallbacks(TICK);
        MAIN.postDelayed(TICK, WALK_MS);
    }

    private static void stopWalkClock() {
        MAIN.removeCallbacks(TICK);
        walking = false;
    }

    private static void tick() {
        if (app == null) return;
        LabOverride lab = current(app);
        if (!lab.walk() || !lab.hasFix() || !(hardwareVisible || linkOpen)) {
            stopWalkClock();
            return;
        }
        walkStep++;
        double[] moved = LabWalk.step(originLat, originLon, walkStep);
        try {
            lab.withFix(moved[0], moved[1]).store(labFile(app));
        } catch (IOException unavailable) {
            stopWalkClock();
            return;
        }
        GuestRequests.republish();
        MAIN.postDelayed(TICK, WALK_MS);
    }

    private static double originOf(LabOverride lab) {
        if ("tokyo".equals(lab.place())) return LabOverride.TOKYO_LATITUDE;
        if ("sf".equals(lab.place())) return LabOverride.SF_LATITUDE;
        if ("london".equals(lab.place())) return LabOverride.LONDON_LATITUDE;
        if ("null".equals(lab.place())) return LabOverride.LAB_LATITUDE;
        return lab.latitude();
    }

    private static double originLonOf(LabOverride lab) {
        if ("tokyo".equals(lab.place())) return LabOverride.TOKYO_LONGITUDE;
        if ("sf".equals(lab.place())) return LabOverride.SF_LONGITUDE;
        if ("london".equals(lab.place())) return LabOverride.LONDON_LONGITUDE;
        if ("null".equals(lab.place())) return LabOverride.LAB_LONGITUDE;
        return lab.longitude();
    }
}
