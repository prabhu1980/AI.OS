// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline action proposals for text the user deliberately supplied. Never executes an action. */
public final class SmartActions {
    private SmartActions() {}

    public static final class Suggestion {
        public final String kind, target, body, label;

        private Suggestion(String kind, String target, String body, String label) {
            this.kind = kind;
            this.target = target;
            this.body = body;
            this.label = label;
        }
    }

    private static final Pattern NUMBER = Pattern.compile(
            "^\\+?[(0-9][()0-9 -]{5,30}[0-9](?=$|[\\s:,])");
    private static final Pattern EMAIL = Pattern.compile(
            "^([a-zA-Z0-9][a-zA-Z0-9+._-]{0,63})@([a-zA-Z0-9.-]{3,253})(?=$|[\\s:,])");
    private static final Pattern BAD_ESCAPE = Pattern.compile("%(?:[01][0-9a-f]|7f|5c)", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNCLEAR = Pattern.compile(
            "\\b(?:avoid|stop|cancel|no|never|not|dont|[a-z]+n't|without|ignore|instead|or|and|is|was|are|were)\\b");
    private static final Pattern COMMAND_WORD = Pattern.compile("[a-zA-Z',:]*");
    // An already complete number followed by a numeric word could be the start of
    // the message. Never silently append that word to the recipient.
    private static final Pattern AMBIGUOUS_SUFFIX = Pattern.compile("[0-9]{7} +[0-9]|[0-9]{3} +[0-9]{1,2}$");

    /** Deliberately excludes short codes, dial pauses, USSD, extensions and non-ASCII digits. */
    public static String phone(String value) {
        if (value == null || value.length() > 64) return "";
        for (int i = 0; i < value.length(); ++i) if (value.charAt(i) < 32) return "";
        String text = value.trim();
        if (!NUMBER.matcher(text).matches()) return "";
        boolean plus = text.startsWith("+");
        StringBuilder digits = new StringBuilder();
        boolean open = false, closed = false;
        int groupStart = 0, possibleSecondNumber = -1;
        for (int i = plus ? 1 : 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                if (open || closed) return "";
                open = true;
                groupStart = digits.length();
            } else if (c == ')') {
                if (!open || digits.length() == groupStart) return "";
                open = false;
                closed = true;
            } else if (c == '-') {
                if (text.charAt(i - 1) == '-') return "";
            } else if (c == ' ') {
                if (digits.length() >= 7 && possibleSecondNumber == -1) possibleSecondNumber = digits.length();
            } else {
                digits.append(c);
            }
        }
        if (open || digits.length() < 7 || digits.length() > 15
                || (plus && digits.charAt(0) == '0')
                || (possibleSecondNumber >= 0 && digits.length() - possibleSecondNumber >= 7)) return "";
        return (plus ? "+" : "") + digits;
    }

    /**
     * A typed request from the guest. No natural-language interpretation or URI parsing.
     * The caller can open only a dialer or composer, never place a call or send a text.
     */
    static Suggestion guestPhone(String action, String target, String body) {
        boolean sms = "sms".equals(action);
        if (!sms && !"dial".equals(action)) return null;
        if (body == null || (!sms && !body.isEmpty()) || body.length() > 16384) return null;
        String number = phone(target);
        if (number.isEmpty()) return null;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') return null;
        }
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(body)
                || body.getBytes(StandardCharsets.UTF_8).length > 16384) return null;
        return new Suggestion(action, number, body, sms ? "Open Messages" : "Open dialer");
    }

    private static boolean validDomain(String host) {
        if (host == null || host.length() > 253) return false;
        String[] parts = host.toLowerCase(Locale.ROOT).split("\\.", -1);
        if (parts.length < 2 || !parts[parts.length - 1].matches("[a-z]{2,63}")) return false;
        for (String part : parts) {
            if (part.startsWith("xn--") || part.startsWith("-") || part.endsWith("-")
                    || !part.matches("[a-z0-9-]{1,63}")) return false;
        }
        return true;
    }

    private static String webHost(String text) {
        if (text.length() > 4096 || BAD_ESCAPE.matcher(text).find()) return null;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < 33 || text.charAt(i) > 126) return null;
        }
        try {
            URI uri = new URI(text);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || !validDomain(host)
                    || !host.equalsIgnoreCase(uri.getRawAuthority())) return null;
            return host;
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    private static String draft(String rest) {
        rest = rest.trim();
        if (rest.startsWith(":") || rest.startsWith(",")) rest = rest.substring(1).trim();
        return rest;
    }

    /** Classify the instruction only. Text after the first target cannot change the chosen action. */
    public static Suggestion suggest(String input) {
        String original = input == null ? "" : input;
        Suggestion fallback = new Suggestion("share", "", original, "Share text");
        if (original.length() > 16384 || original.indexOf('\0') >= 0) return fallback;
        String text = original.trim();
        if (text.isEmpty()) return fallback;
        int start = 0;
        while (start < text.length() && start <= 96) {
            int end = text.indexOf(' ', start);
            if (end == -1) end = text.length();
            String word = text.substring(start, end);
            if (!COMMAND_WORD.matcher(word).matches()) break;
            start = end + 1;
        }
        if (start > 96 || start >= text.length()) return fallback;
        String prefix = text.substring(0, start).trim().toLowerCase(Locale.ROOT);
        if (UNCLEAR.matcher(prefix).find()) return fallback;
        String action = prefix.isEmpty() ? "" : IntentModel.predict(prefix);
        String data = text.substring(start);
        if (action.equals("share")) return fallback;
        if (action.isEmpty() || action.equals("web")) {
            String host = webHost(data);
            if (host != null) {
                return new Suggestion("web", data, "", host.equalsIgnoreCase("facetime.apple.com")
                        ? "Open FaceTime link" : "Open link");
            }
        }
        if (action.isEmpty() || action.equals("email")) {
            Matcher email = EMAIL.matcher(data);
            if (email.find() && validDomain(email.group(2)) && !email.group(1).contains("..")
                    && !email.group(1).endsWith(".")) {
                String body = draft(data.substring(email.end()));
                if ((action.isEmpty() && email.end() != data.length()) || EMAIL.matcher(body).find()) {
                    return fallback;
                }
                return new Suggestion("email", email.group(), body, "Draft email");
            }
        }
        Matcher number = NUMBER.matcher(data);
        if (!number.find()) return fallback;
        if (AMBIGUOUS_SUFFIX.matcher(number.group()).find()) return fallback;
        String target = phone(number.group());
        if (target.isEmpty()) return fallback;
        String body = draft(data.substring(number.end()));
        if (action.equals("sms")) {
            if (!data.substring(number.end()).trim().startsWith(":") && NUMBER.matcher(body).find()) {
                return fallback;
            }
            return new Suggestion("sms", target, body, "Draft message");
        }
        if (number.end() == data.length() && (action.isEmpty() || action.equals("dial"))) {
            return new Suggestion("dial", target, "", "Open dialer");
        }
        return fallback;
    }

    /**
     * A small multinomial Naive Bayes model. Train once on bundled English commands,
     * with uniform class priors and additive smoothing. No user text is retained.
     * Bare targets use the validators above directly. The model only disambiguates
     * natural-language commands and has no authority to create or change a target.
     */
    private static final class IntentModel {
        private static final String[] LABELS = {"dial", "sms", "web", "email", "share"};
        private static final String[][] EXAMPLES = {
            {"call", "phone", "dial", "ring", "call back", "make a call to", "ring up",
             "place a call", "please dial", "call this number", "phone number", "call me at"},
            {"text", "sms", "message", "write to", "send", "send a text to", "text this number",
             "send an sms to", "message me at", "please message", "send a message", "text me"},
            {"open", "visit", "browse", "launch", "go to", "follow link", "open website",
             "join facetime", "show me", "view", "open this link", "please visit"},
            {"email", "mail", "compose email", "email this to", "write an email to", "send email",
             "email me at", "draft mail", "send a mail to", "please email", "mail to", "email address"},
            {"share", "note", "save", "remember", "copy", "share with", "my order number",
             "paste this", "send this idea", "account number", "my code", "save for later"}
        };
        private static final Map<String, int[]> COUNTS = new HashMap<>();
        private static final int[] TOTAL = new int[LABELS.length];
        private static final double ALPHA = 0.15;
        private static final Pattern STOP_WORD = Pattern.compile(
                "a|an|this|the|please|to|at|for|me|my|you|can|could|would|kindly|with|number|address");

        static {
            for (int k = 0; k < EXAMPLES.length; k++) {
                for (String command : EXAMPLES[k]) {
                    for (String token : command.split(" ")) {
                        if (STOP_WORD.matcher(token).matches()) continue;
                        int[] counts = COUNTS.get(token);
                        if (counts == null) COUNTS.put(token, counts = new int[LABELS.length]);
                        counts[k]++;
                        TOTAL[k]++;
                    }
                }
            }
        }

        static String predict(String command) {
            double[] scores = new double[LABELS.length];
            boolean first = true;
            for (String word : command.split("[^a-z]+")) {
                int[] counts = COUNTS.get(word);
                if (counts == null) continue;
                // "Save this email" and "email this" have very different meanings.
                if (first && counts[LABELS.length - 1] > 0) {
                    boolean onlyShare = true;
                    for (int i = 0; i < LABELS.length - 1; i++) {
                        if (counts[i] > 0) onlyShare = false;
                    }
                    if (onlyShare) return "share";
                }
                first = false;
                for (int i = 0; i < scores.length; i++) {
                    scores[i] += Math.log((counts[i] + ALPHA) / (TOTAL[i] + ALPHA * COUNTS.size()));
                }
            }
            int best = 0;
            for (int i = 1; i < scores.length; i++) if (scores[i] > scores[best]) best = i;
            double denominator = 0;
            for (double score : scores) denominator += Math.exp(score - scores[best]);
            // Reject weak or ambiguous evidence rather than guessing the recipient's intent.
            return 1.0 / denominator >= 0.55 ? LABELS[best] : "share";
        }
    }
}
