// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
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
        for (String action : new String[]{"apps", "wifi", "mobile", "battery", "bluetooth", "audio"})
            check(GuestMailbox.valid(id, action, "", ""));
        check(!GuestMailbox.valid(id, "wifi", "x", ""));
        check(GuestMailbox.valid(id, "call", "2025550148", ""));
        check(!GuestMailbox.valid(id, "call", "*#06#", ""));
        check(!GuestMailbox.valid(id, "call", "2025550148", "no"));
        check(GuestMailbox.valid(id, "files", "", ""));
        check(GuestMailbox.valid(id, "browse", "", ""));
        check(GuestMailbox.valid(id, "browse", "0123456789abcdef0123456789abcdef", ""));
        check(!GuestMailbox.valid(id, "browse", "../a", ""));
        check(!GuestMailbox.valid(id, "browse", "", "foo"));
        check(!GuestMailbox.valid("invalid", "sms", "2025550148", ""));
        check(!GuestMailbox.valid(id, "dial", "*#06#", ""));
        check(!GuestMailbox.valid(id, "web", "intent://host", ""));
        check(!GuestMailbox.valid(id, "web", "https://example.org/%0d%0a", ""));
        check(!GuestMailbox.valid(id, "clipboard", "", ""));
        check(!GuestMailbox.valid(id, "share", "", "\ud800"));
        check(!GuestMailbox.valid(id, "send", "2025550148", ""));
        check(GuestMailbox.newCopy(72_000, 71_000, 80_000));
        check(!GuestMailbox.newCopy(72_000, 72_000, 80_000));
        check(!GuestMailbox.newCopy(71_000, 72_000, 80_000));
        check(!GuestMailbox.newCopy(82_000, 72_000, 80_000));
        check(!GuestMailbox.newCopy(1_000, 0, 62_000));
        check(GuestMailbox.liveText("Meeting at noon ✓"));
        check(GuestMailbox.liveText("নমস্কার · 你好"));
        for (String unsafe : new String[]{null, "", "  ", "a\0b", "\ud800", "123456", "1234 5678 9012 3456",
                "OTP: 999", "Api-key abc", "Bearer test", "password = let me in", "XsYc3vAm!",
                new String(new char[4087]).replace('\0', '1'),
                "https://example.org/?token=abcdef", new String(new char[1400]).replace('\0', '界')})
            check(!GuestMailbox.liveText(unsafe));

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
            Path live = docs.resolve(GuestMailbox.LIVE);
            write(live, "R"+id);
            GuestMailbox.LiveSignal signal = GuestMailbox.signal(home, docs);
            check(signal.action == 'R' && id.equals(signal.id));
            write(live, "Z"+id);
            reject(() -> GuestMailbox.signal(home, docs));
            write(live, "S"+id+"suffix");
            reject(() -> GuestMailbox.signal(home, docs));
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
            check(!Files.exists(request));
            write(request, draft);
            Files.setLastModifiedTime(request, FileTime.fromMillis(now - 91_000));
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            check(!Files.exists(request));
            write(request, draft);
            Files.setLastModifiedTime(request, FileTime.fromMillis(now + 10000));
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.write(request, new byte[16385]);
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            Files.write(request, new byte[]{(byte) 0xC0});
            reject(() -> GuestMailbox.readRequest(home, docs, now));
            check(!Files.exists(request));
            try (DirectoryStream<Path> claims = Files.newDirectoryStream(home, ".aios-reading-*")) {
                check(!claims.iterator().hasNext());
            }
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
