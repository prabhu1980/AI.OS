// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public final class MessagePreviewTextTest {
    private static void check(boolean valid) {
        if (!valid) throw new AssertionError("Preview check failed");
    }

    public static void main(String[] args) throws Exception {
        byte[] normal = MessagePreviewText.packet("Ravi\nK", "Meet at 5?\nCoffee ☕");
        check(new String(normal, StandardCharsets.UTF_8).equals("Ravi K\nMeet at 5? Coffee ☕\0"));
        check(MessagePreviewText.packet("", "Hello") == null);
        byte[] unsaved = MessagePreviewText.packet("+1 (202) 555-0142", "Found your keys");
        check(new String(unsaved, StandardCharsets.UTF_8).equals("Number ending in 42\nFound your keys\0"));
        check(MessagePreviewText.packet("+12025550142", "Your code is 123456") == null);
        check(MessagePreviewText.packet("123456", "Hello") == null);
        check(MessagePreviewText.packet("title", " \n ") == null);
        for (String sample : new String[]{"OTP 12", "verification needed", "PIN is ready",
                "PaSsWoRd", "124 369", "1-2-3-4", "१ २ ३ ४", "６５４３", "P@ssword817",
                "An embedded\0record", "\ud800", "token", "auth code", "one-time pass", "456\u200b7"}) {
            check(MessagePreviewText.packet("Team", sample) == null);
            check(MessagePreviewText.packet(sample, "Hello") == null);
        }
        String longBody = String.join("", Collections.nCopies(600, "📷 "));
        byte[] bounded = MessagePreviewText.packet("Hi", longBody);
        check(bounded.length <= 1024 && bounded.length > 1018 && bounded[bounded.length-1] == 0);
        String text = StandardCharsets.UTF_8.newDecoder().decode(
                ByteBuffer.wrap(bounded, 0, bounded.length - 1)).toString();
        check(("Hi\n" + longBody).startsWith(text));
        check(MessagePreviewText.packet("Hi", longBody + " OTP") == null);
        check(MessagePreviewText.fresh(50_000, 49_000, 50_001));
        check(!MessagePreviewText.fresh(50_000, 50_000, 50_001));
        check(!MessagePreviewText.fresh(50_000, 50_001, 50_002));
        check(!MessagePreviewText.fresh(50_000, 0, 50_002));
        check(!MessagePreviewText.fresh(50_000, 49_000, 49_999));
        check(!MessagePreviewText.fresh(50_000, 49_000, 80_000));
        System.out.println("MessagePreviewTextTest passed");
    }
}
