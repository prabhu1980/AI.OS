// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Simulated Link data container, including paths a guest might replace after discovery. */
public final class GuestLinkStateTest {
    private interface Operation { void run() throws IOException; }

    private static void reject(Operation attempt) throws IOException {
        try { attempt.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Invalid Link operation succeeded");
    }

    private static void rejectContainer(Path home, Path docs) throws IOException {
        reject(() -> GuestMailbox.ready(home, docs));
        reject(() -> GuestMailbox.connection(home, docs, "Offline"));
        reject(() -> GuestMailbox.library(home, docs, "Files"));
    }

    private static void expect(Path file, String value) throws IOException {
        if (!value.equals(new String(Files.readAllBytes(file), UTF_8)))
            throw new AssertionError("Unexpected contents of " + file.getFileName());
    }

    private static String repeat(char c, int count) {
        return new String(new char[count]).replace('\0', c);
    }

    private static void check(Path home) throws IOException {
        Path apps = Files.createDirectories(home.resolve(GuestMailbox.APPS));
        Path app = Files.createDirectory(apps.resolve(UUID.randomUUID().toString()));
        Path docs = Files.createDirectory(app.resolve("Documents"));
        Path meta = app.resolve(GuestMailbox.META);
        byte[] identity = "<string>dev.aios.link</string>".getBytes(UTF_8);
        Files.write(meta, identity);
        Path ready = docs.resolve(".aios-ready");
        Path network = docs.resolve("AIOS-network.txt");
        Path library = docs.resolve(".aios-files");
        reject(() -> GuestMailbox.ready(home, docs));
        for (int length : new int[]{0, 33}) {
            Files.write(ready, new byte[length]);
            reject(() -> GuestMailbox.ready(home, docs));
        }
        for (String marker : new String[]{"dev.aios.link/2", "dev.aios.link/4\n", "dev.aios.link/4\0"}) {
            Files.write(ready, marker.getBytes(UTF_8));
            if (GuestMailbox.ready(home, docs)) throw new AssertionError("Invalid readiness marker");
        }
        Files.write(ready, "dev.aios.link/4".getBytes(UTF_8));
        if (!GuestMailbox.ready(home, docs)) throw new AssertionError("Missing Link readiness");
        Files.setLastModifiedTime(ready, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()-46000));
        if (GuestMailbox.ready(home, docs)) throw new AssertionError("Stale Link readiness");
        Files.write(ready, "dev.aios.link/4".getBytes(UTF_8));

        GuestMailbox.connection(home, docs, repeat('é', 256));
        GuestMailbox.library(home, docs, repeat('é', 4096));
        expect(network, repeat('é', 256));
        expect(library, repeat('é', 4096));
        String summary = "Wi-Fi · Online\nMobile available\nBluetooth";
        String listing = "Files" + repeat('\n', 12) + "नमस्ते.txt";
        GuestMailbox.connection(home, docs, summary);
        GuestMailbox.library(home, docs, listing);
        for (String invalid : new String[]{null, "", "a\0b", "\ud800"}) {
            reject(() -> GuestMailbox.connection(home, docs, invalid));
            reject(() -> GuestMailbox.library(home, docs, invalid));
        }
        reject(() -> GuestMailbox.connection(home, docs, repeat('é', 256) + "a"));
        reject(() -> GuestMailbox.library(home, docs, repeat('é', 4096) + "a"));
        reject(() -> GuestMailbox.connection(home, docs, summary + "\n"));
        reject(() -> GuestMailbox.library(home, docs, listing + "\n"));
        rejectContainer(home, docs.resolve("../Documents"));
        rejectContainer(home, Files.createDirectory(app.resolve("Other")));
        Files.write(meta, "<string>dev.aios.linked</string>".getBytes(UTF_8));
        rejectContainer(home, docs);
        Files.write(meta, identity);
        expect(network, summary);
        expect(library, listing);
        try (Stream<Path> items = Files.list(docs)) {
            if (items.count() != 3) throw new AssertionError("Unexpected staging artifacts");
        }

        for (Path target : new Path[]{network, library, ready}) {
            Files.delete(target);
            Files.createDirectory(target);
        }
        rejectContainer(home, docs);
        for (Path target : new Path[]{network, library, ready}) Files.delete(target);

        Path outside = Files.createDirectory(home.resolve("outside"));
        Path sentinel = Files.write(outside.resolve(".aios-ready"), "dev.aios.link/4".getBytes(UTF_8));
        try {
            Files.createSymbolicLink(ready, sentinel);
        } catch (IOException | UnsupportedOperationException unsupported) {
            System.out.println("GuestLinkStateTest symlink fixture unavailable");
            return;
        }
        Files.createSymbolicLink(network, sentinel);
        Files.createSymbolicLink(library, sentinel);
        rejectContainer(home, docs);
        expect(sentinel, "dev.aios.link/4");
        for (Path target : new Path[]{network, library, ready}) Files.delete(target);
        Files.delete(docs);
        Files.createSymbolicLink(docs, outside);
        rejectContainer(home, docs);
        try (Stream<Path> files = Files.list(outside)) {
            if (files.count() != 1) throw new AssertionError("Write escaped Link container");
        }
    }

    public static void main(String[] args) throws IOException {
        Path home = Files.createTempDirectory("aios-link-state-");
        try {
            check(home);
            System.out.println("GuestLinkStateTest passed");
        } finally {
            try (Stream<Path> files = Files.walk(home)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(file);
            }
        }
    }
}
