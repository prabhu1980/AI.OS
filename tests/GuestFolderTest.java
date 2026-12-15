// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;

public final class GuestFolderTest {
    private static final String META = ".com.apple.mobile_container_manager.metadata.plist";
    private static final byte[] DATA = "AIOS ✓".getBytes(StandardCharsets.UTF_8);
    private static final byte[] LOCAL = "bplist00\u0000group.com.apple.FileProvider.LocalStorage"
            .getBytes(StandardCharsets.US_ASCII);

    private interface Operation { void run() throws IOException; }

    private static void rejected(Operation operation) throws IOException {
        try {
            operation.run();
            throw new AssertionError("Unsafe operation succeeded");
        } catch (IOException expected) {
            check(expected.getMessage() != null);
        }
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }

    public static void main(String[] args) throws IOException {
        Path base = Files.createTempDirectory("aios-folder-");
        try {
            exercise(base);
            System.out.println("GuestFolderTest passed");
        } finally {
            try (Stream<Path> entries = Files.walk(base)) {
                for (Path path : entries.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(path);
            }
        }
    }

    private static void exercise(Path base) throws IOException {
        Path root = Files.createDirectory(base.resolve("root"));
        File guest = root.toFile();
        rejected(() -> GuestFolder.locate(guest));
        Path groups = Files.createDirectories(root.resolve("private/var/mobile/Containers/Shared/AppGroup"));
        Path unrelated = Files.createDirectory(groups.resolve("not-a-uuid"));
        Files.write(unrelated.resolve(META), LOCAL);
        Files.createDirectory(unrelated.resolve("File Provider Storage"));
        Path group = Files.createDirectory(groups.resolve(UUID.randomUUID().toString()));
        Path storage = group.resolve("File Provider Storage");
        Path metadata = group.resolve(META);
        Files.write(metadata, LOCAL);
        rejected(() -> GuestFolder.locate(guest));
        check(!Files.exists(storage));
        Files.createDirectory(storage);
        Files.write(metadata, DATA);
        rejected(() -> GuestFolder.locate(guest));
        Files.write(metadata, Arrays.copyOf(LOCAL, 65_537));
        rejected(() -> GuestFolder.locate(guest));
        Files.write(metadata, LOCAL);
        File folder = GuestFolder.locate(guest);
        check(folder.equals(GuestFolder.locate(guest)));
        check(folder.equals(storage.resolve("AIOS").toFile()));
        check(GuestFolder.list(folder).length == 0);
        rejected(() -> GuestFolder.list(base.toFile()));

        File file = GuestFolder.put(folder, "日本語.txt", new ByteArrayInputStream(DATA));
        rejected(() -> GuestFolder.put(folder, file.getName(), new ByteArrayInputStream(LOCAL)));
        try (InputStream in = GuestFolder.open(folder, file.getName())) {
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            GuestFolder.copyBounded(in, result, DATA.length);
            check(Arrays.equals(DATA, result.toByteArray()));
        }
        rejected(() -> GuestFolder.copyBounded(new ByteArrayInputStream(DATA),
                new ByteArrayOutputStream(), DATA.length - 1));
        byte[] many = new byte[200_000];
        check(GuestFolder.put(folder, "data", new ByteArrayInputStream(many)).length() == many.length);
        for (String name : new String[]{"../test", "..\\test", "/absolute", "C:tmp", "a/b", "\u0000",
                ".", "..", "", " ", null, ".aios-disguise.part", "a\u202etxt"}) {
            rejected(() -> GuestFolder.open(folder, name));
            rejected(() -> GuestFolder.put(folder, name, new ByteArrayInputStream(DATA)));
        }
        rejected(() -> GuestFolder.put(folder, "broken", new InputStream() {
            @Override public int read() throws IOException { throw new IOException("Cancelled"); }
        }));
        check(folder.list() != null && folder.list().length == 2);
        Files.createDirectory(folder.toPath().resolve("nested"));
        check(GuestFolder.list(folder).length == 2);
        rejected(() -> GuestFolder.open(folder, "nested"));

        Path outside = Files.write(base.resolve("private"), DATA);
        Path link = folder.toPath().resolve("link");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (IOException | UnsupportedOperationException e) {
            if (File.separatorChar != '\\') throw e;
            System.out.println("Symbolic link test skipped on Windows: " + e.getMessage());
            return;
        }
        check(GuestFolder.list(folder).length == 2);
        rejected(() -> GuestFolder.open(folder, "link"));
        rejected(() -> GuestFolder.put(folder, "link", new ByteArrayInputStream(LOCAL)));
        check(Arrays.equals(DATA, Files.readAllBytes(outside)));
        Files.delete(metadata);
        Files.createSymbolicLink(metadata, Files.write(base.resolve("fake"), LOCAL));
        rejected(() -> GuestFolder.locate(guest));
        Files.delete(metadata);
        Files.write(metadata, LOCAL);
        Files.move(folder.toPath(), storage.resolve("old"));
        Files.createSymbolicLink(folder.toPath(), base);
        rejected(() -> GuestFolder.locate(guest));
        rejected(() -> GuestFolder.list(folder));
        rejected(() -> GuestFolder.open(folder, "private"));
    }
}
