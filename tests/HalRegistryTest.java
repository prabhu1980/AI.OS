// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.HalConfig;
import dev.aios.mobile.hal.HalRegistry;
import dev.aios.mobile.hal.HalReport;
import dev.aios.mobile.hal.HostFacts;
import java.util.List;

public final class HalRegistryTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("HAL registry check failed");
    }

    private static HostFacts phone() {
        return HostFacts.builder()
                .airplane(false).signalBars(3).packetData(true).rat("lte")
                .accelerometer(true).gyroscope(true).magnetometer(true).barometer(true)
                .proximity(true).light(true).stepCounter(false)
                .locationFresh(true).cameraBack(true).cameraFront(true)
                .microphone(true).speaker(true).wifiOn(true).bluetoothOn(false).nfcPresent(false)
                .vibrator(true).biometricHardware(true)
                .batteryPercent(80).charging(true).powerSave(false).brightness(40).nightDisplay(true)
                .build();
    }

    public static void main(String[] args) {
        List<HalReport> reports = HalRegistry.sample(phone(), HalConfig.all());
        check(reports.size() == 17);
        check(reports.get(0).line().startsWith("radio host airplane=0 bars=3 data=1 rat=lte"));
        check(reports.get(0).line().contains("guest=synthetic"));
        check(reports.get(0).line().contains("rssi=-83"));
        String snapshot = HalRegistry.snapshot(phone(), HalConfig.all());
        check(snapshot.startsWith("hal 1\n"));
        check(snapshot.contains("\nlocation host fix=1 guest=unavailable\n"));
        check(snapshot.contains("\nenclave unavailable attestation=unavailable\n"));
        check(snapshot.contains("\npush unavailable token=unavailable\n"));
        check(snapshot.contains("\nbiometrics host hardware=1 match=unavailable\n"));
        check(snapshot.contains("\naudio host mic=1 speaker=1 call=unavailable\n"));
        check(!snapshot.contains("+") && !snapshot.contains("@"));
        String disabled = HalRegistry.snapshot(phone(), HalConfig.all().without("radio").without("camera"));
        check(disabled.contains("\nradio unavailable disabled=1\n"));
        check(disabled.contains("\ncamera unavailable disabled=1\n"));
        boolean threw = false;
        try { HalRegistry.sample(null, HalConfig.all()); }
        catch (IllegalArgumentException expected) { threw = true; }
        check(threw);
        HostFacts odd = HostFacts.builder().rat("carrier-name").signalBars(9).batteryPercent(140).build();
        String oddSnapshot = HalRegistry.snapshot(odd, HalConfig.all());
        check(oddSnapshot.contains("rat=unknown") && oddSnapshot.contains("bars=-1")
                && oddSnapshot.contains("percent=-1"));
        System.out.println("HalRegistryTest passed");
    }
}
