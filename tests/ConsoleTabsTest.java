// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

public final class ConsoleTabsTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError("console tabs check failed");
    }

    public static void main(String[] args) {
        check(ConsoleTabs.OVERVIEW == 0 && ConsoleTabs.LIMITS == 1);
        check(ConsoleTabs.COMPAT_DEFAULT == ConsoleTabs.OVERVIEW);
        check("Overview".equals(ConsoleTabs.compatTitle(ConsoleTabs.OVERVIEW)));
        check("Limits".equals(ConsoleTabs.compatTitle(ConsoleTabs.LIMITS)));
        check(ConsoleTabs.clampCompat(-1) == ConsoleTabs.OVERVIEW);
        check(ConsoleTabs.clampCompat(4) == ConsoleTabs.LIMITS);
        check(ConsoleTabs.showsOverview(ConsoleTabs.COMPAT_DEFAULT));
        check(!ConsoleTabs.showsLimits(ConsoleTabs.COMPAT_DEFAULT));
        check(ConsoleTabs.showsLimits(ConsoleTabs.LIMITS));
        check(ConsoleTabs.nextCompat(ConsoleTabs.OVERVIEW) == ConsoleTabs.LIMITS);
        check(ConsoleTabs.nextCompat(ConsoleTabs.LIMITS) == ConsoleTabs.OVERVIEW);
        System.out.println("ConsoleTabsTest passed");
    }
}
