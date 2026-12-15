// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

public final class GuestMailboxTest {
    private interface Operation { void run() throws IOException; }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }

    private static void reject(Operation operation) throws IOException {
        try { operation.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Invalid mailbox operation accepted");
    }

    private static void write(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws IOException {
        String id = UUID.randomUUID().toString();
        String replay = GuestMailbox.remember("", id);
        check(replay != null && GuestMailbox.remember(replay, id.toUpperCase(java.util.Locale.ROOT)) == null);
        check(GuestMailbox.remember(replay, "../invalid") == null);
        for (int i = 0; i < 300; i++) replay = GuestMailbox.remember(replay, UUID.randomUUID().toString());
        check(replay != null && replay.length() == 256 * 37);
        check(GuestMailbox.valid(id, "sms", "+1 202 555 0178", "Hello"));
        check(GuestMailbox.valid(id, "web", "https://example.org/a", ""));
        check(GuestMailbox.valid(id, "share", "", "नमस्ते"));
        for (String action : new String[]{"apps", "wifi", "bluetooth", "audio"})
            check(GuestMailbox.valid(id, action, "", ""));
        check(!GuestMailbox.valid(id, "wifi", "x", ""));
        check(!GuestMailbox.valid("invalid", "sms", "2025550148", ""));
        check(!GuestMailbox.valid(id, "dial", "*#06#", ""));
        check(!GuestMailbox.valid(id, "web", "intent://host", ""));
        check(!GuestMailbox.valid(id, "web", "https://example.org/%0d%0a", ""));
        check(!GuestMailbox.valid(id, "clipboard", "", ""));
        check(!GuestMailbox.valid(id, "share", "", "\ud800"));
        check(!GuestMailbox.valid(id, "send", "2025550148", ""));

        Path home = Files.createTempDirectory("aios-mailbox-");
        try {
            reject(() -> GuestMailbox.deliver(home, "missing"));
            Path apps = Files.createDirectories(home.resolve(GuestMailbox.APPS));
            Path container = Files.createDirectory(apps.resolve(id));
            Path docs = Files.createDirectory(container.resolve("Documents"));
            Path metadata = container.resolve(GuestMailbox.META);
            write(metadata, "<string>dev.aios.linked</string>");
            reject(() -> GuestMailbox.documents(home));
            write(metadata, "<string>dev.aios.link</string>");
            check(GuestMailbox.documents(home).equals(docs));
            write(metadata, "bplist00]dev.aios.link");
            String draft = "Quick ✓ · 你好";
            GuestMailbox.deliver(home, "replace me");
            GuestMailbox.deliver(home, draft);
            Path inbox = docs.resolve(GuestMailbox.INBOX);
            check(draft.equals(new String(Files.readAllBytes(inbox), StandardCharsets.UTF_8)));
            reject(() -> GuestMailbox.deliver(home, ""));
            reject(() -> GuestMailbox.deliver(home, new String(new char[6000]).replace('\0', '你')));
            Path request = docs.resolve(GuestMailbox.REQUEST);
            long now = System.currentTimeMillis();
            write(request, draft);
            check(GuestMailbox.readRequest(home, docs, now).equals(draft));
            Files.setLastModifiedTime(request, FileTime.fromMillis(now - 91_000));
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.setLastModifiedTime(request, FileTime.fromMillis(now + 10000));
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.write(request, new byte[16385]);
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.write(request, new byte[]{(byte) 0xC0});
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.delete(request);
            try {
                Files.createSymbolicLink(request, inbox);
            } catch (IOException | UnsupportedOperationException unsupported) {
                System.out.println("GuestMailboxTest symlink fixture unavailable");
            }
            if (Files.isSymbolicLink(request)) reject(() -> GuestMailbox.readRequest(home, docs, now));
            Path duplicate = Files.createDirectory(apps.resolve(UUID.randomUUID().toString()));
            Files.createDirectory(duplicate.resolve("Documents"));
            Files.copy(metadata, duplicate.resolve(GuestMailbox.META));
            reject(() -> GuestMailbox.deliver(home, "ambiguous target"));
            System.out.println("GuestMailboxTest passed");
        } finally {
            try (Stream<Path> entries = Files.walk(home)) {
                for (Path file : entries.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(file);
            }
        }
    }
}
