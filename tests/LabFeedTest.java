// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

public final class LabFeedTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("lab feed check failed");
    }

    public static void main(String[] args) {
        check("01:25:12".equals(LabFeed.clock(1, 25, 12)));
        String event = LabFeed.event("01:25:12", "Battery -> 15% (Unplugged) · pushed to guest");
        check(event.equals("01:25:12 · Battery -> 15% (Unplugged) · pushed to guest"));
        String gps = LabFeed.event("01:25:18", "GPS -> Tokyo (walk on)");
        check(gps.contains("Tokyo") && !gps.contains("35."));
        String health = LabFeed.health(true, true, false, true, true, false);
        check(health.contains("Battery"));
        check(health.contains("Radio"));
        check(health.contains("Location"));
        check(health.contains("Motion"));
        check(health.contains("Camera"));
        check(health.contains("AIOS Link"));
        check(health.contains("waiting") || health.contains("Waiting") || health.contains("off")
                || health.contains("Off") || health.contains("not"));
        LabFeed feed = new LabFeed();
        feed.add(event);
        feed.add(gps);
        check(feed.recent().contains(event) && feed.recent().contains(gps));
        String snapshot = feed.snapshot("hal 1\npower host percent=15 charging=0 save=0\n", health);
        check(snapshot.contains("percent=15"));
        check(snapshot.contains("Battery -> 15%"));
        check(snapshot.contains("Tokyo"));
        check(!snapshot.contains("35.68") && !snapshot.contains("139.76"));
        check(!snapshot.toLowerCase().contains("imei"));
        for (int i = 0; i < 20; i++) feed.add(LabFeed.event("01:26:00", "step " + i));
        check(feed.size() <= LabFeed.LIMIT);
        check(feed.recent().contains("step 19"));
        check(!feed.recent().contains("step 0"));
        System.out.println("LabFeedTest passed");
    }
}
