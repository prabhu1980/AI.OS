// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.SystemClock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import dev.aios.mobile.hal.LabOverride;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Writes the newest Android fix beside the guest root for /usr/libexec/idroid-location.
 * The file records the boot time of the write so a later read can add the time it sat on disk.
 * A missing permission, a fix older than two minutes, or {@link #clear} removes the file.
 * Coordinates are not logged.
 */
public final class LocationPublisher {
    private static final AtomicInteger GENERATION = new AtomicInteger(1);

    private LocationPublisher() {}

    public static void publish(Context context, Path home) throws IOException {
        if (home == null) return;
        Path dest = home.resolve("aios-location.bin");
        if (Files.isSymbolicLink(dest)) return;
        LabOverride lab = LabOverride.read(home.resolve("aios-lab.txt"));
        if (lab.hasFix()) {
            long now = SystemClock.elapsedRealtimeNanos();
            float speed = lab.walk() ? 1.2f : -1f;
            float course = lab.walk() ? 0f : -1f;
            byte[] packed = LocationFix.record(nextGeneration(), 0, lab.latitude(), lab.longitude(),
                    Float.NaN, lab.accuracy(), -1f, speed, course, now);
            if (packed != null) {
                write(home, dest, packed);
                return;
            }
        }
        if (context == null || !permitted(context)) {
            Files.deleteIfExists(dest);
            return;
        }
        LocationManager manager = context.getSystemService(LocationManager.class);
        Location fix = newest(manager);
        long now = SystemClock.elapsedRealtimeNanos();
        if (fix == null || age(fix, now) > LocationFix.MAX_AGE_MS) {
            Location current = current(manager);
            if (current != null) fix = current;
            now = SystemClock.elapsedRealtimeNanos();
        }
        long age = fix == null ? Long.MAX_VALUE : age(fix, now);
        byte[] packed = fix == null || age > LocationFix.MAX_AGE_MS ? null : LocationFix.record(nextGeneration(), age,
                fix.getLatitude(), fix.getLongitude(), altitude(fix), fix.getAccuracy(),
                vertical(fix), speed(fix), course(fix), now);
        if (packed == null) {
            Files.deleteIfExists(dest);
            return;
        }
        write(home, dest, packed);
    }

    private static void write(Path home, Path dest, byte[] packed) throws IOException {
        Path temp = home.resolve(".aios-location.bin.new");
        if (Files.isSymbolicLink(temp)) return;
        Files.write(temp, packed);
        try {
            Files.move(temp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, dest, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void clear(Path home) throws IOException {
        if (home == null) return;
        Path dest = home.resolve("aios-location.bin");
        if (!Files.isSymbolicLink(dest)) Files.deleteIfExists(dest);
        Path temp = home.resolve(".aios-location.bin.new");
        if (!Files.isSymbolicLink(temp)) Files.deleteIfExists(temp);
    }

    private static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static Location newest(LocationManager manager) {
        if (manager == null) return null;
        Location best = null;
        for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, "fused"}) {
            Location fix;
            try {
                fix = manager.getLastKnownLocation(provider);
            } catch (IllegalArgumentException unavailable) {
                continue;
            } catch (SecurityException denied) {
                return null;
            }
            if (fix == null) continue;
            if (best == null || fix.getElapsedRealtimeNanos() > best.getElapsedRealtimeNanos()) best = fix;
        }
        return best;
    }

    /** Ask for one current fix when the last known reading is missing or older than two minutes. */
    private static Location current(LocationManager manager) {
        if (manager == null || Build.VERSION.SDK_INT < 30) return null;
        String provider = provider(manager);
        if (provider == null) return null;
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Location> holder = new AtomicReference<>();
        CancellationSignal cancel = new CancellationSignal();
        try {
            manager.getCurrentLocation(provider, cancel, Runnable::run, location -> {
                holder.set(location);
                done.countDown();
            });
            if (!done.await(4, TimeUnit.SECONDS)) cancel.cancel();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            cancel.cancel();
        } catch (RuntimeException unavailable) {
            cancel.cancel();
        }
        return holder.get();
    }

    private static String provider(LocationManager manager) {
        try {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationManager.GPS_PROVIDER;
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
            if (Build.VERSION.SDK_INT >= 31 && manager.isProviderEnabled(LocationManager.FUSED_PROVIDER))
                return LocationManager.FUSED_PROVIDER;
        } catch (RuntimeException unavailable) {
            return null;
        }
        return null;
    }

    private static long age(Location fix, long now) {
        long then = fix.getElapsedRealtimeNanos();
        return then > now ? 0 : (now - then) / 1_000_000L;
    }

    private static float altitude(Location fix) {
        return fix.hasAltitude() ? (float) fix.getAltitude() : Float.NaN;
    }

    private static float vertical(Location fix) {
        return fix.hasVerticalAccuracy() ? fix.getVerticalAccuracyMeters() : -1f;
    }

    private static float speed(Location fix) {
        return fix.hasSpeed() ? fix.getSpeed() : -1f;
    }

    private static float course(Location fix) {
        return fix.hasBearing() ? fix.getBearing() : -1f;
    }

    private static int nextGeneration() {
        int generation = GENERATION.getAndUpdate(current -> current == Integer.MAX_VALUE ? 1 : current + 1);
        return generation == 0 ? 1 : generation;
    }
}
