// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;

import java.util.Locale;

/** iPhone boot controls. Reads public Android telemetry only on demand. */
final class Performance {
    private static final String PREF = "aios-performance";
    private static final String MODE = "mode";

    private Performance() {}

    static String mode(Context c) {
        return ResourcePolicy.normalize(c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getString(MODE, ResourcePolicy.ADAPTIVE));
    }

    static void setMode(Context c, String mode) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(MODE, ResourcePolicy.normalize(mode)).apply();
    }

    private static ActivityManager.MemoryInfo memory(Context c) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ActivityManager manager = c.getSystemService(ActivityManager.class);
        if (manager != null) manager.getMemoryInfo(info);
        return info;
    }

    static int thermal(PowerManager power) {
        if (Build.VERSION.SDK_INT < 29 || power == null) return -1;
        try {
            return power.getCurrentThermalStatus();
        } catch (RuntimeException unavailable) {
            // Some devices lack a working thermal service.
            return -1;
        }
    }

    private static ResourcePolicy sample(Context c, boolean saver, int thermal) {
        ActivityManager.MemoryInfo info = memory(c);
        return ResourcePolicy.decide(mode(c), info.totalMem, info.availMem, info.threshold,
                info.lowMemory, saver, thermal);
    }

    private static ResourcePolicy sample(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        return sample(c, power != null && power.isPowerSaveMode(), thermal(power));
    }

    // Kernel reads this once before resolving CLI overrides and the shared GPU geometry.
    static int scale(Context c, int requested) {
        return Device.current(c) == Device.PHONE ? sample(c).scale(requested) : requested;
    }

    // GPU initialization can change available RAM. Resample when fixing --refresh.
    static int refresh(Context c, int requested) {
        return Device.current(c) == Device.PHONE ? sample(c).refresh(requested) : requested;
    }

    static String summary(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        boolean saver = power != null && power.isPowerSaveMode();
        ResourcePolicy policy = sample(c, saver, thermal(power));
        SharedPreferences prefs = c.getSharedPreferences(PhoneDisplay.PREFS, Context.MODE_PRIVATE);
        int quality = policy.scale(prefs.getInt(PhoneDisplay.SCALE, 3));
        int scale = new PhoneDisplay(prefs.getInt(PhoneDisplay.WIDTH, 390), quality, saver).scale;
        int hz = policy.refresh(Gpu.RefreshMode.current(c).hz);
        return "Next iPhone boot · " + scale + "× · "
                + (hz == 0 ? "Auto refresh" : "Up to " + hz + " Hz")
                + (policy.reason.isEmpty() ? "" : " · " + policy.reason);
    }

    static String resources(Context c) {
        ActivityManager.MemoryInfo info = memory(c);
        double gib = 1L << 30;
        String ram = info.totalMem <= 0 ? "RAM status unavailable" :
                String.format(Locale.getDefault(), "%.1f of %.1f GiB RAM available",
                        info.availMem / gib, info.totalMem / gib);
        long storage = c.getFilesDir().getUsableSpace();
        return ram + " · " + storage / 1_000_000_000L + " GB storage free";
    }

    static String conditions(Context c) {
        PowerManager power = c.getSystemService(PowerManager.class);
        String saver = power == null ? "unknown" : power.isPowerSaveMode() ? "on" : "off";
        String heat;
        int status = thermal(power);
        switch (status) {
            case PowerManager.THERMAL_STATUS_NONE: heat = "No thermal throttling"; break;
            case PowerManager.THERMAL_STATUS_LIGHT: heat = "Light thermal throttling"; break;
            case PowerManager.THERMAL_STATUS_MODERATE: heat = "Moderate thermal throttling"; break;
            case -1: heat = "Thermal status unavailable"; break;
            default: heat = "High heat, let the phone cool";
        }
        int cap = ResourcePolicy.liveRate(mode(c), 120, status);
        return "Battery saver " + saver + " · " + heat
                + (cap == 120 ? "" : " · Display target ≤ " + cap + " Hz");
    }
}
