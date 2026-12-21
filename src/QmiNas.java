// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Read-only NAS queries. Voice registration on {@link #line} is a simulated
 * test network (MCC 001). It is not the Android carrier, not VoLTE and not a
 * measurement of signal. Packet attachment still follows the host snapshot.
 *
 * Wire definitions and bit numbering from the libqmi contributors, 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-nas.json#L488-L501
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-nas.json#L729-L757
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-nas.h#L58-L67
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-nas.h#L540-L586
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-errors.h#L225-L310
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/qmicli/qmicli-helpers.c#L697-L717
 */
final class QmiNas {
    static final int SERVICE = 3, GET_SUPPORTED = 0x001e, GET_SIGNAL = 0x0020;
    static final int GET_SERVING_SYSTEM = 0x0024, GET_HOME = 0x0025;
    private static final int HEADER = 13, RESULT = 7;
    private static final int MALFORMED = 1, NETWORK_NOT_READY = 53, INVALID_COMMAND = 71;
    private static final int INFORMATION_UNAVAILABLE = 74, NO_RADIO = 93;

    private QmiNas() {}

    enum Registration { UNKNOWN, RADIO_OFF, OUT_OF_SERVICE, EMERGENCY_ONLY, IN_SERVICE }

    enum Attach {
        UNKNOWN(0), ATTACHED(1), DETACHED(2);
        final byte code;
        Attach(int code) { this.code = (byte) code; }
    }

    enum Rat {
        // NAS network family 0 unknown, 1 3GPP2, 2 3GPP.
        UNKNOWN(-1, 0), CDMA_1X(1, 1), EVDO(2, 1), GSM(4, 2), UMTS(5, 2),
        LTE(8, 2), TD_SCDMA(9, 2), NR5G(12, 2);
        final byte code, family;
        Rat(int code, int family) { this.code = (byte) code; this.family = (byte) family; }
    }

    static final class State {
        static final State UNKNOWN = new State(Registration.UNKNOWN, Attach.UNKNOWN, Attach.UNKNOWN, Rat.UNKNOWN);
        final Registration registration;
        final Attach voice, packet;
        final Rat rat;
        final int rssi;

        // Voice is CS attach only. VoLTE/IMS and an active call do not establish CS attach.
        // A simulated voice attach does not mean a carrier circuit exists.
        State(Registration registration, Attach voice, Attach packet, Rat rat) {
            this(registration, voice, packet, rat, -75);
        }

        State(Registration registration, Attach voice, Attach packet, Rat rat, int rssi) {
            this.registration = registration == null ? Registration.UNKNOWN : registration;
            boolean serving = this.registration == Registration.IN_SERVICE;
            this.voice = serving && voice != null ? voice : Attach.UNKNOWN;
            this.packet = serving && packet != null ? packet : Attach.UNKNOWN;
            this.rat = serving && rat != null ? rat : Rat.UNKNOWN;
            this.rssi = rssi < -120 || rssi > -40 ? -75 : rssi;
        }
    }

    /** QmiSession checks CID ownership. Drop invalid frames before echoing routing data. */
    static byte[] handle(byte[] request, State state) {
        if (request == null || request.length < HEADER || request.length > 65536) return null;
        ByteBuffer in = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN);
        if (request[0] != 1 || (in.getShort(1) & 0xffff) != request.length - 1
                || request[3] != 0 || request[4] != SERVICE || request[5] == 0 || request[5] == -1
                || request[6] != 0 || in.getShort(7) == 0
                || (in.getShort(11) & 0xffff) != request.length - HEADER) return null;
        int command = in.getShort(9) & 0xffff;
        if (command == GET_SIGNAL) {
            if (state != null && state.registration == Registration.RADIO_OFF)
                return reply(request, NO_RADIO, 0).array();
            return signal(request, state == null ? -75 : state.rssi);
        }
        if (command == GET_HOME) {
            if (request.length != HEADER) return reply(request, MALFORMED, 0).array();
            // ITU MCC 001 is a test network. The name is ours, not a carrier.
            byte[] home = new byte[] {1, 0, 1, 0, 4, 'A', 'I', 'O', 'S'};
            return reply(request, 0, 3 + home.length).put((byte) 1)
                    .putShort((short) home.length).put(home).array();
        }
        if (command != GET_SUPPORTED && command != GET_SERVING_SYSTEM)
            return reply(request, INVALID_COMMAND, 0).array();
        if (request.length != HEADER) return reply(request, MALFORMED, 0).array();
        if (command == GET_SUPPORTED) {
            int highest = Math.max(GET_HOME, Math.max(GET_SIGNAL, GET_SERVING_SYSTEM));
            byte[] mask = new byte[1 + highest / 8];
            for (int bit : new int[] {GET_SUPPORTED, GET_SIGNAL, GET_SERVING_SYSTEM, GET_HOME})
                mask[bit / 8] |= 1 << (bit % 8);
            return reply(request, 0, 5 + mask.length).put((byte) 0x10)
                    .putShort((short) (2 + mask.length)).putShort((short) mask.length).put(mask).array();
        }
        if (state == null || state.registration == Registration.UNKNOWN)
            return reply(request, INFORMATION_UNAVAILABLE, 0).array();
        if (state.registration == Registration.RADIO_OFF) return reply(request, NO_RADIO, 0).array();
        // The mandatory registration field cannot express emergency-only service.
        // Detailed Service Status would also require network capabilities we don't know.
        if (state.registration == Registration.EMERGENCY_ONLY)
            return reply(request, NETWORK_NOT_READY, 0).array();
        int radios = state.rat == Rat.UNKNOWN ? 0 : 1;
        ByteBuffer out = reply(request, 0, 8 + radios);
        out.put((byte) 1).putShort((short) (5 + radios))
                .put((byte) (state.registration == Registration.IN_SERVICE ? 1 : 0))
                .put(state.voice.code).put(state.packet.code).put(state.rat.family).put((byte) radios);
        if (radios == 1) out.put(state.rat.code);
        return out.array();
    }

    /**
     * Simulated voice service for clients that will not finish modem bring-up
     * while CS registration stays unknown. Packet attachment is copied from the
     * host only when that snapshot is actually in service. The fixed LTE fallback
     * is not a reading from the Android radio.
     */
    static State line(State host) {
        return line(host, false, -1);
    }

    /** Airplane mode drops the virtual line. Signal bars, when known, replace the fixed fallback. */
    static State line(State host, boolean airplane, int bars) {
        return line(host, airplane, bars, null);
    }

    /**
     * A lab radio technology replaces the host snapshot. Airplane mode still wins.
     * {@code none} is out of service. This is not a carrier reading.
     */
    static State line(State host, boolean airplane, int bars, String labRat) {
        int rssi = dev.aios.mobile.hal.HalRegistry.rssiDbm(bars);
        if (airplane) return new State(Registration.RADIO_OFF, Attach.UNKNOWN, Attach.UNKNOWN, Rat.UNKNOWN, rssi);
        if ("none".equals(labRat))
            return new State(Registration.OUT_OF_SERVICE, Attach.UNKNOWN, Attach.UNKNOWN, Rat.UNKNOWN, rssi);
        Rat forced = labTechnology(labRat);
        if (forced != Rat.UNKNOWN)
            return new State(Registration.IN_SERVICE, Attach.ATTACHED, Attach.ATTACHED, forced, rssi);
        if (host != null && host.registration == Registration.IN_SERVICE
                && host.packet == Attach.ATTACHED && host.rat != Rat.UNKNOWN)
            return new State(Registration.IN_SERVICE, Attach.ATTACHED, Attach.ATTACHED, host.rat, rssi);
        return new State(Registration.IN_SERVICE, Attach.ATTACHED, Attach.DETACHED, Rat.LTE, rssi);
    }

    private static Rat labTechnology(String labRat) {
        if ("nr".equals(labRat)) return Rat.NR5G;
        if ("lte".equals(labRat)) return Rat.LTE;
        if ("umts".equals(labRat)) return Rat.UMTS;
        return Rat.UNKNOWN;
    }

    private static byte[] signal(byte[] request) {
        return signal(request, -75);
    }

    private static byte[] signal(byte[] request, int rssi) {
        boolean bare = request.length == HEADER;
        boolean masked = request.length == HEADER + 5 && request[HEADER] == 0x10
                && (request[HEADER + 1] & 0xff) == 2 && request[HEADER + 2] == 0;
        if (!bare && !masked) return reply(request, MALFORMED, 0).array();
        // Fixed simulated RSSI. Not a survey, not the Android signal bar.
        return reply(request, 0, 5).put((byte) 1).putShort((short) 2).put((byte) rssi).put((byte) 8).array();
    }

    private static ByteBuffer reply(byte[] request, int error, int extra) {
        int size = HEADER + RESULT + extra;
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 1).putShort((short) (size - 1)).put((byte) 0x80)
                .put((byte) SERVICE).put(request[5]).put((byte) 2)
                .put(request, 7, 4).putShort((short) (RESULT + extra))
                .put((byte) 2).putShort((short) 4).putShort((short) (error == 0 ? 0 : 1))
                .putShort((short) error);
    }
}
