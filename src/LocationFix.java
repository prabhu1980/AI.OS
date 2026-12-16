// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 52-byte host fix for net.aios.location. No coordinates are logged. */
public final class LocationFix {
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

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
