// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.LabOverride;

public final class LabWalkSessionTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("lab walk session check failed");
    }

    public static void main(String[] args) {
        LabWalkSession session = new LabWalkSession();
        LabOverride tokyo = LabOverride.none().withPlace("tokyo").withWalk(true);
        session.setHardwareVisible(true);
        session.afterSave(tokyo);
        check(session.walking() && session.shouldRun(tokyo));
        check(Math.abs(session.originLatitude() - LabOverride.TOKYO_LATITUDE) < 0.000001);
        check(Math.abs(session.originLongitude() - LabOverride.TOKYO_LONGITUDE) < 0.000001);
        double[] first = session.advance();
        check(LabWalk.meters(LabOverride.TOKYO_LATITUDE, LabOverride.TOKYO_LONGITUDE, first[0], first[1]) > 4);
        check(session.step() == 1);

        // Bug #1: cycling Lab GPS while walk is active must retarget the origin immediately.
        LabOverride london = tokyo.withPlace("london").withWalk(true);
        session.afterSave(london);
        check(session.walking() && session.step() == 0);
        check("london".equals(session.place()));
        check(Math.abs(session.originLatitude() - LabOverride.LONDON_LATITUDE) < 0.000001);
        check(Math.abs(session.originLongitude() - LabOverride.LONDON_LONGITUDE) < 0.000001);
        double[] next = session.advance();
        check(LabWalk.meters(LabOverride.LONDON_LATITUDE, LabOverride.LONDON_LONGITUDE, next[0], next[1]) < 16);
        check(LabWalk.meters(LabOverride.TOKYO_LATITUDE, LabOverride.TOKYO_LONGITUDE, next[0], next[1]) > 1000);
        check(!Double.toString(next[0]).contains("35.68"));

        LabOverride island = london.withPlace("null").withWalk(true);
        session.afterSave(island);
        check(session.originLatitude() == LabOverride.LAB_LATITUDE);
        check(session.originLongitude() == LabOverride.LAB_LONGITUDE);
        double[] islandStep = session.advance();
        check(LabWalk.meters(0, 0, islandStep[0], islandStep[1]) < 16);

        LabOverride sf = island.withPlace("sf").withWalk(true);
        session.afterSave(sf);
        check(Math.abs(session.originLatitude() - LabOverride.SF_LATITUDE) < 0.000001);
        double[] sfStep = session.advance();
        check(LabWalk.meters(LabOverride.SF_LATITUDE, LabOverride.SF_LONGITUDE, sfStep[0], sfStep[1]) < 16);
        check(LabWalk.meters(0, 0, sfStep[0], sfStep[1]) > 1000);

        // Same landmark keeps the walk in progress.
        int before = session.step();
        session.afterSave(sf);
        check(session.step() == before && session.walking());

        // Bug #2: pause clears Hardware visibility; resume on the same screen must restore the walk.
        session.setHardwareVisible(false);
        check(!session.hardwareVisible());
        check(!session.shouldRun(sf));
        session.pauseClock();
        check(!session.walking());
        session.setHardwareVisible(true);
        check(session.hardwareVisible());
        check(session.shouldRun(sf));
        session.resumeClock(sf);
        check(session.walking() && session.shouldRun(sf));
        check(Math.abs(session.originLatitude() - LabOverride.SF_LATITUDE) < 0.000001);

        // Link can keep the walk alive while Hardware is hidden.
        session.setHardwareVisible(false);
        session.setLinkOpen(true);
        check(session.shouldRun(sf));
        session.setLinkOpen(false);
        check(!session.shouldRun(sf));

        session.afterSave(LabOverride.none());
        check(!session.walking() && session.step() == 0);
        System.out.println("LabWalkSessionTest passed");
    }
}
