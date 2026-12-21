// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** Compatibility screen pages. Overview opens first. */
public final class ConsoleTabs {
    public static final int OVERVIEW = 0;
    public static final int LIMITS = 1;
    public static final int COMPAT_DEFAULT = OVERVIEW;

    private ConsoleTabs() {}

    public static String compatTitle(int page) {
        return clampCompat(page) == LIMITS ? "Limits" : "Overview";
    }

    public static int clampCompat(int page) {
        if (page < OVERVIEW) return OVERVIEW;
        if (page > LIMITS) return LIMITS;
        return page;
    }

    public static boolean showsOverview(int page) {
        return clampCompat(page) == OVERVIEW;
    }

    public static boolean showsLimits(int page) {
        return clampCompat(page) == LIMITS;
    }

    public static int nextCompat(int page) {
        return clampCompat(page) == OVERVIEW ? LIMITS : OVERVIEW;
    }
}
