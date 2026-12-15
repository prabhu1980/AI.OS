// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.Arrays;

/** Synthetic fragments only. Never contact a browser or a real call. */
public final class FaceTimeInviteTest {
    private static final String P = "0123456789+Abcdefgh/AQ";
    private static final String K = "0123456789_ABCDEFGHIJ-abcdefghijklmnopqrstu";
    private static final String HOST = "https://facetime.apple.com";
    private static final String FRAGMENT = "#v=1&p=" + P + "&k=" + K;
    private static final String LINK = HOST + "/join" + FRAGMENT;

    public static void main(String[] args) {
        String[] valid = {LINK, "Join me: " + LINK + ".", "\r\n<" + LINK + ">\t",
                "Join FaceTime (“" + LINK + "”). Thank you", "नमस्ते\u00a0" + LINK,
                "HTTPS://FACETIME.APPLE.COM/join/" + FRAGMENT, "FaceTime\n" + LINK + "\nToday"};
        for (String text : valid)
            if (!LINK.equals(FaceTimeInvite.find(text))) throw new AssertionError("Rejected valid invite");

        char[] padding = new char[FaceTimeInvite.MAX_TEXT - LINK.length()];
        Arrays.fill(padding, ' ');
        String limit = new String(padding) + LINK;
        if (!LINK.equals(FaceTimeInvite.find(limit))) throw new AssertionError("Rejected boundary");
        String[] invalid = {null, "", limit + " ", HOST, HOST + "/join#v=1", LINK + "&k=" + K,
                LINK.replace("https:", "http:"), LINK.replace("https:", "facetime:"),
                LINK.replace("apple.com", "apple.com.evil.org"), LINK.replace("apple.com", "аpple.com"),
                LINK.replace("apple.com", "apple.com@evil.org"), LINK.replace("apple.com", "apple.com:443"),
                LINK.replace("/join", "/other"), LINK.replace("/join", "/join?redirect=x"),
                LINK.replace("#v=1", "#v=2"), LINK.replace("&k=", "&amp;k="),
                LINK.replace(P, P.substring(1)), LINK.replace(P, P + "a"), LINK.replace("+", "%2B"),
                LINK.replace(K, K.substring(1)), LINK + "x", LINK + "?", LINK + "#", LINK + "\\",
                LINK + ".attacker", LINK + ",foo", LINK + "\u0000", LINK + "\u200b",
                "\u202e " + LINK, "x" + LINK, "https://evil.org/?next=" + LINK,
                LINK + " " + LINK, "https://example.org/ " + LINK, LINK + " https://example.org/"};
        for (int i = 0; i < invalid.length; i++)
            if (FaceTimeInvite.find(invalid[i]) != null) throw new AssertionError("Unsafe case " + i);
        System.out.println("FaceTime invitation tests passed (" + (valid.length + 1 + invalid.length) + ")");
    }
}
