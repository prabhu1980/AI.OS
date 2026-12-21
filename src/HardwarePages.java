// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** Hardware screen pages. Lab is the default so scenario controls open first. */
public final class HardwarePages {
    public static final int LAB = 0;
    public static final int SENSORS = 1;
    public static final int FEED = 2;
    public static final int DEFAULT = LAB;
    private static final String[] TITLES = {"Lab", "Sensors", "Feed"};

    private HardwarePages() {}

    public static int count() {
        return TITLES.length;
    }

    public static String title(int page) {
        return TITLES[clamp(page)];
    }

    public static int clamp(int page) {
        if (page < LAB) return LAB;
        if (page > FEED) return FEED;
        return page;
    }

    public static boolean showsLab(int page) {
        return clamp(page) == LAB;
    }

    public static boolean showsSensors(int page) {
        return clamp(page) == SENSORS;
    }

    public static boolean showsFeed(int page) {
        return clamp(page) == FEED;
    }

    public static int next(int page) {
        int current = clamp(page);
        return current == FEED ? LAB : current + 1;
    }
}
