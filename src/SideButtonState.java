// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** One bounded iOS side-button hold. All calls run on the panel's UI thread. */
final class SideButtonState {
    // A dialog temporarily owns window focus. Never replay a request after switching apps.
    static final long FOCUS_MS = 600, HOLD_MS = 1200;

    interface Key {
        /** False if this exact panel connection no longer exists. */
        boolean send(boolean down);
    }

    private Key key;
    private boolean held;
    private long since;

    boolean active() { return key != null; }

    boolean request(Key connection, long now) {
        if (key != null || connection == null) return false;
        key = connection;
        since = now;
        return true;
    }

    /** Return the remaining time to the next deadline, or zero when idle. */
    long advance(long now, boolean eligible, boolean focused) {
        if (key == null) return 0;
        long elapsed = now - since;
        if (!eligible || elapsed < 0 || elapsed >= (held ? HOLD_MS : FOCUS_MS)
                || (held && !focused)) {
            cancel();
            return 0;
        }
        if (held) return HOLD_MS - elapsed;
        if (!focused) return FOCUS_MS - elapsed;
        if (!key.send(true)) {
            key = null;
            return 0;
        }
        since = now;
        held = true;
        return HOLD_MS;
    }

    void cancel() {
        Key previous = key;
        boolean release = held;
        key = null;
        held = false;
        if (release) previous.send(false);
    }
}
