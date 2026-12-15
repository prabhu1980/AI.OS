// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.Arrays;

/** Run with a plain Java 8+ VM. All examples are synthetic. */
public final class SmartActionsTest {
    private static final String[][] REGRESSION = {
        {"dial", "Could you call +1 (202) 555-0142"},
        {"dial", "Kindly phone 202-555-0142"},
        {"dial", "Please ring this number 202 555 0142"},
        {"dial", "Dial me at 2025550142"},
        {"sms", "Please text +1 202 555 0142: See you at 6"},
        {"sms", "Could you message 202-555-0142 Hello!"},
        {"sms", "SMS this number 2025550142, Call back soon"},
        {"sms", "Send a message to 2025550142: open this link"},
        {"web", "Please browse https://example.com/path"},
        {"web", "Could you open https://example.com"},
        {"web", "Visit this website https://example.org/?lang=en"},
        {"web", "Join this FaceTime link https://facetime.apple.com/join#v=1"},
        {"email", "Could you email alex@example.org: Meet at noon"},
        {"email", "Please send an email to team@example.org Status update"},
        {"email", "Mail this to a.b+test@example.com, Hello"},
        {"email", "Draft an email to editor@example.org"},
        {"share", "My account code 2025550142"},
        {"share", "Please save https://example.com"},
        {"share", "Remember my email address later@example.org"},
        {"share", "Copy this number 2025550142"},
        {"dial", "Call this phone +1 202 555 0110"},
        {"dial", "Can you place a call to 202-555-0111"},
        {"dial", "Please ring back 2025550112"},
        {"sms", "Please send a text to 2025550113: Meeting at 8"},
        {"sms", "Write an SMS to 2025550114: How are you?"},
        {"sms", "Can you text 2025550115 See you later"},
        {"web", "Could you launch https://example.org/map"},
        {"web", "Go to this link https://example.com/news"},
        {"web", "Follow this link https://example.org/test"},
        {"email", "Kindly compose an email to sales@example.org"},
        {"email", "Write an email for help@example.org: Please call"},
        {"email", "Could you mail support@example.org, Any updates?"},
        {"share", "I have a new order number 2025550116"},
        {"share", "Share this link https://example.org"},
        {"share", "This is my address user@example.org"}
    };

    // Unseen at training time. These synthetic examples test command phrasing only.
    private static final String[][] HELD_OUT = {
        {"dial", "Would you kindly dial +1 (202) 555-0190"},
        {"dial", "Please call back at 202-555-0191"},
        {"dial", "Could you ring up 2025550192"},
        {"sms", "Text me on 2025550193: 8 pm works"},
        {"sms", "Send a quick message to 2025550194, Welcome!"},
        {"sms", "Can you please send an SMS to 2025550195: OK"},
        {"web", "Launch this website https://example.org/index"},
        {"web", "Please open this website https://example.net/map"},
        {"web", "Would you visit https://example.com/shop"},
        {"email", "Can you draft an email for dev@example.org"},
        {"email", "Please mail the team at people@example.org: Thanks"},
        {"email", "Write a quick email to editor@example.net: Hi!"},
        {"share", "Can you save support@example.org"},
        {"share", "Make a note of this idea https://example.com"},
        {"share", "Order code for today 2025550196"}
    };

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void verify(String text, String kind, String target, String body) {
        SmartActions.Suggestion s = SmartActions.suggest(text);
        check(kind.equals(s.kind) && target.equals(s.target) && body.equals(s.body)
                && !s.label.isEmpty(), "Unexpected action for " + text + ": " + s.kind);
    }

    public static void main(String[] args) {
        checkGuestPhone();
        int correct = 0;
        for (String[] example : REGRESSION) {
            check(example[0].equals(SmartActions.suggest(example[1]).kind), "Regression: " + example[1]);
        }
        for (String[] example : HELD_OUT) {
            SmartActions.Suggestion result = SmartActions.suggest(example[1]);
            if (example[0].equals(result.kind)) correct++;
            else System.err.println("Mismatch: " + example[1] + " -> " + result.kind);
        }
        System.out.println("Intent proposals on held-out commands: " + correct + "/" + HELD_OUT.length);
        check(correct >= HELD_OUT.length * 0.9, "Intent regression");

        verify(null, "share", "", "");
        verify(" +1 (202) 555-0142 ", "dial", "+12025550142", "");
        verify("2025550142", "dial", "2025550142", "");
        verify("Text 2025550142: Ol\u00e1!\n\ud83d\udc4b", "sms", "2025550142", "Ol\u00e1!\n\ud83d\udc4b");
        verify("sms 2025550142", "sms", "2025550142", "");
        verify("SMS +1 (202) 555-0142: 8 pm works", "sms", "+12025550142", "8 pm works");
        verify("Text 2025550142: 2025550199 is my office", "sms", "2025550142", "2025550199 is my office");
        verify("Please call +91 98765 43210", "dial", "+919876543210", "");
        verify("person+demo@shop.example.org", "email", "person+demo@shop.example.org", "");
        verify("Email team@example.org: Hello!", "email", "team@example.org", "Hello!");
        String faceTime = "https://facetime.apple.com/join#v=1&p=test";
        verify(faceTime, "web", faceTime, "");
        check(SmartActions.suggest(faceTime).label.contains("FaceTime"), "FaceTime label");
        check(!SmartActions.suggest("https://facetime.apple.com.example.com/join").label.contains("FaceTime"),
                "Do not brand lookalike domains");
        String[] unsafe = {
            "", "   ", "Just a thought", "Do not call 2025550142", "Don't text 2025550142",
            "Call or text 2025550142", "Call and text 2025550142", "Call 2025550142 or 2025550101",
            "Call 2025550142 2025550199", "Call 5550142 5550199", "Shouldn't dial 2025550142",
            "Text 2025550142 8 pm works", "SMS 2025550142 12:30 meeting", "Text 2025550142 +12025550199",
            "Text +1 (202) 555-0142 8 pm works", "Text 202 555 0142 12:30 meeting",
            "Call 2025550142;123", "2025550142,123", "*21*2025550142#", "911", "+01234567890",
            "2025550142#4", "1234567890123456", "(202 555-0142", "1-800-FLOWERS", "tel:2025550142",
            "Call 2025550142\nhttps://example.org", "2025550142\0", "mailto:alex@example.org",
            "a..b@example.org", "person@example.org?bcc=other@example.org", "a@-foo.com",
            "person%0a@example.org", "foo@example.org\r\nBcc: bad@example.org", "http://example.org",
            "file:///data/foo", "javaScript:alert(1)", "intent://host", "https://host",
            "https://apple.com@evil.example", "https://trusted.com\\@example.org",
            "https://example.com:8080/", "https://example.com/%0a", "https://127.0.0.1/",
            "https://xn--apple-abc.example", "https://example.org\nhttps://other.org",
            "https://ex\u0430mple.org", "https://example.com/\u202efoo", "Open https://a..com"
        };
        for (String input : unsafe) verify(input, "share", "", input);
        check(SmartActions.phone(null).isEmpty(), "Null number");
        check(SmartActions.phone("2025550142\n").isEmpty(), "Control characters");
        check(SmartActions.phone("1234567").equals("1234567"), "Minimum length");
        check(SmartActions.phone("+123456789012345").equals("+123456789012345"), "Maximum length");
        char[] huge = new char[65536];
        Arrays.fill(huge, '9');
        String oversize = new String(huge);
        verify(oversize, "share", "", oversize);
        check(SmartActions.phone(oversize).isEmpty(), "Reject oversized number");
        System.out.println("Action extraction and safety boundaries passed.");
    }

    private static void checkGuestPhone() {
        String body = "Don't call. Meet at 8?\nTo: +12025550199 &body=hello \ud83d\udc4b";
        SmartActions.Suggestion sms = SmartActions.guestPhone("sms", "+1 (202) 555-0178", body);
        check(sms != null && sms.kind.equals("sms") && sms.target.equals("+12025550178")
                && body.equals(sms.body), "Guest SMS must preserve the exact draft as data.");
        SmartActions.Suggestion dial = SmartActions.guestPhone("dial", "202 555 0178", "");
        check(dial != null && dial.kind.equals("dial") && dial.target.equals("2025550178")
                && dial.body.isEmpty(), "Guest dialer target");
        for (String invalid : new String[]{null, "", "911", "12345", "*#06#", "**21*2025550178#",
                "tel:2025550178", "smsto:2025550178", "2025550178?body=other", "2025550178;123",
                "2025550178,123", "2025550178\n", "2025550178%23", "2025550178\u202e",
                "+12025550178 +12025550179", "1234567890123456"}) {
            check(SmartActions.guestPhone("dial", invalid, "") == null, "Reject unsafe dialer target.");
            check(SmartActions.guestPhone("sms", invalid, body) == null, "Reject unsafe SMS target.");
        }
        for (String invalid : new String[]{null, "", "SMS", "call", "ACTION_CALL", "send", "web", "dial "}) {
            check(SmartActions.guestPhone(invalid, "2025550178", "") == null, "Reject unsupported action.");
        }
        check(SmartActions.guestPhone("dial", "2025550178", body) == null, "No extra dialer data.");
        for (String invalid : new String[]{null, "bad\0text", "bad\ud83d", "\u001bphone"}) {
            check(SmartActions.guestPhone("sms", "2025550178", invalid) == null, "Invalid message data.");
        }
        char[] huge = new char[8193];
        Arrays.fill(huge, '\u00e9');
        check(SmartActions.guestPhone("sms", "2025550178", new String(huge)) == null, "SMS byte limit");
        check(SmartActions.guestPhone("sms", "2025550178", new String(huge, 0, 8192)) != null,
                "SMS exact UTF-8 limit");
        System.out.println("Guest dialer and SMS request boundaries passed.");
    }
}
