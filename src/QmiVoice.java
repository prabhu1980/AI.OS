// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Voice dial, end and call-status frames for one simulated call.
 * A successful dial is not a carrier call and carries no audio. The number is
 * checked and then discarded. Nothing here stores it or asks Android to dial.
 *
 * Wire references from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-voice.json#L119-L135
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-message.c#L68-L127
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-message.c#L530-L559
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums.h#L107
 */
final class QmiVoice {
    private static final int VOICE = 0x09;
    static final int REGISTER = 0x0003, DIAL = 0x0020, END = 0x0021, ANSWER = 0x0022;
    static final int ALL_STATUS = 0x002e, GET_ALL = 0x002f;
    // libqmi QmiVoiceCallState. Conversation means the simulated state machine
    // advanced. It does not mean a speech path exists.
    static final int ORIGINATING = 1, INCOMING = 2, CONVERSATION = 3, ALERTING = 5, WAITING = 7, FINISHED = 9;
    private static final int HEADER = 13;
    private static final int NUMBER_START = HEADER + 3;
    private static final Pattern NUMBER = Pattern.compile("\\+?[0-9]{10,15}");

    // Exclude common costly prefixes, access codes and ambiguous dial strings.
    // A phone number alone cannot establish worldwide tariffs or emergency status.
    // Android must still check local emergency rules and obtain explicit approval.
    private static final Pattern RISKY = Pattern.compile(
            "^(?:00|011|141|1831|1832|09|087|118|1?900|1?976|1?[2-9][0-9]{2}976"
            + "|\\+1(?:900|976|[2-9][0-9]{2}976)|\\+44(?:9|87|118)|\\+979)"
            + "|^\\+?([0-9])\\1+$");

    private QmiVoice() {}

    private static int le16(byte[] data, int at) {
        return (data[at] & 0xff) | ((data[at + 1] & 0xff) << 8);
    }

    private static boolean dialHeader(byte[] data) {
        return commandHeader(data, DIAL);
    }

    private static boolean commandHeader(byte[] data, int command) {
        return data != null && data.length >= HEADER
                && data[0] == 1 && le16(data, 1) == data.length - 1
                && data[3] == 0 && data[4] == VOICE
                && data[5] != 0 && (data[5] & 0xff) != 0xff
                && data[6] == 0 && le16(data, 7) != 0 && le16(data, 9) == command
                && le16(data, 11) == data.length - HEADER;
    }

    /** Call id from an end or answer request, or -1 when the frame is not that command. */
    static int callId(byte[] qmux, int command) {
        if (!commandHeader(qmux, command) || qmux.length != HEADER + 4
                || qmux[HEADER] != 1 || le16(qmux, HEADER + 1) != 1) return -1;
        int id = qmux[HEADER + 3] & 255;
        return id == 0 || id == 255 ? -1 : id;
    }

    /** Success for one simulated call. The number from the request is not copied. */
    static byte[] started(byte[] qmux, int callId) {
        if (!dialHeader(qmux) || callId <= 0 || callId >= 255) return null;
        return new byte[] {
            1, 23, 0, (byte) 0x80, VOICE, qmux[5],
            2, qmux[7], qmux[8], DIAL, 0, 11, 0,
            2, 4, 0, 0, 0, 0, 0,
            0x10, 1, 0, (byte) callId
        };
    }

    /** All Call Status indication. No remote-party TLV, so the dialed number is not echoed. */
    static byte[] indication(int client, int id, int state) {
        return indication(client, id, state, 0, 0);
    }

    /** One or two calls. The second is call waiting. There is still no audio bearer. */
    static byte[] indication(int client, int id, int state, int other, int otherState) {
        if (client < 1 || client > 254 || id < 1 || id > 254) return null;
        boolean pair = other > 0 && other < 255;
        int body = pair ? 15 : 8;
        byte[] frame = new byte[16 + body];
        frame[0] = 1;
        frame[1] = (byte) (frame.length - 1);
        frame[3] = (byte) 0x80;
        frame[4] = VOICE;
        frame[5] = (byte) client;
        frame[6] = 4;
        frame[9] = (byte) ALL_STATUS;
        frame[11] = (byte) (3 + body);
        frame[13] = 1;
        frame[14] = (byte) body;
        frame[16] = (byte) (pair ? 2 : 1);
        frame[17] = (byte) id;
        frame[18] = (byte) state;
        frame[20] = 1; // mobile originated
        frame[21] = 2; // GSM mode label. There is no radio bearer behind it.
        if (pair) {
            frame[24] = (byte) other;
            frame[25] = (byte) otherState;
            frame[27] = 1;
            frame[28] = 2;
        }
        return frame;
    }

    static byte[] describe(int id, int state) {
        return describe(id, state, 0, 0);
    }

    static byte[] describe(int id, int state, int other, int otherState) {
        if (id == 0) return new byte[] {0};
        if (other == 0) return new byte[] {1, (byte) id, (byte) state, 0, 1, 2, 0, 0};
        return new byte[] {2, (byte) id, (byte) state, 0, 1, 2, 0, 0,
                (byte) other, (byte) otherState, 0, 1, 2, 0, 0};
    }

    static String number(byte[] qmux) {
        // The libqmi input schema defines exactly one raw string TLV. Reject every
        // extension, including alternative call types, CLIR, UUS and supplementary data.
        if (!dialHeader(qmux) || qmux.length < NUMBER_START + 10 || qmux.length > NUMBER_START + 16
                || qmux[HEADER] != 1 || le16(qmux, HEADER + 1) != qmux.length - NUMBER_START) return null;
        String raw = new String(qmux, NUMBER_START, qmux.length - NUMBER_START, StandardCharsets.US_ASCII);
        String normalized = SmartActions.phone(raw);
        if (!raw.equals(normalized) || !NUMBER.matcher(raw).matches() || RISKY.matcher(raw).find()) return null;
        return normalized;
    }

    /** A response may reject unsupported contents only if the request header is intact. */
    static byte[] reject(byte[] qmux, int error) {
        if (!dialHeader(qmux) || error <= 0 || error > 0xffff) return null;
        return new byte[] {
            1, 19, 0, (byte) 0x80, VOICE, qmux[5], // QMUX device to client
            2, qmux[7], qmux[8], DIAL, 0, 7, 0,    // QMI response, same transaction
            2, 4, 0, 1, 0, (byte) error, (byte) (error >>> 8) // result = failure, no call ID
        };
    }
}
