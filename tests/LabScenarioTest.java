// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.HostFacts;
import dev.aios.mobile.hal.LabOverride;

public final class LabScenarioTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("lab scenario check failed");
    }

    public static void main(String[] args) {
        HostFacts host = HostFacts.builder().airplane(false).signalBars(3).batteryPercent(82)
                .charging(false).rat("lte").locationFresh(true).build();

        LabOverride real = LabScenario.apply("real");
        check(!real.engaged() && "real".equals(LabScenario.matching(real)));
        check("Real phone".equals(LabScenario.modeChip(real)));
        check(LabScenario.action("real").contains("Real phone"));
        check(!LabScenario.action("real").contains("35."));

        LabOverride low = LabScenario.apply("low");
        check(low.batteryPercent() == 15 && low.bars() == 1 && "lte".equals(low.rat()));
        check("unplugged".equals(low.charge()) && Boolean.FALSE.equals(low.airplane()));
        check("low".equals(LabScenario.matching(low)));
        check("Lab active".equals(LabScenario.modeChip(low)));
        check(LabScenario.batteryChip(low, host).contains("15%"));
        check(LabScenario.signalChip(low, host).contains("1 bar"));
        check("Low battery".equals(LabScenario.action("low")));
        check(LabScenario.title("low").equals("Low Battery"));
        check(LabScenario.detail("low").equals("15% · 1 bar"));

        LabOverride plane = LabScenario.apply("airplane");
        check(Boolean.TRUE.equals(plane.airplane()) && plane.bars() == 0 && "none".equals(plane.rat()));
        check("airplane".equals(LabScenario.matching(plane)));
        check(LabScenario.signalChip(plane, host).contains("No signal")
                || LabScenario.signalChip(plane, host).contains("Airplane"));
        check("Airplane".equals(LabScenario.action("airplane")));
        check(LabScenario.detail("airplane").equals("No signal"));

        LabOverride full = LabScenario.apply("full");
        check(full.batteryPercent() == 100 && full.bars() == 4 && "nr".equals(full.rat()));
        check("full".equals(full.charge()) && Boolean.FALSE.equals(full.airplane()));
        check("full".equals(LabScenario.matching(full)));
        check(LabScenario.batteryChip(full, host).contains("100%"));
        check(LabScenario.signalChip(full, host).contains("5G") && LabScenario.signalChip(full, host).contains("4"));
        check("Full 5G".equals(LabScenario.action("full")));
        check(LabScenario.detail("full").equals("100% · 4 bars"));

        // Each preset is a complete write: applying Full 5G after Low battery replaces the lab state.
        LabOverride afterLow = LabScenario.apply("low");
        LabOverride afterFull = LabScenario.apply("full");
        check(afterLow.batteryPercent() == 15 && afterFull.batteryPercent() == 100);
        check("full".equals(LabScenario.matching(afterFull)));
        LabOverride cleared = LabScenario.apply("real");
        check("real".equals(LabScenario.matching(cleared)) && !cleared.engaged());

        LabOverride tokyoWalk = LabOverride.none().withPlace("tokyo").withWalk(true);
        check(LabScenario.gpsChip(tokyoWalk).equals("GPS · Tokyo"));
        check(LabScenario.walkChip(tokyoWalk).equals("Walk · On"));
        check(!LabScenario.gpsChip(tokyoWalk).contains("35."));
        check(!LabScenario.statusStrip(tokyoWalk, host).contains("35.68"));
        check(!LabScenario.statusStrip(tokyoWalk, host).contains("139.76"));
        check(LabScenario.statusStrip(tokyoWalk, host).contains("Tokyo"));
        check(LabScenario.controlValue("gps", tokyoWalk, host).contains("Tokyo"));
        check(LabScenario.controlValue("walk", tokyoWalk, host).contains("On"));
        check(LabScenario.controlValue("battery", low, host).contains("15%"));
        check(LabScenario.controlValue("network", full, host).contains("5G"));
        check(LabScenario.controlValue("airplane", plane, host).contains("On"));

        LabFeed feed = new LabFeed();
        feed.add(LabFeed.event("01:25:00", LabScenario.action("full")));
        feed.add(LabFeed.event("01:25:04", LabScenario.action("airplane")));
        feed.add(LabFeed.event("01:25:08", LabScenario.action("low")));
        feed.add(LabFeed.event("01:25:12", LabScenario.action("real")));
        String last = feed.recent(3);
        check(last.contains("Real phone") && last.contains("Low battery") && last.contains("Airplane"));
        check(!last.contains("Full 5G"));
        check(!last.contains("35."));

        check(LabScenario.ids().length == 4);
        check("low".equals(LabScenario.ids()[0]) && "airplane".equals(LabScenario.ids()[1]));
        check("full".equals(LabScenario.ids()[2]) && "real".equals(LabScenario.ids()[3]));
        System.out.println("LabScenarioTest passed");
    }
}
