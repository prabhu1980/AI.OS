// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.HostFacts;
import dev.aios.mobile.hal.LabOverride;

/**
 * One-tap lab presets and compact Hardware labels. Never includes coordinates.
 */
public final class LabScenario {
    private static final String[] IDS = {"low", "airplane", "full", "real"};

    private LabScenario() {}

    public static String[] ids() {
        return IDS.clone();
    }

    public static LabOverride apply(String id) {
        if ("low".equals(id)) return LabOverride.lowBatteryWeakSignal();
        if ("airplane".equals(id)) return LabOverride.airplaneMode();
        if ("full".equals(id)) return LabOverride.fullCharge5g();
        if ("real".equals(id)) return LabOverride.none();
        throw new IllegalArgumentException("scenario");
    }

    public static String title(String id) {
        if ("low".equals(id)) return "Low Battery";
        if ("airplane".equals(id)) return "Airplane";
        if ("full".equals(id)) return "Full 5G";
        if ("real".equals(id)) return "Real Phone";
        throw new IllegalArgumentException("scenario");
    }

    public static String detail(String id) {
        if ("low".equals(id)) return "15% · 1 bar";
        if ("airplane".equals(id)) return "No signal";
        if ("full".equals(id)) return "100% · 4 bars";
        if ("real".equals(id)) return "Reset all";
        throw new IllegalArgumentException("scenario");
    }

    public static String action(String id) {
        if ("low".equals(id)) return "Low battery";
        if ("airplane".equals(id)) return "Airplane";
        if ("full".equals(id)) return "Full 5G";
        if ("real".equals(id)) return "Real phone";
        throw new IllegalArgumentException("scenario");
    }

    public static String matching(LabOverride lab) {
        if (lab == null || !lab.valid()) return null;
        if (!lab.engaged()) return "real";
        if (sameCore(lab, LabOverride.lowBatteryWeakSignal())) return "low";
        if (sameCore(lab, LabOverride.airplaneMode())) return "airplane";
        if (sameCore(lab, LabOverride.fullCharge5g())) return "full";
        return null;
    }

    public static String modeChip(LabOverride lab) {
        return lab != null && lab.engaged() ? "Lab active" : "Real phone";
    }

    public static String signalChip(LabOverride lab, HostFacts host) {
        boolean plane = lab != null && lab.airplane() != null ? lab.airplane()
                : host != null && host.airplane();
        if (plane) return "Airplane · No signal";
        String rat = radioLabel(lab == null ? null : lab.rat(), host);
        int bars = lab != null && lab.bars() != null ? lab.bars()
                : host == null ? -1 : host.signalBars();
        if (bars < 0) return rat;
        return rat + " · " + bars + (bars == 1 ? " bar" : " bars");
    }

    public static String batteryChip(LabOverride lab, HostFacts host) {
        int percent = lab != null && lab.batteryPercent() != null ? lab.batteryPercent()
                : host == null ? -1 : host.batteryPercent();
        boolean charging = charging(lab, host);
        if (percent < 0 || percent > 100) return charging ? "Battery · Charging" : "Battery";
        return "Battery " + percent + "%" + (charging ? " · Charging" : "");
    }

    public static String gpsChip(LabOverride lab) {
        if (lab == null || !lab.hasFix()) return "GPS · Real phone";
        return "GPS · " + LabOverride.placeLabel(lab.place());
    }

    public static String walkChip(LabOverride lab) {
        return lab != null && lab.walk() ? "Walk · On" : "Walk · Off";
    }

    public static String statusStrip(LabOverride lab, HostFacts host) {
        return modeChip(lab) + " · " + signalChip(lab, host) + " · "
                + batteryChip(lab, host) + " · " + gpsChip(lab);
    }

    public static String controlValue(String control, LabOverride lab, HostFacts host) {
        if (lab == null) lab = LabOverride.none();
        if ("airplane".equals(control)) {
            if (lab.airplane() == null) return "Airplane · Phone";
            return lab.airplane() ? "Airplane · On" : "Airplane · Off";
        }
        if ("signal".equals(control)) {
            if (lab.bars() == null) return "Signal · Phone";
            int bars = lab.bars();
            return "Signal · " + bars + (bars == 1 ? " bar" : " bars");
        }
        if ("battery".equals(control)) {
            if (lab.batteryPercent() == null) return "Battery · Phone";
            return "Battery · " + lab.batteryPercent() + "%";
        }
        if ("charging".equals(control)) {
            if (lab.charge() == null) return "Charging · Phone";
            return "Charging · " + LabOverride.chargeLabel(lab.charge());
        }
        if ("network".equals(control)) {
            if (lab.rat() == null) return "Network · Phone";
            return "Network · " + LabOverride.ratLabel(lab.rat());
        }
        if ("gps".equals(control)) {
            if (!lab.hasFix()) return "GPS · Phone";
            return "GPS · " + LabOverride.placeLabel(lab.place());
        }
        if ("walk".equals(control)) return walkChip(lab);
        throw new IllegalArgumentException("control");
    }

    private static boolean charging(LabOverride lab, HostFacts host) {
        if (lab != null && lab.charge() != null) {
            return "charging".equals(lab.charge()) || "full".equals(lab.charge());
        }
        return host != null && host.charging();
    }

    private static String radioLabel(String rat, HostFacts host) {
        String value = rat != null ? rat : host == null ? null : host.rat();
        if ("nr".equals(value)) return "5G";
        if ("lte".equals(value)) return "LTE";
        if ("umts".equals(value)) return "3G";
        if ("gsm".equals(value)) return "2G";
        if ("none".equals(value)) return "No service";
        return "Phone";
    }

    private static boolean sameCore(LabOverride lab, LabOverride preset) {
        return eq(lab.airplane(), preset.airplane())
                && eq(lab.bars(), preset.bars())
                && eq(lab.batteryPercent(), preset.batteryPercent())
                && eq(lab.charge(), preset.charge())
                && eq(lab.rat(), preset.rat());
    }

    private static boolean eq(Object left, Object right) {
        if (left == null) return right == null;
        return left.equals(right);
    }
}
