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
        check(lab.summary().contains("Null Island") && !lab.summary().contains("0.000"));
        LabOverride again = LabOverride.parse(lab.render());
        check(again.hasFix() && again.airplane() && again.bars() == 0 && again.batteryPercent() == 15);
        HostFacts host = HostFacts.builder().airplane(false).signalBars(4).batteryPercent(90)
                .charging(true).cameraBack(true).rat("lte").build();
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

        LabOverride charged = LabOverride.parse(
                "lab 1\nbattery 15\ncharge unplugged\nrat lte\nbars 1\nplace tokyo\n"
                        + "fix 35.681236 139.767125 25.0\nwalk 1\n");
        check("unplugged".equals(charged.charge()) && "lte".equals(charged.rat()));
        check("tokyo".equals(charged.place()) && charged.walk() && charged.hasFix());
        check(charged.summary().contains("Tokyo") && !charged.summary().contains("35.68"));
        check(!charged.summary().contains("139.76"));
        LabOverride chargedAgain = LabOverride.parse(charged.render());
        check("unplugged".equals(chargedAgain.charge()) && chargedAgain.walk()
                && "tokyo".equals(chargedAgain.place()));
        HostFacts radio = charged.apply(host);
        String radioSnap = HalRegistry.snapshot(radio, HalConfig.all());
        check(radioSnap.contains("bars=1") && radioSnap.contains("rat=lte"));
        check(radioSnap.contains("percent=15") && radioSnap.contains("charging=0"));

        LabOverride full = LabOverride.fullCharge5g();
        check(full.batteryPercent() == 100 && "full".equals(full.charge())
                && full.bars() == 4 && "nr".equals(full.rat()) && Boolean.FALSE.equals(full.airplane()));
        HostFacts fullFacts = full.apply(host);
        String fullSnap = HalRegistry.snapshot(fullFacts, HalConfig.all());
        check(fullSnap.contains("percent=100") && fullSnap.contains("charging=1")
                && fullSnap.contains("rat=nr") && fullSnap.contains("bars=4"));

        LabOverride low = LabOverride.lowBatteryWeakSignal();
        check(low.batteryPercent() == 15 && "unplugged".equals(low.charge())
                && low.bars() == 1 && "lte".equals(low.rat()));

        LabOverride plane = LabOverride.airplaneMode();
        check(Boolean.TRUE.equals(plane.airplane()) && plane.bars() == 0 && "none".equals(plane.rat()));
        HostFacts planeFacts = plane.apply(host);
        check(planeFacts.airplane() && planeFacts.signalBars() == 0);

        check(!LabOverride.none().engaged());
        check("charging".equals(LabOverride.nextCharge(null)));
        check("unplugged".equals(LabOverride.nextCharge("charging")));
        check("full".equals(LabOverride.nextCharge("unplugged")));
        check(LabOverride.nextCharge("full") == null);
        check("nr".equals(LabOverride.nextRat(null)));
        check("lte".equals(LabOverride.nextRat("nr")));
        check("umts".equals(LabOverride.nextRat("lte")));
        check("none".equals(LabOverride.nextRat("umts")));
        check(LabOverride.nextRat("none") == null);
        check("null".equals(LabOverride.nextPlace(null)));
        check("tokyo".equals(LabOverride.nextPlace("null")));
        check("sf".equals(LabOverride.nextPlace("tokyo")));
        check("london".equals(LabOverride.nextPlace("sf")));
        check(LabOverride.nextPlace("london") == null);

        LabOverride tokyo = LabOverride.none().withPlace("tokyo");
        check(tokyo.hasFix() && "tokyo".equals(tokyo.place()));
        check(Math.abs(tokyo.latitude() - 35.681236) < 0.000001);
        check(tokyo.summary().contains("Tokyo") && !tokyo.summary().contains("35."));
        LabOverride island = tokyo.withPlace("null");
        check(island.latitude() == 0 && island.longitude() == 0);
        LabOverride off = island.withPlace(null);
        check(!off.hasFix() && off.place() == null);

        rejected = false;
        try { LabOverride.parse("lab 1\ncharge plugged\n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);
        rejected = false;
        try { LabOverride.parse("lab 1\nrat 5g\n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);
        rejected = false;
        try { LabOverride.parse("lab 1\nplace paris\n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);

        System.out.println("LabOverrideTest passed");
    }
}
