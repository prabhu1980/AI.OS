// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

/**
 * A subsystem reading. {@code kind} is host, synthetic, or unavailable.
 * {@code detail} is a short key=value list with no coordinates, names, or identifiers.
 */
public final class HalReport {
    final String id;
    final String kind;
    final String detail;

    HalReport(String id, String kind, String detail) {
        this.id = id;
        this.kind = kind;
        this.detail = detail;
    }

    public String line() {
        return id + " " + kind + " " + detail;
    }
}
