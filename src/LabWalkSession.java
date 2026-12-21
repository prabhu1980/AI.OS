// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.hal.LabOverride;

/**
 * Simulated-walk clock state. Origin follows the selected landmark.
 * Pause clears Hardware visibility; resume on the same screen restores it.
 */
public final class LabWalkSession {
    private boolean hardwareVisible;
    private boolean linkOpen;
    private boolean walking;
    private int step;
    private double originLat;
    private double originLon;
    private String place;

    public void setHardwareVisible(boolean visible) {
        hardwareVisible = visible;
    }

    public boolean hardwareVisible() {
        return hardwareVisible;
    }

    public void setLinkOpen(boolean open) {
        linkOpen = open;
    }

    public boolean walking() {
        return walking;
    }

    public int step() {
        return step;
    }

    public String place() {
        return place;
    }

    public double originLatitude() {
        return originLat;
    }

    public double originLongitude() {
        return originLon;
    }

    public boolean shouldRun(LabOverride lab) {
        return lab != null && lab.walk() && lab.hasFix() && (hardwareVisible || linkOpen);
    }

    /** After a lab write: start, stop, or retarget when the landmark changes. */
    public void afterSave(LabOverride next) {
        if (next != null && next.walk() && next.hasFix()) {
            if (!walking || !same(place, next.place())) retarget(next);
        } else {
            stop();
        }
    }

    public void retarget(LabOverride lab) {
        if (lab == null || !lab.hasFix()) {
            stop();
            return;
        }
        originLat = lab.originLatitude();
        originLon = lab.originLongitude();
        place = lab.place();
        step = 0;
        walking = true;
    }

    public void pauseClock() {
        walking = false;
    }

    public void resumeClock(LabOverride lab) {
        if (!shouldRun(lab)) {
            pauseClock();
            return;
        }
        if (!walking || !same(place, lab.place())) retarget(lab);
    }

    public double[] advance() {
        step++;
        return LabWalk.step(originLat, originLon, step);
    }

    public void stop() {
        walking = false;
        step = 0;
        place = null;
    }

    private static boolean same(String left, String right) {
        if (left == null) return right == null;
        return left.equals(right);
    }
}
