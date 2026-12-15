// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.regex.Pattern;

/** Filters all of the input before producing the small live Link packet. */
final class MessagePreviewText {
    static final int MAX_BYTES = 1024;
    private static final Pattern SECRET = Pattern.compile(
            "(?iu)\\b(?:otp|pin|code|pass[ -]?(?:word|code|key)|cvv|totp|token|secret|"
            + "verification|authenticate|authentication|one[ -]?time|2fa|mfa|security key)\\b"
            + "|(?:\\p{Nd}[-.\\s]*){4}|पासवर्ड|ओटीपी|सत्यापन|கடவுச்சொல்");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cf}\\p{Cc}\\p{Zl}\\p{Zp}]");
    private static final Pattern SPACE = Pattern.compile("[\\s\\p{Z}]+");

    private MessagePreviewText() {}

    static boolean fresh(long timestamp, long after, long now) {
        return after > 0 && timestamp > after && timestamp <= now && now - timestamp < 30_000;
    }

    private static String clean(CharSequence value) {
        if (value == null || value.length() == 0 || value.length() > 4096) return "";
        String raw = value.toString();
        if (raw.indexOf('\0') >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(raw)) return "";
        return SPACE.matcher(UNSAFE.matcher(raw).replaceAll(" ")).replaceAll(" ").trim();
    }

    static byte[] packet(CharSequence title, CharSequence message) {
        String from = clean(title);
        String body = clean(message);
        if (from.isEmpty() || from.length() > 160 || body.isEmpty()) return null;
        // Unsaved contacts often have a full phone number as the notification title.
        // Keep the number private without dropping an otherwise ordinary message.
        String number = SmartActions.phone(from);
        if (number.matches("\\+?[0-9]{10,15}")) {
            from = "Number ending in " + number.substring(number.length() - 2);
        }
        String check = Normalizer.normalize(from + " " + body, Normalizer.Form.NFKC);
        if (SECRET.matcher(check).find()) return null;
        for (String word : SPACE.split(check)) {
            if (word.length() >= 8 && !GuestMailbox.liveText(word)) return null;
        }
        // Encoder overflow stops before an incomplete multi-byte character.
        ByteBuffer encoded = ByteBuffer.allocate(MAX_BYTES);
        try {
            encoded.limit(MAX_BYTES - 1);
            if (StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(from + "\n" + body),
                    encoded, true).isError()) return null;
            return Arrays.copyOf(encoded.array(), encoded.position() + 1); // NUL terminator
        } finally {
            Arrays.fill(encoded.array(), (byte) 0);
        }
    }
}
