// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.QmiNas.Attach;
import dev.aios.mobile.QmiNas.Rat;
import dev.aios.mobile.QmiNas.Registration;
import dev.aios.mobile.QmiNas.State;
import java.util.Arrays;

/** Independent wire fixtures. All states and QMUX identifiers are synthetic. */
public final class QmiNasTest {
    private static final String SUPPORTED = "01 0c00 00 03 fe 00 ffee 1e00 0000";
    private static final String SERVING = "01 0c00 00 03 08 00 34ab 2400 0000";
    private static final String FAILED = "01 1300 80 03 08 02 34ab 2400 0700 02 0400 0100 ";
    private static final String EMPTY = "01 1b00 80 03 08 02 34ab 2400 0f00 02 0400 0000 0000 01 0500 ";
    private static final String RADIO = "01 1c00 80 03 08 02 34ab 2400 1000 02 0400 0000 0000 01 0600 ";

    private static byte[] hex(String s) {
        String value = s.replace(" ", "");
        if (value.length() % 2 != 0) throw new AssertionError("Odd fixture length");
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < value.length(); i += 2)
            out[i / 2] = (byte) Integer.parseInt(value.substring(i, i + 2), 16);
        return out;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Unexpected NAS reply");
    }

    private static void expect(String request, State state, String reply) {
        byte[] data = hex(request);
        byte[] response = QmiNas.handle(data, state);
        check(Arrays.equals(hex(reply), response));
        check(Arrays.equals(data, hex(request)));
        Arrays.fill(response, (byte) 0);
        check(Arrays.equals(hex(reply), QmiNas.handle(data, state)));
    }

    private static void query() {
        expect(SUPPORTED, null, "01 1d00 80 03 fe 02 ffee 1e00 1100 02 0400 0000 0000"
                + " 10 0700 0500 0000004031");
        expect(SERVING, null, FAILED + "4a00");
        expect(SERVING, State.UNKNOWN, FAILED + "4a00");
        expect(SERVING, new State(null, Attach.ATTACHED, Attach.ATTACHED, Rat.LTE), FAILED + "4a00");
        expect(SERVING, new State(Registration.RADIO_OFF, Attach.ATTACHED, Attach.ATTACHED, Rat.LTE),
                FAILED + "5d00");
        expect(SERVING, new State(Registration.EMERGENCY_ONLY, Attach.ATTACHED, Attach.ATTACHED, Rat.NR5G),
                FAILED + "3500");
        expect(SERVING, new State(Registration.OUT_OF_SERVICE, Attach.ATTACHED, Attach.ATTACHED, Rat.GSM),
                EMPTY + "00 00 00 00 00");
        expect(SERVING, new State(Registration.IN_SERVICE, null, null, null), EMPTY + "01 00 00 00 00");
        expect(SERVING, new State(Registration.IN_SERVICE, Attach.DETACHED, Attach.ATTACHED, Rat.LTE),
                RADIO + "01 02 01 02 01 08");
        expect(SERVING, new State(Registration.IN_SERVICE, Attach.ATTACHED, Attach.DETACHED, Rat.CDMA_1X),
                RADIO + "01 01 02 01 01 01");
        expect(SERVING, new State(Registration.IN_SERVICE, Attach.UNKNOWN, Attach.ATTACHED, Rat.UNKNOWN),
                EMPTY + "01 00 01 00 00");
        Rat[] radios = {Rat.CDMA_1X, Rat.EVDO, Rat.GSM, Rat.UMTS, Rat.LTE, Rat.TD_SCDMA, Rat.NR5G};
        String[] codes = {"010101", "010102", "020104", "020105", "020108", "020109", "02010c"};
        for (int i = 0; i < radios.length; i++)
            expect(SERVING, new State(Registration.IN_SERVICE, Attach.UNKNOWN, Attach.UNKNOWN, radios[i]),
                    RADIO + "01 00 00 " + codes[i]);
    }

    private static void rejects() {
        expect("01 0c00 00 03 08 00 34ab 2200 0000", State.UNKNOWN,
                "01 1300 80 03 08 02 34ab 2200 0700 02 0400 0100 4700");
        expect("01 1000 00 03 08 00 34ab 2400 0400 10 0100 01", null, FAILED + "0100");
        expect("01 0f00 00 03 fe 00 ffee 1e00 0300 00 0000", null,
                "01 1300 80 03 fe 02 ffee 1e00 0700 02 0400 0100 0100");
        check(QmiNas.handle(null, null) == null);
        check(QmiNas.handle(new byte[65537], null) == null);
        byte[] data = hex(SERVING);
        for (int n = 0; n < data.length; ++n)
            check(QmiNas.handle(Arrays.copyOf(data, n), null) == null);
        for (int index : new int[]{0, 1, 2, 3, 4, 5, 6, 11, 12}) {
            byte[] changed = data.clone();
            changed[index] = (byte) 0xff;
            check(QmiNas.handle(changed, null) == null);
        }
        data[5] = 0;
        check(QmiNas.handle(data, null) == null);
        data[5] = 8;
        data[7] = data[8] = 0;
        check(QmiNas.handle(data, null) == null);
    }

    public static void main(String[] args) {
        State simulated = QmiNas.line(State.UNKNOWN);
        check(simulated.registration == Registration.IN_SERVICE);
        check(simulated.voice == Attach.ATTACHED && simulated.packet == Attach.DETACHED);
        check(simulated.rat == Rat.LTE);
        check(QmiNas.line(State.UNKNOWN, true, 4).registration == Registration.RADIO_OFF);
        check(QmiNas.line(State.UNKNOWN, false, 4).rssi == -73);
        State carried = QmiNas.line(new State(Registration.IN_SERVICE, Attach.UNKNOWN,
                Attach.ATTACHED, Rat.NR5G));
        check(carried.voice == Attach.ATTACHED && carried.packet == Attach.ATTACHED && carried.rat == Rat.NR5G);
        check(QmiNas.line(State.UNKNOWN, false, 4, "nr").rat == Rat.NR5G);
        check(QmiNas.line(State.UNKNOWN, false, 3, "lte").rat == Rat.LTE);
        check(QmiNas.line(State.UNKNOWN, false, 2, "umts").rat == Rat.UMTS);
        check(QmiNas.line(State.UNKNOWN, false, 0, "none").registration == Registration.OUT_OF_SERVICE);
        check(QmiNas.line(State.UNKNOWN, true, 4, "nr").registration == Registration.RADIO_OFF);
        expect("01 0c00 00 03 08 00 1100 2000 0000", null,
                "01 1800 80 03 08 02 1100 2000 0c00 02 0400 0000 0000 01 0200 b508");
        expect("01 0c00 00 03 08 00 1200 2500 0000", null,
                "01 1f00 80 03 08 02 1200 2500 1300 02 0400 0000 0000 01 0900 01000100 0441494f53");
        query();
        rejects();
        System.out.println("QmiNasTest passed");
    }
}
