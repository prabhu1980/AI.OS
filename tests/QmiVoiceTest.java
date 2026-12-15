// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Pure wire tests. No Android permissions, network connection or dialer. */
public final class QmiVoiceTest {
    // Independent reference vectors. Service 0x09, client 7, transaction 0x1234.
    private static final String EXAMPLE = "+12025550142";
    private static final byte[] DIAL = hex("01 1b00 00 09 07 00 3412 2000 0f00 01 0c00"
            + " 2b 31 32 30 32 35 35 35 30 31 34 32");
    private static final byte[] FAILURE = hex("01 1300 80 09 07 02 3412 2000 0700 02 0400 0100 0e00");

    private static byte[] hex(String encoded) {
        String digits = encoded.replace(" ", "");
        byte[] out = new byte[digits.length() / 2];
        for (int i = 0; i < digits.length(); i += 2)
            out[i / 2] = (byte) Integer.parseInt(digits.substring(i, i + 2), 16);
        return out;
    }

    private static void check(boolean pass) {
        if (!pass) throw new AssertionError("QMI Voice wire check failed");
    }

    private static byte[] frame(String number, String extra) {
        byte[] value = number.getBytes(StandardCharsets.UTF_8);
        byte[] tail = hex(extra);
        byte[] data = Arrays.copyOf(DIAL, 16 + value.length + tail.length);
        data[1] = (byte) (data.length - 1);
        data[11] = (byte) (data.length - 13);
        data[14] = (byte) value.length;
        System.arraycopy(value, 0, data, 16, value.length);
        System.arraycopy(tail, 0, data, 16 + value.length, tail.length);
        return data;
    }

    private static void invalidHeader(byte[] data) {
        check(QmiVoice.number(data) == null && QmiVoice.reject(data, 14) == null);
    }

    private static void invalidPayload(byte[] data) {
        check(QmiVoice.number(data) == null);
        check(Arrays.equals(FAILURE, QmiVoice.reject(data, 14)));
    }

    public static void main(String[] args) {
        byte[] request = DIAL.clone();
        check(EXAMPLE.equals(QmiVoice.number(request)));
        check(Arrays.equals(QmiVoice.reject(request, 14), FAILURE));
        check(Arrays.equals(request, DIAL));
        // Also check high client IDs, little-endian transactions and a two-byte error.
        byte[] high = hex("01 1900 00 09 fe 00 fe80 2000 0d00 01 0a00 32303235353530313432");
        check("2025550142".equals(QmiVoice.number(high)));
        check(Arrays.equals(QmiVoice.reject(high, 0x123), hex("01 1300 80 09 fe 02 fe80 2000 0700 02 0400 0100 2301")));
        check("+442079460123".equals(QmiVoice.number(frame("+442079460123", ""))));
        for (int code : new int[] {-1, 0, 65536, Integer.MAX_VALUE})
            check(QmiVoice.reject(request, code) == null);
        invalidHeader(null);
        invalidHeader(FAILURE);
        for (int length = 0; length < DIAL.length; ++length) invalidHeader(Arrays.copyOf(DIAL, length));
        invalidHeader(Arrays.copyOf(DIAL, DIAL.length + 1));
        for (int[] edit : new int[][] {{0,0}, {1,26}, {2,1}, {3,128}, {4,5}, {5,0}, {5,255},
                {6,1}, {6,2}, {6,4}, {9,33}, {10,1}, {11,14}, {12,1}}) {
            byte[] changed = DIAL.clone();
            changed[edit[0]] = (byte) edit[1];
            invalidHeader(changed);
        }
        byte[] zeroTransaction = DIAL.clone();
        zeroTransaction[7] = zeroTransaction[8] = 0;
        invalidHeader(zeroTransaction);
        for (int[] edit : new int[][] {{13,2}, {14,11}, {14,13}, {15,1}, {16,255}, {18,0}, {19,43}}) {
            byte[] changed = DIAL.clone();
            changed[edit[0]] = (byte) edit[1];
            invalidPayload(changed);
        }
        for (String extra : new String[] {"01 0c00 2b3132303235353530313432", "10 0100 09", "10 0100 0a",
                "11 0100 01", "ff 0000", "10 0100 02", "00", "01 ffff"}) {
            invalidPayload(frame(EXAMPLE, extra));
        }
        for (String bad : new String[] {"", "911", "112", "999", "0000000000", "+02025550142",
                "202555014", "2025550142000000", "+12025550142\0", "202 5550142", "(202)5550142",
                "202-555-0142", "2025550142,", "*672025550142", "#31#2025550142", "*123#", "２０２５５５０１４２",
                "+19005550142", "9005550142", "19005550142", "009005550142", "01119005550142",
                "09095550142", "+9795550142", "14102079460123"}) {
            invalidPayload(frame(bad, ""));
        }
        System.out.println("QmiVoiceTest passed");
    }
}
