// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.HalConfig;
import dev.aios.mobile.hal.HalRegistry;
import dev.aios.mobile.hal.HostFacts;
import dev.aios.mobile.hal.LabOverride;

public final class LabOverrideTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("lab override check failed");
    }

    public static void main(String[] args) {
        LabOverride lab = LabOverride.parse("lab 1\nairplane 1\nbars 0\nbattery 15\nfix 0.000000 0.000000 25.0\n");
        check(lab.engaged() && lab.hasFix() && lab.airplane() && lab.bars() == 0 && lab.batteryPercent() == 15);
        check(lab.summary().contains("lab fix") && !lab.summary().contains("0.000"));
        LabOverride again = LabOverride.parse(lab.render());
        check(again.hasFix() && again.airplane() && again.bars() == 0 && again.batteryPercent() == 15);
        HostFacts host = HostFacts.builder().airplane(false).signalBars(4).batteryPercent(90)
                .cameraBack(true).rat("lte").build();
        HostFacts applied = lab.apply(host);
        String snapshot = HalRegistry.snapshot(applied, HalConfig.all());
        check(snapshot.contains("\nradio host airplane=1 bars=0"));
        check(snapshot.contains("percent=15"));
        check(snapshot.contains("back=1"));
        check(snapshot.contains("\nlocation host fix=1"));
        check(LabOverride.none().apply(host) == host);
        boolean rejected = false;
        try { LabOverride.parse("lab 1\nfix 91 0 5\n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);
        rejected = false;
        try { LabOverride.parse("lab 1\nbars 9\n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);
        check(!LabOverride.invalid().engaged() && LabOverride.invalid().batteryPercent() == null);
        check(LabOverride.nextBars(null) == 0 && LabOverride.nextBars(0) == 2
                && LabOverride.nextBars(2) == 4 && LabOverride.nextBars(4) == null);
        check(LabOverride.nextBattery(null) == 15 && LabOverride.nextBattery(15) == 100
                && LabOverride.nextBattery(100) == null);
        System.out.println("LabOverrideTest passed");
    }
}
