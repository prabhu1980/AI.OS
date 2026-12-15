// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognize exactly one standard v1 invitation in a bounded plain-text share. */
final class FaceTimeInvite {
    static final int MAX_TEXT = 16 * 1024;
    private static final String BASE = "https://facetime.apple.com/join";
    // Apple uses unpadded Base64 for the 16-byte call ID and 32-byte key. In
    // particular, '+' in a fragment is literal and must never become a space.
    private static final Pattern LINK = Pattern.compile("(?i:https://facetime\\.apple\\.com)/join/?"
            + "(#v=1&p=[A-Za-z0-9+/_-]{22}&k=[A-Za-z0-9+/_-]{43})");

    private FaceTimeInvite() {}

    static String find(String text) {
        if (text == null || text.length() > MAX_TEXT) return null;
        Matcher link = LINK.matcher(text);
        if (!link.find()) return null;
        int start = link.start(), end = link.end();
        // Avoid a nested redirect, an ambiguous share or a partial URL match.
        if (text.indexOf("://") != start + 5 || text.indexOf("://", end) >= 0) return null;
        if (start > 0 && !space(text.charAt(start - 1))
                && "(<[{\"'“‘".indexOf(text.charAt(start - 1)) < 0) return null;
        while (end < text.length() && ")>]}\",.!'”’。".indexOf(text.charAt(end)) >= 0) end++;
        if (end < text.length() && !space(text.charAt(end))) return null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((Character.isISOControl(c) && !space(c)) || (c >= 0x202a && c <= 0x202e)
                    || (c >= 0x2066 && c <= 0x2069) || c == 0x200e || c == 0x200f) return null;
        }
        return BASE + link.group(1);
    }

    private static boolean space(char c) {
        return c == '\r' || c == '\n' || c == '\t' || Character.isSpaceChar(c);
    }
}
