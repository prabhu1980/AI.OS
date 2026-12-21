// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

public final class HardwarePagesTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("hardware pages check failed");
    }

    public static void main(String[] args) {
        check(HardwarePages.LAB == 0 && HardwarePages.SENSORS == 1 && HardwarePages.FEED == 2);
        check(HardwarePages.DEFAULT == HardwarePages.LAB);
        check(HardwarePages.count() == 3);
        check("Lab".equals(HardwarePages.title(HardwarePages.LAB)));
        check("Sensors".equals(HardwarePages.title(HardwarePages.SENSORS)));
        check("Feed".equals(HardwarePages.title(HardwarePages.FEED)));
        check(HardwarePages.clamp(-4) == HardwarePages.LAB);
        check(HardwarePages.clamp(9) == HardwarePages.FEED);
        check(HardwarePages.clamp(HardwarePages.SENSORS) == HardwarePages.SENSORS);
        check(HardwarePages.showsLab(HardwarePages.DEFAULT));
        check(!HardwarePages.showsSensors(HardwarePages.DEFAULT));
        check(!HardwarePages.showsFeed(HardwarePages.DEFAULT));
        check(HardwarePages.showsSensors(HardwarePages.SENSORS));
        check(HardwarePages.showsFeed(HardwarePages.FEED));
        check(!HardwarePages.showsLab(HardwarePages.FEED));
        check(HardwarePages.next(HardwarePages.LAB) == HardwarePages.SENSORS);
        check(HardwarePages.next(HardwarePages.SENSORS) == HardwarePages.FEED);
        check(HardwarePages.next(HardwarePages.FEED) == HardwarePages.LAB);
        System.out.println("HardwarePagesTest passed");
    }
}
