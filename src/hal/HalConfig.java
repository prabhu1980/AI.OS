// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Which subsystems may sample the host. A disabled module does not read hardware. */
public final class HalConfig {
    private final Set<String> disabled;

    private HalConfig(Set<String> disabled) {
        this.disabled = disabled;
    }

    public static HalConfig all() {
        return new HalConfig(Collections.<String>emptySet());
    }

    public HalConfig without(String id) {
        Set<String> next = new HashSet<String>(disabled);
        next.add(id);
        return new HalConfig(Collections.unmodifiableSet(next));
    }

    boolean enabled(String id) {
        return !disabled.contains(id);
    }
}
