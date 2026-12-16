// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

/** One hardware subsystem. It reads host facts and never claims a guest path it does not have. */
interface HalModule {
    String id();

    HalReport sample(HostFacts facts);
}
