// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Virtual device-management replies so a modem client can leave the offline state.
 * The IMEI is fifteen zeros, the null identity from 3GPP TS 23.003. It is not a
 * handset, not the Android device and not something to send to a carrier.
 *
 * Wire layout from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-dms.json
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-dms.h
 */
final class QmiDms {
    static final int SERVICE = 2;
    static final int GET_SUPPORTED = 0x001e, GET_IDS = 0x0025, GET_OPERATING_MODE = 0x002d;
    static final int UIM_GET_STATE = 0x0044;
    private static final int HEADER = 13, RESULT = 7;
    private static final int MALFORMED = 1, INVALID_COMMAND = 71;
    // Operating mode online, UIM initialization completed. Neither is a provisioned SIM.
    private static final int ONLINE = 0, UIM_READY = 0;
    private static final byte[] NULL_IMEI = "000000000000000".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private QmiDms() {}

    static byte[] handle(byte[] request) {
        if (!framed(request)) return null;
        int command = command(request);
        if (command == GET_SUPPORTED) {
            if (request.length != HEADER) return reply(request, MALFORMED, 0).array();
            int highest = UIM_GET_STATE;
            byte[] mask = new byte[1 + highest / 8];
            for (int bit : new int[] {GET_SUPPORTED, GET_IDS, GET_OPERATING_MODE, UIM_GET_STATE})
                mask[bit / 8] |= 1 << (bit % 8);
            return reply(request, 0, 5 + mask.length).put((byte) 0x10)
                    .putShort((short) (2 + mask.length)).putShort((short) mask.length).put(mask).array();
        }
        if (request.length != HEADER) return reply(request, MALFORMED, 0).array();
        if (command == GET_OPERATING_MODE)
            return reply(request, 0, 4).put((byte) 1).putShort((short) 1).put((byte) ONLINE).array();
        if (command == UIM_GET_STATE)
            return reply(request, 0, 4).put((byte) 1).putShort((short) 1).put((byte) UIM_READY).array();
        if (command == GET_IDS)
            return reply(request, 0, 3 + NULL_IMEI.length).put((byte) 0x11)
                    .putShort((short) NULL_IMEI.length).put(NULL_IMEI).array();
        return reply(request, INVALID_COMMAND, 0).array();
    }

    private static boolean framed(byte[] request) {
        if (request == null || request.length < HEADER || request.length > 65536) return false;
        ByteBuffer in = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN);
        return request[0] == 1 && (in.getShort(1) & 0xffff) == request.length - 1
                && request[3] == 0 && request[4] == SERVICE && request[5] != 0 && request[5] != -1
                && request[6] == 0 && in.getShort(7) != 0
                && (in.getShort(11) & 0xffff) == request.length - HEADER;
    }

    private static int command(byte[] request) {
        return ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN).getShort(9) & 0xffff;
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
