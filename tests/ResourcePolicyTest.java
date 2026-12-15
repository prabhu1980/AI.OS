// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** Run with plain javac and java. No Android SDK or assertion flags required. */
public final class ResourcePolicyTest {
    private static final long GIB = 1L << 30;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void expect(ResourcePolicy p, int scale, int hz, String message) {
        check(p.scale(3) == scale && p.refresh(0) == hz, message);
        check(p.scale(2) == 2 && p.refresh(30) == 30, "Must preserve tighter user settings");
        check(p.refresh(60) == (hz == 30 ? 30 : 60), "Wrong 60 Hz override");
        check(p.scale(-1) == (p.reduceScale ? 2 : -1), "Auto scale delegation");
    }

    public static void main(String[] args) {
        check("adaptive".equals(ResourcePolicy.normalize(null)), "Default");
        check("adaptive".equals(ResourcePolicy.normalize("unknown")), "Invalid pref");
        check("responsive".equals(ResourcePolicy.normalize("responsive")), "Saved preference");
        check("manual".equals(ResourcePolicy.normalize("manual")), "Saved preference");

        expect(ResourcePolicy.decide("adaptive", 12*GIB, 5*GIB, GIB, false, false, -1),
                3, 0, "Normal headroom on API 26–28");
        expect(ResourcePolicy.decide("responsive", 12*GIB, 5*GIB, GIB, false, false, 0),
                2, 0, "Prefer lower pixel count without reducing refresh");
        expect(ResourcePolicy.decide("adaptive", 8*GIB, 3*GIB - 1, GIB, false, false, 0),
                2, 60, "Respect OS threshold when computing available headroom");
        expect(ResourcePolicy.decide("adaptive", 8*GIB, 3*GIB, GIB, false, false, 1),
                3, 0, "At the 2 GiB boundary");
        expect(ResourcePolicy.decide("adaptive", 12*GIB, 4*GIB - 1, GIB, false, false, 0),
                2, 60, "12 GiB phone");
        expect(ResourcePolicy.decide("adaptive", 24*GIB, 4*GIB, GIB, false, false, 0),
                3, 0, "Margin does not grow without bound");

        for (String mode : new String[]{"adaptive", "responsive"}) {
            expect(ResourcePolicy.decide(mode, 0, 0, 0, false, false, 0), 2, 60, "Unavailable RAM");
            expect(ResourcePolicy.decide(mode, 12*GIB, GIB, GIB, false, false, 0), 2, 30, "Threshold");
            expect(ResourcePolicy.decide(mode, 12*GIB, 6*GIB, GIB, true, true, 0), 2, 30, "Low RAM");
            expect(ResourcePolicy.decide(mode, 12*GIB, 6*GIB, GIB, false, true, 0), 2, 60, "Saver");
            expect(ResourcePolicy.decide(mode, 12*GIB, 6*GIB, GIB, false, false, 2), 2, 60, "Warm");
            for (int thermal = 3; thermal <= 6; thermal++)
                expect(ResourcePolicy.decide(mode, 12*GIB, 6*GIB, GIB, false, true, thermal),
                        2, 30, "High heat overrides saver");
        }
        expect(ResourcePolicy.decide("manual", 8*GIB, GIB, GIB, true, true, 4),
                3, 0, "Manual leaves all decisions to the original runtime");

        for (String mode : new String[]{"adaptive", "responsive", "manual"}) {
            for (int hz : new int[]{0, 24, 30, 48, 60, 90, 120, 144, 165}) {
                for (int thermal = -1; thermal <= 6; thermal++) {
                    int limit = ResourcePolicy.liveRate(mode, hz, thermal);
                    int expected = mode.equals("manual") || thermal < 2 ? hz
                            : Math.min(hz, thermal == 2 ? 60 : 30);
                    check(limit == expected, "Foreground rate must preserve low caps and manual settings");
                    boolean responsive = mode.equals("responsive") && thermal >= 0 && thermal < 2;
                    check(ResourcePolicy.lowLatency(mode, true, false, thermal) == responsive, "Latency guard");
                    check(!ResourcePolicy.lowLatency(mode, false, false, thermal), "Inactive panel");
                    check(!ResourcePolicy.lowLatency(mode, true, true, thermal), "Saver disables latency hints");
                }
            }
        }
        System.out.println("ResourcePolicyTest passed");
    }
}
