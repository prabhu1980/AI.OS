// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * One simulated UICC so card-status queries have a card to report.
 * There is no eUICC, no profile download and no credentials on the card.
 * The USIM AID is the published 3GPP application identifier, not a subscriber.
 *
 * Wire layout from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-uim.json
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-uim.h
 */
final class QmiUim {
    static final int SERVICE = 0x0b;
    static final int GET_SUPPORTED = 0x001e, GET_CARD_STATUS = 0x002f;
    private static final int HEADER = 13, RESULT = 7;
    private static final int MALFORMED = 1, INVALID_COMMAND = 71;
    // Indexes: GW primary is application 0. 1x and both secondary lines are absent (0xFFFF).
    // Card present, PIN disabled, one USIM application in the ready state, empty of keys.
    private static final byte[] CARD = new byte[] {
            0, 0, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
            1, 1, 3, 3, 10, 0, 1,
            2, 7, 0, 0, 0, 0,
            7, (byte) 0xa0, 0, 0, 0, (byte) 0x87, 0x10, 0x02,
            0, 3, 3, 10, 3, 3, 10
    };

    private QmiUim() {}

    static byte[] handle(byte[] request) {
        if (request == null || request.length < HEADER || request.length > 65536) return null;
        ByteBuffer in = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN);
        if (request[0] != 1 || (in.getShort(1) & 0xffff) != request.length - 1
                || request[3] != 0 || request[4] != SERVICE || request[5] == 0 || request[5] == -1
                || request[6] != 0 || in.getShort(7) == 0
                || (in.getShort(11) & 0xffff) != request.length - HEADER) return null;
        int command = in.getShort(9) & 0xffff;
        if (request.length != HEADER) return reply(request, MALFORMED, 0).array();
        if (command == GET_SUPPORTED) {
            byte[] mask = new byte[1 + GET_CARD_STATUS / 8];
            mask[GET_SUPPORTED / 8] |= 1 << (GET_SUPPORTED % 8);
            mask[GET_CARD_STATUS / 8] |= 1 << (GET_CARD_STATUS % 8);
            return reply(request, 0, 5 + mask.length).put((byte) 0x10)
                    .putShort((short) (2 + mask.length)).putShort((short) mask.length).put(mask).array();
        }
        if (command == GET_CARD_STATUS)
            return reply(request, 0, 3 + CARD.length).put((byte) 0x10)
                    .putShort((short) CARD.length).put(CARD).array();
        return reply(request, INVALID_COMMAND, 0).array();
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
