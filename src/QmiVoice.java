// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Decodes a single QMUX Voice Dial Call request. A number is only a candidate for
 * user review. This class cannot authorize a call, report success or store the number.
 *
 * Wire references from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-voice.json#L119-L135
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-message.c#L68-L127
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-message.c#L530-L559
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums.h#L107
 */
final class QmiVoice {
    private static final int VOICE = 0x09;
    private static final int DIAL = 0x0020;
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
        return data != null && data.length >= HEADER
                && data[0] == 1 && le16(data, 1) == data.length - 1
                && data[3] == 0 && data[4] == VOICE
                && data[5] != 0 && (data[5] & 0xff) != 0xff
                && data[6] == 0 && le16(data, 7) != 0 && le16(data, 9) == DIAL
                && le16(data, 11) == data.length - HEADER;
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
