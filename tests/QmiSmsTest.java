// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.Arrays;

/** Synthetic SMS-DELIVER vectors only. No phone permissions, database, account or carrier. */
public final class QmiSmsTest {
    private static final String CENTER = "07 91 21 20 55 05 01 F0"; // fictional +1 202-555-0100
    private static final String FROM = "0B 91 21 20 55 05 41 F2"; // fictional +1 202-555-0142
    private static final String WHEN = "62 21 51 51 03 00 22"; // 2026-12-15 15:30:00 +05:30
    private static final String HELLO = CENTER + " 04 " + FROM + " 00 00 " + WHEN + " 05 C8 32 9B FD 06";
    private static final String PART = "00 44 " + FROM + " 00 08 " + WHEN + " 0B 06 08 04 12 34 02 02 09 28 09 2E";
    private static final String FIRST = "00 44 " + FROM + " 00 00 " + WHEN + " 08 05 00 03 1F 02 01 82";

    private static byte[] hex(String text) {
        String[] fields = text.split(" ");
        byte[] bytes = new byte[fields.length];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(fields[i], 16);
        return bytes;
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("WMS event mismatch");
    }

    private static void accepted(byte[] pdu) {
        byte[] frame = QmiSms.event(1, pdu);
        check(frame != null && frame.length == pdu.length + 28);
        check(Arrays.equals(pdu, Arrays.copyOfRange(frame, 24, frame.length - 4)));
    }

    private static void reject(byte[] pdu) { check(QmiSms.event(1, pdu) == null); }

    private static void reject(String input, int index, int... values) {
        byte[] data = hex(input);
        for (int value : values) {
            data[index] = (byte) value;
            if (QmiSms.event(1, data) != null) throw new AssertionError("Unexpected field at " + index);
        }
    }

    private static void exactFrames() {
        // Independently counted QMUX frame size, TLV aggregate, transfer record and PDU sizes.
        byte[] sms = hex(HELLO);
        byte[] frame = QmiSms.event(7, sms);
        check(Arrays.equals(frame, hex("01 3B 00 80 05 07 04 00 00 01 00 2F 00 "
                + "11 28 00 01 00 00 00 00 06 20 00 " + HELLO + " 12 01 00 01")));
        check(Arrays.equals(sms, hex(HELLO)));
        Arrays.fill(sms, (byte) 0);
        check(Arrays.equals(hex(HELLO), Arrays.copyOfRange(frame, 24, 56)));
        // UCS-2, second segment, 16-bit reference, explicit empty SMSC address.
        check(Arrays.equals(QmiSms.event(254, hex(PART)), hex("01 3A 00 80 05 FE 04 00 00 01 00 2E 00 "
                + "11 27 00 01 00 00 00 00 06 1F 00 " + PART + " 12 01 00 01")));
        for (int client : new int[]{-1, 0, 255, 256, Integer.MAX_VALUE})
            check(QmiSms.event(client, hex(HELLO)) == null);
        reject(null);
        for (String sample : new String[]{HELLO, FIRST, PART}) {
            byte[] pdu = hex(sample);
            for (int i = 0; i < pdu.length; i++) reject(Arrays.copyOf(pdu, i));
            reject(Arrays.copyOf(pdu, pdu.length + 1));
        }
    }

    private static void addressingAndTime() {
        accepted(hex("00 00 06 D0 41 E1 10 00 00 " + WHEN + " 01 41")); // alphanumeric ABC
        accepted(hex("00 00 01 81 F1 00 00 42 20 92 32 95 95 28 01 41")); // leap day, negative zone
        reject(hex("00 00 01 81 F1 00 00 62 20 92 32 95 95 28 01 41"));
        reject(hex("00 00 01 D0 41 00 00 " + WHEN + " 01 41")); // impossible sender length
        reject(hex("00 00 02 D0 0A 00 00 " + WHEN + " 01 41")); // sender newline
        reject(HELLO, 0, 1, 12, 255); // invalid SMSC length
        reject(HELLO, 1, 0, 0x10, 0xd0, 0xff);
        reject(HELLO, 2, 0xf1, 0x1a, 0xfb);
        reject(HELLO, 8, 1, 2, 3, 0x10); // submit, status report, reserved
        reject(HELLO, 9, 0, 21, 255);
        reject(HELLO, 10, 0x01, 0x8f, 0xff);
        reject(HELLO, 16, 0x12, 0xfa); // odd address without filler or nondecimal digit
        reject(HELLO, 17, 0x40, 0x41, 0x7c, 0x7f, 0xff); // silent, replace, download
        reject(HELLO, 19, 0xa1);
        reject(HELLO, 20, 0, 0x31);
        reject(HELLO, 21, 0, 0x23);
        reject(HELLO, 22, 0x42);
        reject(HELLO, 23, 0x06);
        reject(HELLO, 24, 0x06);
        reject(HELLO, 25, 0x75, 0xff);
    }

    private static void codingAndHeaders() {
        accepted(hex(FIRST)); // 8-bit reference and one zero fill bit before A
        accepted(hex("00 04 " + FROM + " 00 11 " + WHEN + " 02 9B 32")); // GSM extension, euro
        accepted(hex("00 04 " + FROM + " 00 F1 " + WHEN + " 01 41"));
        accepted(hex("00 04 " + FROM + " 00 19 " + WHEN + " 02 20 AC"));
        reject(HELLO, 18, 0x04, 0x10, 0x12, 0x13, 0x18, 0x20, 0x40, 0xc0, 0xd0, 0xe0, 0xf0, 0xf5);
        reject(HELLO, 26, 0, 4, 6, 255);
        reject(HELLO, 31, 0x86); // nonzero unused bits
        reject(hex("00 04 " + FROM + " 00 00 " + WHEN + " 01 1B")); // dangling escape
        reject(hex("00 04 " + FROM + " 00 00 " + WHEN + " 02 1B 00")); // reserved extension
        for (String invalid : new String[]{"01 00", "02 00 00", "02 D8 00", "02 DC 00", "02 FF FF"})
            reject(hex("00 04 " + FROM + " 00 08 " + WHEN + " " + invalid));
        reject(FIRST, 20, 0, 4, 6, 255); // bad UDHL
        reject(FIRST, 21, 4, 5, 8, 0x24); // port addressing or unsupported IE
        reject(FIRST, 22, 0, 2, 4);
        reject(FIRST, 24, 0, 1);
        reject(FIRST, 25, 0, 3);
        reject(FIRST, 26, 0x83); // nonzero fill bit
        reject(PART, 21, 0, 5);
        reject(PART, 22, 3, 5);
        reject(PART, 25, 1);
        reject(PART, 26, 0, 3);
        reject(hex("00 44 " + FROM + " 00 00 " + WHEN + " 07 05 00 03 1F 02 01 00")); // header only
    }

    private static void boundaries() {
        // Every legal GSM septet count, including 7 and 8 sharing the same octet count.
        byte[] prefix = hex(CENTER + " 04 " + FROM + " 00 00 " + WHEN + " 00");
        for (int n = 1; n <= 161; n++) {
            byte[] pdu = Arrays.copyOf(prefix, prefix.length + (7 * n + 7) / 8); // GSM @ characters
            pdu[26] = (byte) n;
            if (n <= 160) accepted(pdu);
            else reject(pdu);
            reject(Arrays.copyOf(pdu, pdu.length - 1));
            reject(Arrays.copyOf(pdu, pdu.length + 1));
        }
        // Every possible single-byte corruption of a valid segment must either fail closed
        // or preserve the new PDU exactly. No partial writes, reads past the input, or mutation.
        for (String sample : new String[]{HELLO, FIRST, PART}) {
            byte[] pdu = hex(sample);
            for (int i = 0; i < pdu.length; i++) {
                byte saved = pdu[i];
                for (int value = 0; value <= 255; value++) {
                    pdu[i] = (byte) value;
                    byte[] original = pdu.clone();
                    byte[] result = QmiSms.event(4, pdu);
                    check(Arrays.equals(original, pdu));
                    if (result != null)
                        check(Arrays.equals(original, Arrays.copyOfRange(result, 24, result.length - 4)));
                }
                pdu[i] = saved;
            }
        }
    }

    public static void main(String[] args) {
        exactFrames();
        addressingAndTime();
        codingAndHeaders();
        boundaries();
        System.out.println("QmiSmsTest passed");
    }
}
