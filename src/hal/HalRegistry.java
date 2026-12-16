// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Dispatches every subsystem. Disabled modules do not read the host facts. */
public final class HalRegistry {
    private HalRegistry() {}

    /** Android signal bars as a dBm bucket. Unknown bars use the virtual-line fallback. */
    public static int rssiDbm(int bars) {
        return HalModules.rssiDbm(bars);
    }

    public static List<HalReport> sample(HostFacts facts, HalConfig config) {
        if (facts == null || config == null) throw new IllegalArgumentException();
        List<HalReport> reports = new ArrayList<HalReport>();
        for (HalModule module : HalModules.ALL) {
            if (!config.enabled(module.id())) {
                reports.add(new HalReport(module.id(), "unavailable", "disabled=1"));
            } else {
                reports.add(module.sample(facts));
            }
        }
        return Collections.unmodifiableList(reports);
    }

    /** Guest-visible text. No coordinates or identifiers. Empty when the result would not fit. */
    public static String snapshot(HostFacts facts, HalConfig config) {
        StringBuilder text = new StringBuilder("hal 1\n");
        for (HalReport report : sample(facts, config)) {
            String line = report.line();
            if (!line.matches("[a-z0-9= .\\-]{1,96}")) return "";
            text.append(line).append('\n');
        }
        String value = text.toString();
        if (value.length() > 1024 || value.split("\n", -1).length > 22) return "";
        return value;
    }
}
