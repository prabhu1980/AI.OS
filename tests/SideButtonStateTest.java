// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** Synthetic panel connections and a monotonic test clock. */
public final class SideButtonStateTest {
    private static final class Panel implements SideButtonState.Key {
        boolean connected = true;
        final StringBuilder events = new StringBuilder();

        @Override public boolean send(boolean down) {
            if (!connected) return false;
            events.append(down ? 'D' : 'U');
            return true;
        }

        void expect(String expected) {
            if (!expected.contentEquals(events)) throw new AssertionError("Unexpected key sequence " + events);
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Unexpected side button state");
    }

    private static void deadlines() {
        SideButtonState state = new SideButtonState();
        Panel panel = new Panel();
        check(!state.request(null, 0) && !state.active());
        check(state.request(panel, 0));
        check(state.advance(0, true, false) == SideButtonState.FOCUS_MS);
        check(state.advance(100, true, false) == SideButtonState.FOCUS_MS - 100);
        panel.expect("");
        check(state.advance(SideButtonState.FOCUS_MS, true, true) == 0);
        check(!state.active());
        panel.expect("");

        check(state.request(panel, 1000));
        check(state.advance(1050, true, true) == SideButtonState.HOLD_MS);
        check(!state.request(panel, 1051));
        check(state.advance(1100, true, true) == SideButtonState.HOLD_MS - 50);
        check(state.advance(1050 + SideButtonState.HOLD_MS - 1, true, true) == 1);
        panel.expect("D");
        check(state.advance(1050 + SideButtonState.HOLD_MS, true, true) == 0);
        check(!state.active());
        state.cancel();
        state.advance(5000, true, true);
        panel.expect("DU");
    }

    private static void interruptions() {
        SideButtonState state = new SideButtonState();
        Panel panel = new Panel();
        check(state.request(panel, 0));
        state.cancel(); // Paused before focus returned.
        check(state.advance(1, true, true) == 0);
        check(state.request(panel, 2));
        check(state.advance(2, false, true) == 0); // Volume or lock already active.
        panel.expect("");

        check(state.request(panel, 10));
        check(state.advance(10, true, true) > 0);
        state.cancel(); // Volume key must release the side button before going down.
        state.cancel();
        panel.expect("DU");
        check(state.request(panel, 20));
        check(state.advance(20, true, true) > 0);
        check(state.advance(21, true, false) == 0);
        panel.expect("DUDU");
        check(state.request(panel, 30));
        check(state.advance(30, true, true) > 0);
        check(state.advance(31, false, true) == 0);
        panel.expect("DUDUDU");
    }

    private static void reconnect() {
        SideButtonState state = new SideButtonState();
        Panel old = new Panel(), fresh = new Panel();
        check(state.request(old, 0));
        old.connected = false;
        check(state.advance(10, true, true) == 0);
        check(!state.active());
        old.expect("");
        old.connected = true;
        check(state.request(old, 20));
        check(state.advance(20, true, true) > 0);
        old.connected = false;
        check(!state.request(fresh, 21));
        state.cancel();
        old.expect("D");
        fresh.expect("");
        check(state.request(fresh, 22));
        check(state.advance(22, true, true) > 0);
        check(state.advance(6000, true, true) == 0);
        fresh.expect("DU");
    }

    public static void main(String[] args) {
        deadlines();
        interruptions();
        reconnect();
        System.out.println("SideButtonStateTest passed");
    }
}
