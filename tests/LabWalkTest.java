// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

public final class LabWalkTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("lab walk check failed");
    }

    public static void main(String[] args) {
        double[] origin = LabWalk.step(35.681236, 139.767125, 0);
        check(origin[0] == 35.681236 && origin[1] == 139.767125);
        double[] first = LabWalk.step(35.681236, 139.767125, 1);
        check(first[0] != 35.681236 || first[1] != 139.767125);
        double meters = LabWalk.meters(35.681236, 139.767125, first[0], first[1]);
        check(meters > 4 && meters < 16);
        double[] second = LabWalk.step(35.681236, 139.767125, 2);
        check(LabWalk.meters(first[0], first[1], second[0], second[1]) > 4);
        double[] later = LabWalk.step(35.681236, 139.767125, 12);
        check(later[0] >= -90 && later[0] <= 90 && later[1] >= -180 && later[1] <= 180);
        double[] island = LabWalk.step(0, 0, 3);
        check(island[0] >= -90 && island[0] <= 90);
        check(LabWalk.step(0, 0, -1)[0] == 0);
        System.out.println("LabWalkTest passed");
    }
}
