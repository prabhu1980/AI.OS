// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Host fix for net.aios.location. The daemon sees 52 bytes. The file also stores the boot time of the write. No coordinates are logged. */
public final class LocationFix {
    public static final long MAX_AGE_MS = 120_000L;

    private LocationFix() {}

    public static byte[] pack(int generation, long ageMs, double latitude, double longitude,
            float altitude, float horizontal, float vertical, float speed, float course) {
        if (generation == 0 || ageMs < 0) return null;
        if (!finite(latitude) || !finite(longitude) || !finite(horizontal)) return null;
        if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) return null;
        if (!(horizontal > 0)) return null;
        ByteBuffer out = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(generation);
        out.putInt(0);
        out.putLong(ageMs);
        out.putDouble(latitude);
        out.putDouble(longitude);
        out.putFloat(altitude);
        out.putFloat(horizontal);
        out.putFloat(vertical);
        out.putFloat(speed);
        out.putFloat(course);
        return out.array();
    }

    /** The 52-byte fix plus the host boot time, in nanoseconds, when it was written. */
    public static byte[] record(int generation, long ageMs, double latitude, double longitude,
            float altitude, float horizontal, float vertical, float speed, float course, long publishedBootNs) {
        byte[] fix = pack(generation, ageMs, latitude, longitude, altitude, horizontal, vertical, speed, course);
        if (fix == null || publishedBootNs < 0) return null;
        ByteBuffer out = ByteBuffer.allocate(60).order(ByteOrder.LITTLE_ENDIAN);
        out.put(fix);
        out.putLong(publishedBootNs);
        return out.array();
    }

    /**
     * Age of a stored fix at {@code nowBootNs}. A backwards boot clock, or an age that no longer
     * fits, returns {@link Long#MAX_VALUE} so the fix is not served.
     */
    public static long ageAt(long ageAtPublishMs, long publishedBootNs, long nowBootNs) {
        if (ageAtPublishMs < 0 || publishedBootNs < 0 || nowBootNs < publishedBootNs) return Long.MAX_VALUE;
        long elapsedMs = (nowBootNs - publishedBootNs) / 1_000_000L;
        if (elapsedMs > Long.MAX_VALUE - ageAtPublishMs) return Long.MAX_VALUE;
        return ageAtPublishMs + elapsedMs;
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
