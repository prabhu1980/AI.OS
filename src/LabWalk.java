// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/**
 * Gentle lab walk around a public landmark. Coordinates stay on the phone.
 * Step 0 is the origin. Later steps move about eight metres.
 */
public final class LabWalk {
    public static final double STEP_METERS = 8.0;
    private static final double METERS_PER_DEG = 111_320.0;

    private LabWalk() {}

    public static double[] step(double latitude, double longitude, int step) {
        if (step <= 0) return new double[]{latitude, longitude};
        double north = STEP_METERS * step;
        double east = STEP_METERS * ((step % 2 == 0) ? 0.35 : -0.25) * Math.min(step, 6);
        double lat = latitude + north / METERS_PER_DEG;
        double cos = Math.cos(Math.toRadians(latitude));
        double lon = longitude + east / (METERS_PER_DEG * (Math.abs(cos) < 0.01 ? 0.01 : cos));
        if (lat > 90) lat = 90;
        if (lat < -90) lat = -90;
        if (lon > 180) lon -= 360;
        if (lon < -180) lon += 360;
        return new double[]{lat, lon};
    }

    public static double meters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = (lat2 - lat1) * METERS_PER_DEG;
        double cos = Math.cos(Math.toRadians((lat1 + lat2) / 2));
        double dLon = (lon2 - lon1) * METERS_PER_DEG * (Math.abs(cos) < 0.01 ? 0.01 : cos);
        return Math.sqrt(dLat * dLat + dLon * dLon);
    }
}
