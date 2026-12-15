// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Encodes a complete SMS-DELIVER segment as a modem-to-client QMUX frame.
 * No storage, delivery queue, text synthesis or acknowledgement to a carrier.
 *
 * Wire references (independent implementation):
 * libqmi contributors, WMS Event Report, Transfer Route MT Message and Message Mode
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L44-L84
 * https://www.freedesktop.org/software/libqmi/libqmi-glib/latest/enum.WmsAckIndicator.html
 * OneiOS and its ASoftware contributors, QMUX direction, WMS service and SMSC prefix
 * https://github.com/akshaynexus/OneiOS/tree/5af86cb168bba558d92092a32f4f5e7e459336e1/runtime/bridges/baseband/vendor/qmi
 * 3GPP TS 23.040 sections 9.1.2, 9.2.2.1 and 9.2.3.24, TS 23.038 sections 4 and 6.
 */
final class QmiSms {
    private static final int MAX_ADDRESS_BYTES = 10;
    private static final int MAX_USER_BYTES = 140;
    // Two addresses with length and type, first octet, PID, DCS, seven timestamp octets, UDL.
    private static final int MAX_PDU = 2 * (2 + MAX_ADDRESS_BYTES) + 11 + MAX_USER_BYTES;

    private QmiSms() {}

    /** A unicast WMS indication or null. The caller owns and should clear the input and result. */
    static byte[] event(int client, byte[] pdu) {
        if (client < 1 || client >= 255 || pdu == null || pdu.length < 16 || pdu.length > MAX_PDU)
            return null;
        // Validate the same bytes that will be emitted, even if the caller reuses its buffer.
        byte[] segment = pdu.clone();
        try {
            if (!deliver(segment)) return null;
            int transfer = 8 + segment.length;
            int tlvs = 3 + transfer + 4;
            ByteBuffer frame = ByteBuffer.allocate(13 + tlvs).order(ByteOrder.LITTLE_ENDIAN);
            frame.put((byte) 1).putShort((short) (frame.capacity() - 1));
            frame.put((byte) 0x80).put((byte) 5).put((byte) client); // modem, WMS, CID
            frame.put((byte) 4).putShort((short) 0).putShort((short) 1).putShort((short) tlvs);
            frame.put((byte) 0x11).putShort((short) transfer);
            // Android owns delivery acknowledgements. No outstanding WMS transaction.
            frame.put((byte) 1).putInt(0).put((byte) 6).putShort((short) segment.length).put(segment);
            frame.put((byte) 0x12).putShort((short) 1).put((byte) 1); // GSM/WCDMA
            return frame.array();
        } finally {
            Arrays.fill(segment, (byte) 0);
        }
    }

    /** Validate independently so the receiver can reject an entire malformed multipart batch. */
    static boolean deliver(byte[] p) {
        if (p == null || p.length < 16 || p.length > MAX_PDU) return false;
        // An SMSC prefix is mandatory. Length zero explicitly indicates an absent address.
        int sca = p[0] & 255;
        if (sca > MAX_ADDRESS_BYTES + 1 || sca == 1 || sca + 16 > p.length) return false;
        if (sca != 0) {
            int digits = 2 * (sca - 1) - ((p[sca] & 0xf0) == 0xf0 ? 1 : 0);
            if (!numeric(p, 1, digits)) return false;
        }
        int pos = 1 + sca;
        int first = p[pos++] & 255;
        if ((first & 0x13) != 0) return false; // SMS-DELIVER and reserved bit 4 clear
        int semiOctets = p[pos++] & 255;
        int addressBytes = (semiOctets + 1) / 2;
        if (semiOctets == 0 || addressBytes > MAX_ADDRESS_BYTES ||
                pos + 1 + addressBytes + 11 > p.length) return false;
        if ((p[pos] & 255) == 0xd0) {
            int letters = semiOctets * 4 / 7;
            if (letters == 0 || (letters * 7 + 3) / 4 != semiOctets ||
                    !gsm(p, pos + 1, 0, letters, true)) return false;
        } else if (!numeric(p, pos, semiOctets)) return false;
        pos += 1 + addressBytes;
        if (p[pos++] != 0) return false; // ordinary SMS only, no silent, replacement or SIM commands
        int coding = p[pos++] & 255;
        boolean ucs2 = coding == 0x08 || coding == 0x19;
        // Uncompressed plain text, unclassified or class 1. Excludes flash, MWI and binary.
        if (!ucs2 && coding != 0 && coding != 0x11 && coding != 0xf1) return false;
        if (!timestamp(p, pos)) return false;
        pos += 7;
        int units = p[pos++] & 255;
        int bytes = ucs2 ? units : (units * 7 + 7) / 8;
        if (bytes == 0 || bytes > MAX_USER_BYTES || bytes != p.length - pos) return false;
        int header = 0;
        if ((first & 0x40) != 0) {
            // Accept one concatenation IE only. Port addressing and control IEs are out of scope.
            header = (p[pos] & 255) + 1;
            if (header >= bytes || (header != 6 && header != 7)) return false;
            if (p[pos + 1] != (header == 6 ? 0 : 8) || p[pos + 2] != header - 3) return false;
            int total = p[pos + header - 2] & 255;
            int sequence = p[pos + header - 1] & 255;
            if (total < 2 || sequence < 1 || sequence > total) return false;
        }
        if (!ucs2) return gsm(p, pos, header, units, false);
        if (((bytes - header) & 1) != 0) return false;
        for (int i = pos + header; i < p.length; i += 2) {
            int c = ((p[i] & 255) << 8) | (p[i + 1] & 255);
            if (c == 9 || c == 10 || c == 13) continue;
            if (c < 32 || (c >= 0x7f && c <= 0x9f) || (c >= 0xd800 && c <= 0xdfff)
                    || c >= 0xfffe) return false;
        }
        return true;
    }

    /** The caller bounds the exact address or user data field before decoding. */
    private static boolean gsm(byte[] p, int pos, int header, int septets, boolean sender) {
        int start = (8 * header + 6) / 7;
        if (start >= septets) return false;
        int fill = start * 7 - header * 8;
        if ((p[pos + header] & ((1 << fill) - 1)) != 0) return false;
        int last = (septets * 7 - 1) / 8;
        int spare = (last + 1) * 8 - septets * 7;
        if (((p[pos + last] & 255) >>> (8 - spare)) != 0) return false;
        boolean escape = false;
        for (int i = start; i < septets; i++) {
            int offset = pos + i * 7 / 8;
            int shift = i * 7 % 8;
            int code = (p[offset] & 255) >>> shift;
            if (shift > 1) code |= (p[offset + 1] & 255) << (8 - shift);
            code &= 127;
            if (escape) {
                switch (code) {
                    case 0x14: case 0x28: case 0x29: case 0x2f: case 0x3c:
                    case 0x3d: case 0x3e: case 0x40: case 0x65: break;
                    default: return false;
                }
                escape = false;
            } else {
                if (sender && (code == 10 || code == 13)) return false;
                escape = code == 0x1b;
            }
        }
        return !escape;
    }

    private static boolean numeric(byte[] p, int type, int digits) {
        int toa = p[type] & 255;
        if ((toa & 0x80) == 0 || (toa & 0x70) > 0x20 || (toa & 15) > 1) return false;
        for (int i = 0; i < digits; i++) {
            int octet = p[type + 1 + i / 2] & 255;
            if (((i % 2 == 0 ? octet : octet >>> 4) & 15) > 9) return false;
        }
        return digits % 2 == 0 || (p[type + 1 + digits / 2] & 0xf0) == 0xf0;
    }

    private static int decimal(int b) {
        int tens = b & 15, ones = (b >>> 4) & 15;
        return tens > 9 || ones > 9 ? -1 : 10 * tens + ones;
    }

    private static boolean timestamp(byte[] p, int i) {
        int year = decimal(p[i]), month = decimal(p[i + 1]), day = decimal(p[i + 2]);
        int hour = decimal(p[i + 3]), minute = decimal(p[i + 4]), second = decimal(p[i + 5]);
        int quarters = decimal(p[i + 6] & 0xf7); // low nibble's high bit is the sign
        if (year < 0 || month < 1 || month > 12 || day < 1 || hour < 0 || hour > 23 ||
                minute < 0 || minute > 59 || second < 0 || second > 59 || quarters < 0 || quarters > 56)
            return false;
        int days = month == 2 ? (year % 4 == 0 ? 29 : 28)
                : month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31;
        return day <= days;
    }
}
