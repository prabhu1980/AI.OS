// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class LocationFixTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("location fix check failed");
    }

    public static void main(String[] args) {
        byte[] packed = LocationFix.pack(7, 1500L, 12.5, -77.25, Float.NaN, 8f, -1f, -1f, -1f);
        check(packed != null && packed.length == 52);
        ByteBuffer view = ByteBuffer.wrap(packed).order(ByteOrder.LITTLE_ENDIAN);
        check(view.getInt(0) == 7 && view.getInt(4) == 0 && view.getLong(8) == 1500L);
        check(view.getDouble(16) == 12.5 && view.getDouble(24) == -77.25);
        check(view.getFloat(36) == 8f && Float.isNaN(view.getFloat(32)));
        check(LocationFix.pack(0, 0, 1, 1, 0, 1, 0, 0, 0) == null);
        check(LocationFix.pack(1, -1, 1, 1, 0, 1, 0, 0, 0) == null);
        check(LocationFix.pack(1, 0, 91, 0, 0, 1, 0, 0, 0) == null);
        check(LocationFix.pack(1, 0, 0, 181, 0, 1, 0, 0, 0) == null);
        check(LocationFix.pack(1, 0, 0, 0, 0, 0, 0, 0, 0) == null);
        check(LocationFix.pack(1, 0, Double.NaN, 0, 0, 1, 0, 0, 0) == null);
        System.out.println("LocationFixTest passed");
    }
}
