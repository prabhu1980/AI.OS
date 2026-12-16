// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

/** Fixed paths only. Treat both the guest and the mailbox contents as untrusted. */
final class GuestMailbox {
    static final String APPS = "root/private/var/mobile/Containers/Data/Application";
    static final String META = ".com.apple.mobile_container_manager.metadata.plist";
    static final String REQUEST = "AIOS-request.json", INBOX = "AIOS-inbox.txt";
    static final String LIVE = ".aios-live";
    static final long LIVE_AGE = 60_000;
    static final int MAX_BYTES = 16 * 1024;
    static final long MAX_AGE = 90_000;
    private static final Pattern UUID_NAME = Pattern.compile(
            "(?i)[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");

    private GuestMailbox() {}

    static boolean uuid(String id) { return id != null && UUID_NAME.matcher(id).matches(); }

    static boolean fresh(long modified, long now) {
        return modified > 0 && now - MAX_AGE <= modified && modified <= now + 2000;
    }

    // A marker contains one operation and one random ID. Plaintext stays in unnamed buffers
    // inside the two named pipes, never in a regular file, saved preference or notification.
    static final class LiveSignal {
        final String id;
        final char action;
        final long modified;
        LiveSignal(String value, long at) throws IOException {
            if (value.length() != 37 || "IRS".indexOf(value.charAt(0)) < 0 || !uuid(value.substring(1)))
                throw new IOException();
            id = value.substring(1);
            action = value.charAt(0);
            modified = at;
        }
    }

    private static void checkDocuments(Path home, Path docs) throws IOException {
        if (!docs.getParent().getParent().equals(applications(home)) || !matches(docs.getParent())
                || !docs.getFileName().toString().equals("Documents")
                || !Files.isDirectory(docs, NOFOLLOW_LINKS)) throw new IOException();
    }

    static boolean ready(Path home, Path docs) throws IOException {
        checkDocuments(home,docs);
        Path marker = docs.resolve(".aios-ready");
        long age = System.currentTimeMillis() - Files.getLastModifiedTime(marker, NOFOLLOW_LINKS).toMillis();
        return age >= -2000 && age <= 45000 && "dev.aios.link/4".equals(new String(read(marker, 32),
                StandardCharsets.US_ASCII));
    }

    static LiveSignal signal(Path home, Path docs) throws IOException {
        checkDocuments(home, docs);
        Path source = docs.resolve(LIVE);
        long modified = Files.getLastModifiedTime(source, NOFOLLOW_LINKS).toMillis();
        return new LiveSignal(new String(read(source, 37), StandardCharsets.US_ASCII), modified);
    }

    static boolean newCopy(long stamp, long after, long now) {
        return stamp > 0 && stamp > after && stamp <= now && stamp >= now - LIVE_AGE;
    }

    // Conservative extra checks, never a guarantee that unmarked data is public.
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)\\b(?:otp|pin|password|passcode|verification code|one[ -]time|token|cvv|secret|bearer|"
            + "api[_ -]?key|private key|auth(?:orization)?)\\b|(?:\\p{Nd}[ -]?){12}"
            + "|\\p{Nd}{4}|(?:^|[?&])(?:sig|key|code|access_token)="
            + "|[A-Za-z0-9_+/=-]{28,}");

    static boolean liveText(String text) {
        return text != null && text.length() <= 4087 && !text.trim().isEmpty()
                && text.indexOf('\0') < 0 && StandardCharsets.UTF_8.newEncoder().canEncode(text)
                && text.getBytes(StandardCharsets.UTF_8).length <= 4087 && !PRIVATE.matcher(text).find()
                && !resemblesPassword(text);
    }

    private static boolean resemblesPassword(String text) {
        if (text.length() < 8 || text.startsWith("https://")) return false;
        boolean digit = false, upper = false, lower = false, symbol = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) return false;
            if (Character.isUpperCase(c)) upper = true;
            else if (Character.isLowerCase(c)) lower = true;
            else if (Character.isDigit(c)) digit = true;
            else symbol = true;
        }
        return (upper || lower) && digit && ((upper && lower) || symbol);
    }

    /** Return the updated set or null if this request is a replay. The file never stores content. */
    static String remember(String recent, String id) {
        if (!uuid(id)) return null;
        String key = id.toLowerCase(java.util.Locale.ROOT) + "\n";
        if (recent.contains(key)) return null;
        int first = Math.max(0, recent.length() - 255 * 37);
        return recent.substring(first) + key;
    }

    static boolean valid(String id, String action, String target, String body) {
        if (!uuid(id) || action == null || target == null || body == null
                || target.indexOf('\0') >= 0 || body.indexOf('\0') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(body)) return false;
        switch (action) {
            case "dial":
            case "call":
            case "sms":
                return ("sms".equals(action) || body.isEmpty()) && !SmartActions.phone(target).isEmpty();
            case "web":
                if (!body.isEmpty() || !target.startsWith("https://")) return false;
                SmartActions.Suggestion link = SmartActions.suggest(target);
                return "web".equals(link.kind) && target.equals(link.target);
            case "share":
            case "clipboard":
                return target.isEmpty() && !body.isEmpty();
            case "browse":
                return body.isEmpty() && (target.isEmpty() || target.matches("[0-9a-f]{32}"));
            case "files":
            case "apps":
            case "wifi":
            case "mobile":
            case "battery":
            case "bluetooth":
            case "audio":
                return target.isEmpty() && body.isEmpty();
            default:
                return false;
        }
    }

    /** The host supplies the trusted app files directory. Check every guest component. */
    static Path applications(Path home) throws IOException {
        Path current = home;
        for (String child : APPS.split("/")) {
            current = current.resolve(child);
            if (!Files.isDirectory(current, NOFOLLOW_LINKS)) throw new IOException();
        }
        return current;
    }

    private static byte[] read(Path file, int max) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attrs.isRegularFile() || attrs.size() <= 0 || attrs.size() > max) throw new IOException();
        byte[] data = new byte[(int) attrs.size()];
        try (InputStream in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            int used = 0;
            while (used < data.length) {
                int size = in.read(data, used, data.length - used);
                if (size <= 0) throw new IOException();
                used += size;
            }
            if (in.read() != -1) throw new IOException();
        }
        return data;
    }

    private static boolean matches(Path container) {
        if (!uuid(container.getFileName().toString()) || !Files.isDirectory(container, NOFOLLOW_LINKS))
            return false;
        try {
            String plist = new String(read(container.resolve(META), 65536), StandardCharsets.ISO_8859_1);
            // Binary plist ASCII string of length 13, or the XML representation.
            return plist.contains("<string>dev.aios.link</string>")
                    || (plist.startsWith("bplist00") && plist.contains("\u005ddev.aios.link"));
        } catch (IOException missingOrInvalid) {
            return false;
        }
    }

    static Path documents(Path home) throws IOException {
        Path result = null;
        try (DirectoryStream<Path> containers = Files.newDirectoryStream(applications(home))) {
            int visited = 0;
            for (Path container : containers) {
                if (++visited > 4096) throw new IOException();
                if (!matches(container)) continue;
                Path documents = container.resolve("Documents");
                if (result != null || !Files.isDirectory(documents, NOFOLLOW_LINKS)) throw new IOException();
                result = documents;
            }
        }
        if (result == null) throw new IOException();
        return result;
    }

    static String readRequest(Path home, Path docs, long now) throws IOException {
        if (!docs.equals(documents(home))) throw new IOException();
        Path source = docs.resolve(REQUEST);
        if (!Files.isRegularFile(source, NOFOLLOW_LINKS)) throw new IOException();
        // Claim exactly one submission. A second tap may already be publishing its replacement.
        Path claimed = home.resolve(".aios-reading-" + UUID.randomUUID());
        Files.move(source, claimed, ATOMIC_MOVE);
        try {
            if (!fresh(Files.getLastModifiedTime(claimed, NOFOLLOW_LINKS).toMillis(), now)) throw new IOException();
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(read(claimed, MAX_BYTES))).toString();
        } finally {
            Files.deleteIfExists(claimed);
        }
    }

    /** Single-slot inbox. Publish the new draft only after the entire UTF-8 payload is staged. */
    static void deliver(Path home, String text) throws IOException {
        publish(home, documents(home), INBOX, text);
    }

    static void connection(Path home, Path docs, String summary) throws IOException {
        if (summary == null || summary.getBytes(StandardCharsets.UTF_8).length > 512
                || summary.split("\n",-1).length > 3) throw new IOException();
        checkDocuments(home, docs);
        publish(home, docs, "AIOS-network.txt", summary);
    }

    /** Hardware snapshot from the HAL. No coordinates or identifiers. */
    static void hardware(Path home, Path docs, String snapshot) throws IOException {
        if (snapshot == null || !snapshot.startsWith("hal 1\n")
                || snapshot.getBytes(StandardCharsets.UTF_8).length > 1024
                || snapshot.split("\n", -1).length > 22 || snapshot.indexOf('\0') >= 0)
            throw new IOException();
        checkDocuments(home, docs);
        publish(home, docs, "AIOS-hardware.txt", snapshot);
    }

    static void library(Path home, Path docs, String text) throws IOException {
        if (text == null || text.getBytes(StandardCharsets.UTF_8).length > 8192
                || text.split("\n",-1).length > 13) throw new IOException();
        checkDocuments(home, docs);
        publish(home, docs, ".aios-files", text);
    }

    private static void publish(Path home, Path docs, String name, String text) throws IOException {
        if (text == null || text.isEmpty() || text.length() > MAX_BYTES || text.indexOf('\0') >= 0
                || !StandardCharsets.UTF_8.newEncoder().canEncode(text)) throw new IOException();
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException();
        Path inbox = docs.resolve(name);
        if (Files.exists(inbox, NOFOLLOW_LINKS) && !Files.isRegularFile(inbox, NOFOLLOW_LINKS))
            throw new IOException();
        Path temp = docs.resolve(".aios-" + UUID.randomUUID() + ".tmp");
        try {
            Files.write(temp, bytes, CREATE_NEW, WRITE, NOFOLLOW_LINKS);
            checkDocuments(home, docs);
            if (!Files.isRegularFile(temp, NOFOLLOW_LINKS)) throw new IOException();
            Files.move(temp, inbox, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            if (Files.exists(temp, NOFOLLOW_LINKS) && docs.equals(documents(home))) Files.deleteIfExists(temp);
        }
    }
}
