// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One isolated session per case, synthetic frames and fictional numbers only. */
public final class QmiSessionTest {
    private static final byte[] VERSION = hex("01 0b00 00 00 00 00 80 2100 0000");
    private static final byte[] SYNC = hex("01 0b00 00 00 00 00 81 2700 0000");
    private static final byte[] WMS_LIST = hex("01 0c00 00 05 01 00 12ab 1e00 0000");
    private static final byte[] VOICE_LIST = hex("01 0c00 00 09 02 00 34cd 1e00 0000");
    private static final byte[] VOICE = hex("01 0f00 00 00 00 00 01 2200 0400 01 0100 09");
    private static final byte[] WMS = hex("01 0f00 00 00 00 00 02 2200 0400 01 0100 05");
    private static final byte[] DIAL = hex("01 1b00 00 09 01 00 3412 2000 0f00 01 0c00 2b3132303235353530313432");
    private static final byte[] FAILED = hex("01 1300 80 09 01 02 3412 2000 0700 02 0400 0100 0e00");
    private static final byte[] SUBSCRIBE = hex("01 1000 00 05 01 00 0100 0100 0400 10 0100 01");
    private static final byte[] ROUTES = hex("01 1900 00 05 01 00 0200 3200 0d00 01 0a00 0200 0004ff03 0001ff03");
    private static final byte[] ONE = hex("01 1500 00 05 01 00 0300 3200 0900 01 0600 0100 0001ff03");
    private static final byte[] RELEASE = hex("01 1000 00 00 00 00 03 2300 0500 01 0200 05 01");
    private static final String TEXT = "07912120550501f0 04 0b912120550541f2 0000 62215151030022 05c8329bfd06";
    private static final byte[] HELLO = hex(TEXT);
    private static final byte[] CLASS_ONE = hex("00 04 0b912120550541f2 0019 62215151030022 020928");

    private static byte[] hex(String value) {
        String text = value.replace(" ", "");
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < text.length(); i += 2)
            bytes[i / 2] = (byte) Integer.parseInt(text.substring(i, i + 2), 16);
        return bytes;
    }

    private static byte[] with(byte[] frame, int index, int value) {
        byte[] changed = frame.clone();
        changed[index] = (byte) value;
        return changed;
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected QMUX session result");
    }

    private static void status(byte[] response, int error) {
        check(response != null);
        int pos = response[4] == 0 ? 12 : 13;
        check(response[3] == (byte) 0x80 && response[6] == (pos == 12 ? 1 : 2));
        check(response[pos] == 2 && response[pos + 1] == 4 && response[pos + 2] == 0
                && response[pos + 3] == (error == 0 ? 0 : 1) && response[pos + 4] == 0
                && (response[pos + 5] & 255) == error && response[pos + 6] == 0);
    }

    private static void discovery() {
        QmiSession session = new QmiSession(n -> { throw new AssertionError(); });
        byte[] versions = hex("01 3400 80 00 00 01 80 2100 2900 02 0400 0000 0000"
                + " 01 1f00 06 00 0000 0100 02 0000 0100 03 0000 0100"
                + " 05 0000 0100 09 0000 0100 0b 0000 0100");
        byte[] wmsList = hex("01 1f00 80 05 01 02 12ab 1e00 1300 02 0400 0000 0000"
                + " 10 0900 0700 02 00 00 40 00 00 04");
        byte[] voiceList = hex("01 1e00 80 09 02 02 34cd 1e00 1200 02 0400 0000 0000"
                + " 10 0800 0600 08 00 00 40 07 80");
        check(Arrays.equals(versions, session.receive(VERSION)));
        status(session.receive(with(VERSION, 8, 0x1e)), 71); // CTL has no such method
        status(session.receive(WMS_LIST), 7);
        status(session.receive(VOICE_LIST), 7);
        status(session.receive(with(WMS_LIST, 4, 0x7e)), 31);
        check(session.smsClient() == 0 && session.voiceClient() == 0);
        status(session.receive(WMS), 0);
        status(session.receive(VOICE), 0);
        check(session.smsClient() == 1 && session.voiceClient() == 2);
        status(session.receive(with(WMS_LIST, 5, 2)), 7);
        status(session.receive(with(VOICE_LIST, 5, 1)), 7);
        status(session.receive(with(SUBSCRIBE, 9, 0x1e)), 1);
        status(session.receive(with(with(DIAL, 5, 2), 9, 0x1e)), 1);
        check(!session.smsReady());
        status(session.receive(SUBSCRIBE), 0);
        status(session.receive(ROUTES), 0);
        for (int attempt = 0; attempt < 2; attempt++) {
            // A caller must be free to wipe a response after writing it.
            byte[] actual = session.receive(VERSION);
            check(Arrays.equals(versions, actual));
            Arrays.fill(actual, (byte) 0);
            actual = session.receive(WMS_LIST);
            check(Arrays.equals(wmsList, actual));
            Arrays.fill(actual, (byte) 0);
            check(Arrays.equals(voiceList, session.receive(VOICE_LIST)));
            check(session.smsReady() && session.voiceClient() == 2);
        }
        session.close();
    }

    private static void sync() {
        List<String> requests = new ArrayList<>();
        QmiSession session = new QmiSession(requests::add);
        byte[] synced = hex("01 1200 80 00 00 01 81 2700 0700 02 0400 0000 0000");
        byte[] dial = with(DIAL, 5, 2);
        status(session.receive(WMS), 0);
        status(session.receive(VOICE), 0);
        status(session.receive(SUBSCRIBE), 0);
        status(session.receive(ROUTES), 0);
        status(session.receive(dial), 0);
        check(session.takeIndications().length == 3);
        check(session.smsReady() && requests.isEmpty());
        status(session.receive(with(WMS, 8, 0x27)), 1);
        check(session.receive(with(SYNC, 7, 0)) == null);
        check(session.receive(with(SYNC, 6, 2)) == null); // Reject an indication.
        check(session.smsReady() && session.voiceClient() == 2);
        check(Arrays.equals(session.receive(SYNC), synced));
        check(Arrays.equals(session.receive(SYNC), synced));
        check(session.smsClient() == 0 && session.voiceClient() == 0);
        check(!session.smsReady() && session.incoming(HELLO) == null);
        status(session.receive(with(WMS, 7, 4)), 0);
        status(session.receive(with(VOICE, 7, 5)), 0);
        check(session.smsClient() == 3 && session.voiceClient() == 4);
        status(session.receive(RELEASE), 7);
        status(session.receive(SUBSCRIBE), 7);
        status(session.receive(ROUTES), 7);
        status(session.receive(WMS_LIST), 7);
        status(session.receive(VOICE_LIST), 7);
        status(session.receive(dial), 14);
        check(requests.isEmpty() && !session.smsReady());
        status(session.receive(with(ROUTES, 5, 3)), 0);
        check(!session.smsReady());
        status(session.receive(with(SUBSCRIBE, 5, 3)), 0);
        check(session.smsReady() && session.incoming(HELLO)[5] == 3);
        status(session.receive(with(DIAL, 5, 4)), 0);
        check(session.takeIndications().length == 3);
        status(session.receive(with(DIAL, 5, 4)), 0);
        check(session.takeIndications().length == 0 && requests.isEmpty());
        session.close();
        check(session.smsClient() == 0 && session.voiceClient() == 0);
        check(session.receive(SYNC) == null && session.receive(VERSION) == null);
    }

    private static void calls() {
        List<String> requests = new ArrayList<>();
        QmiSession session = new QmiSession(requests::add);
        check(Arrays.equals(FAILED, session.receive(DIAL)));
        check(requests.isEmpty() && session.takeIndications().length == 0);
        check(Arrays.equals(session.receive(VOICE), hex("01 1700 80 00 00 01 01 2200 0c00 02 0400 0000 0000 01 0200 09 01")));
        status(session.receive(WMS), 0);
        status(session.receive(with(DIAL, 5, 2)), 14); // allocated for messaging only
        byte[] started = session.receive(DIAL);
        check(started[23] == 1 && (started[16] & 255) == 0);
        byte[][] states = session.takeIndications();
        check(states.length == 3 && states[0][18] == 1 && states[1][18] == 5 && states[2][18] == 3);
        check(Arrays.equals(session.receive(DIAL), started));
        check(session.takeIndications().length == 0 && requests.isEmpty());
        status(session.receive(with(DIAL, 27, '3')), 14); // same transaction, different recipient
        status(session.receive(with(with(DIAL, 7, 5), 17, '*')), 14);
        status(session.receive(with(DIAL, 7, 5)), 14); // invalid request consumed its transaction
        byte[] waiting = session.receive(with(DIAL, 8, 0x93)); // second call waits
        check(waiting[23] == 2 && requests.isEmpty());
        byte[][] held = session.takeIndications();
        check(held.length == 1 && held[0][18] == 3 && held[0][25] == 7);
        byte[] end = hex("01 1000 00 09 01 00 0100 2100 0400 01 0100 01");
        status(session.receive(end), 0);
        byte[][] ended = session.takeIndications();
        check(ended.length == 2 && ended[0][18] == 9 && ended[1][18] == 3);
        byte[] reused = session.receive(with(DIAL, 8, 0x94)); // active id is 2, so waiting must not be 2
        check(reused[23] == 1);
        check(session.takeIndications().length == 1);
        status(session.receive(hex("01 1000 00 09 01 00 0300 2100 0400 01 0100 01")), 0);
        check(session.takeIndications().length == 1);
        byte[] endWaiting = hex("01 1000 00 09 01 00 0400 2100 0400 01 0100 02");
        status(session.receive(endWaiting), 0);
        byte[][] endedSecond = session.takeIndications();
        check(endedSecond.length == 1 && endedSecond[0][18] == 9);
        byte[] info = hex("01 0c00 00 09 01 00 0200 2f00 0000");
        byte[] empty = session.receive(info);
        check(empty[empty.length - 1] == 0);
        status(session.receive(with(RELEASE, 15, 9)), 0);
        status(session.receive(DIAL), 14);
        check(session.receive(with(VOICE, 7, 4))[23] == 3);
        status(session.receive(DIAL), 14); // released CID stays dead
        byte[] again = session.receive(with(DIAL, 5, 3));
        check(again[23] == 1 && session.takeIndications().length == 3);
        check(requests.isEmpty());
        session.close();
        check(session.receive(with(DIAL, 5, 3)) == null && requests.isEmpty());

        QmiSession failed = new QmiSession(n -> { requests.add(n); throw new IllegalStateException(); });
        failed.receive(VOICE);
        byte[] first = failed.receive(DIAL);
        check(first[23] == 1 && failed.takeIndications().length == 3);
        check(Arrays.equals(first, failed.receive(DIAL)));
        check(failed.takeIndications().length == 0 && requests.isEmpty());
        failed.close();
    }

    private static void incoming() {
        QmiSession session = new QmiSession(null);
        check(!session.smsReady() && session.incoming(HELLO) == null);
        status(session.receive(SUBSCRIBE), 7);
        status(session.receive(ROUTES), 7);
        check(Arrays.equals(session.receive(WMS), hex("01 1700 80 00 00 01 02 2200 0c00 02 0400 0000 0000 01 0200 05 01")));
        check(Arrays.equals(session.receive(SUBSCRIBE), hex("01 1300 80 05 01 02 0100 0100 0700 02 0400 0000 0000")));
        check(!session.smsReady() && session.incoming(HELLO) == null);
        check(Arrays.equals(session.receive(ROUTES), hex("01 1300 80 05 01 02 0200 3200 0700 02 0400 0000 0000")));
        check(session.smsReady());
        check(Arrays.equals(session.incoming(HELLO), hex("01 3b00 80 05 01 04 0000 0100 2f00"
                + " 11 2800 01 00000000 06 2000 " + TEXT + " 12 0100 01")));
        check(session.incoming(CLASS_ONE) != null);
        check(session.incoming(null) == null && session.incoming(with(HELLO, 8, 1)) == null);
        status(session.receive(ONE), 0);
        check(session.incoming(HELLO) == null && session.incoming(CLASS_ONE) != null);
        for (int coding : new int[]{0x11, 0xf1}) check(session.incoming(with(HELLO, 18, coding)) != null);
        status(session.receive(with(with(ONE, 7, 4), 19, 4)), 0);
        check(session.incoming(CLASS_ONE) == null && session.incoming(HELLO) != null);
        check(session.incoming(with(CLASS_ONE, 11, 8)) != null);
        long beforePause = session.smsSubscription();
        check(beforePause != 0);
        status(session.receive(with(with(SUBSCRIBE, 7, 5), 16, 0)), 0);
        check(session.smsSubscription() == 0 && session.incoming(HELLO) == null);
        status(session.receive(SUBSCRIBE), 22);
        check(!session.smsReady());
        status(session.receive(with(SUBSCRIBE, 7, 6)), 0);
        check(session.smsReady() && session.smsSubscription() != beforePause);
        status(session.receive(with(RELEASE, 16, 2)), 7);
        check(session.smsReady());
        check(Arrays.equals(session.receive(RELEASE), hex("01 1700 80 00 00 01 03 2300 0c00 02 0400 0000 0000 01 0200 05 01")));
        check(!session.smsReady() && session.incoming(HELLO) == null);
        status(session.receive(with(WMS, 7, 4)), 0);
        status(session.receive(SUBSCRIBE), 7);
        status(session.receive(with(ROUTES, 5, 2)), 0);
        check(!session.smsReady());
        status(session.receive(with(SUBSCRIBE, 5, 2)), 0);
        check(session.smsReady() && session.incoming(HELLO)[5] == 2);
        session.close();
        session.close();
        check(!session.smsReady() && session.incoming(HELLO) == null && session.receive(VOICE) == null);
    }

    private static void invalidFrames() {
        QmiSession session = new QmiSession(n -> { throw new AssertionError(); });
        check(session.receive(null) == null && session.receive(new byte[65537]) == null);
        for (byte[] data : new byte[][] {VOICE, WMS, SUBSCRIBE, DIAL, ROUTES, RELEASE,
                VERSION, SYNC, WMS_LIST, VOICE_LIST}) {
            for (int i = 0; i < data.length; ++i) check(session.receive(Arrays.copyOf(data, i)) == null);
            check(session.receive(Arrays.copyOf(data, data.length + 1)) == null);
            check(session.receive(with(data, 0, 2)) == null);
            check(session.receive(with(data, 3, 128)) == null);
            check(session.receive(with(data, 6, 2)) == null);
            check(session.receive(with(data, data[4] == 0 ? 11 : 12, 1)) == null);
        }
        check(session.receive(with(VOICE, 5, 1)) == null);
        check(session.receive(with(WMS, 7, 0)) == null);
        check(session.receive(with(SUBSCRIBE, 5, 255)) == null);
        status(session.receive(with(WMS, 12, 3)), 1);
        status(session.receive(with(WMS, 15, 0x7e)), 31);
        status(session.receive(with(SUBSCRIBE, 4, 0x7e)), 31);
        status(session.receive(with(WMS, 8, 0x21)), 1); // Get Version Info takes no TLV
        status(session.receive(WMS), 0);
        status(session.receive(with(WMS, 7, 3)), 5);
        status(session.receive(with(SUBSCRIBE, 9, 0x20)), 71); // no outgoing SMS
        status(session.receive(SUBSCRIBE), 0);
        status(session.receive(ROUTES), 0);
        int transaction = 3;
        for (int[] field : new int[][] {{13, 3}, {14, 6}, {16, 3}, {17, 1}, {18, 1}, {19, 0},
                {19, 1}, {20, 0}, {21, 2}, {23, 3}, {24, 1}, {25, 1}}) {
            status(session.receive(with(with(ROUTES, 7, transaction++), field[0], field[1])), 94);
            check(!session.smsReady() && session.incoming(HELLO) == null);
        }
        status(session.receive(with(ROUTES, 7, transaction++)), 0);
        check(session.smsReady());
        status(session.receive(with(with(SUBSCRIBE, 7, transaction), 16, 2)), 1);
        check(!session.smsReady());
        session.close();
    }

    private static void allocationLimit() {
        QmiSession session = new QmiSession(null);
        for (int id = 1; id <= 254; id++) {
            byte[] allocation = session.receive(with(WMS, 7, id));
            check((allocation[23] & 255) == id);
            status(session.receive(with(with(RELEASE, 7, id + 1), 16, id)), 0);
        }
        status(session.receive(WMS), 5);
        status(session.receive(SYNC), 0);
        status(session.receive(WMS), 5); // Sync cannot revive stale client IDs
        session.close();
    }

    private static void network() {
        byte[] allocate = with(WMS, 15, 3);
        byte[] serving = hex("01 0c00 00 03 01 00 1100 2400 0000");
        int[] probes = {0};
        QmiSession session = new QmiSession(null, () -> {
            if (++probes[0] > 1) throw new SecurityException();
            return new QmiNas.State(QmiNas.Registration.IN_SERVICE, QmiNas.Attach.UNKNOWN,
                    QmiNas.Attach.ATTACHED, QmiNas.Rat.LTE);
        });
        status(session.receive(serving), 7);
        status(session.receive(allocate), 0);
        status(session.receive(with(serving, 9, 0x1e)), 0);
        check(probes[0] == 0);
        status(session.receive(serving), 0);
        status(session.receive(serving), 74);
        status(session.receive(with(RELEASE, 15, 3)), 0);
        status(session.receive(serving), 7);
        status(session.receive(allocate), 0);
        status(session.receive(serving), 7);
        status(session.receive(SYNC), 0);
        status(session.receive(with(serving, 5, 2)), 7);
        check(probes[0] == 2);
        session.close();
        int[] signalProbes = {0};
        QmiSession signals = new QmiSession(null, () -> {
            signalProbes[0]++;
            return new QmiNas.State(QmiNas.Registration.RADIO_OFF, QmiNas.Attach.UNKNOWN,
                    QmiNas.Attach.UNKNOWN, QmiNas.Rat.UNKNOWN);
        });
        status(signals.receive(allocate), 0);
        status(signals.receive(hex("01 0c00 00 03 01 00 2200 2000 0000")), 93);
        status(signals.receive(hex("01 1100 00 03 01 00 2300 2000 0500 10 0200 0000")), 93);
        check(signalProbes[0] == 2);
        signals.close();
    }

    private static void interruptedProbe() {
        byte[] allocate = with(WMS, 15, 3);
        byte[] serving = hex("01 0c00 00 03 01 00 1100 2400 0000");
        QmiSession[] active = new QmiSession[1];
        active[0] = new QmiSession(null, () -> {
            check(!Thread.holdsLock(active[0]));
            status(active[0].receive(SYNC), 0);
            status(active[0].receive(allocate), 0);
            return QmiNas.State.UNKNOWN;
        });
        status(active[0].receive(allocate), 0);
        status(active[0].receive(serving), 7);
        active[0].close();
        active[0] = new QmiSession(null, () -> {
            check(!Thread.holdsLock(active[0]));
            active[0].close();
            return QmiNas.State.UNKNOWN;
        });
        status(active[0].receive(allocate), 0);
        check(active[0].receive(serving) == null);
    }

    public static void main(String[] args) {
        interruptedProbe();
        network();
        discovery();
        sync();
        calls();
        incoming();
        invalidFrames();
        allocationLimit();
        System.out.println("QmiSessionTest passed");
    }
}
