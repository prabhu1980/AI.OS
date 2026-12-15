// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

/** Only the AIOS directory in the iPhone Files app's local storage provider. */
final class GuestFolder {
    private static final String GROUPS = "private/var/mobile/Containers/Shared/AppGroup";
    private static final String META = ".com.apple.mobile_container_manager.metadata.plist";
    private static final String PROVIDER = "group.com.apple.FileProvider.LocalStorage";
    private static final String STORAGE = "File Provider Storage";
    private static final String MISSING =
            "Open Files in iOS, create a folder under On My iPhone, then try again.";
    private static final Pattern UUID_NAME = Pattern.compile(
            "(?i)[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}");
    private static final long MAX_BYTES = 512L << 20;
    private static final int BUFFER = 64 << 10;

    private GuestFolder() {}

    // Check from the filesystem root down. toRealPath()/getCanonicalFile() alone
    // would quietly accept a redirected parent before validating its children.
    private static Path directory(Path requested) throws IOException {
        Path path = requested.toAbsolutePath();
        if (!path.equals(path.normalize())) throw new IOException("Invalid folder path.");
        Path current = path.getRoot();
        for (Path part : path) {
            current = current.resolve(part);
            BasicFileAttributes attr;
            try {
                attr = Files.readAttributes(current, BasicFileAttributes.class, NOFOLLOW_LINKS);
            } catch (NoSuchFileException unavailable) {
                throw new IOException(MISSING, unavailable);
            }
            if (!attr.isDirectory() || attr.isOther() || attr.isSymbolicLink())
                throw new IOException("Linked folders are unavailable.");
        }
        return path;
    }

    // The identifier can appear in a binary plist. Never deserialize guest data.
    private static boolean localProvider(Path group) throws IOException {
        if (!UUID_NAME.matcher(group.getFileName().toString()).matches()
                || !Files.isDirectory(group, NOFOLLOW_LINKS)) return false;
        Path file = directory(group).resolve(META);
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return false;
        byte[] bytes = new byte[BUFFER + 1];
        int count = 0;
        try (InputStream in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            while (count < bytes.length) {
                int n = in.read(bytes, count, bytes.length - count);
                if (n < 0) break;
                if (n == 0) return false;
                count += n;
            }
        }
        return count <= BUFFER && new String(bytes, 0, count, StandardCharsets.ISO_8859_1)
                .contains(PROVIDER);
    }

    static File locate(File root) throws IOException {
        Path groups = directory(root.toPath().resolve(GROUPS));
        Path selected = null;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(groups)) {
            for (Path group : children) {
                if (!localProvider(group)) continue;
                Path storage = group.resolve(STORAGE);
                if (!Files.isDirectory(storage, NOFOLLOW_LINKS)) continue;
                if (selected != null) throw new IOException("Multiple iOS local storage folders found.");
                selected = storage;
            }
        }
        if (selected == null) throw new IOException(MISSING);
        Path folder = directory(selected).resolve("AIOS");
        try {
            Files.createDirectory(folder);
        } catch (FileAlreadyExistsException existing) {
            // Validate the existing entry below, including simultaneous creation.
        }
        return directory(folder).toFile();
    }

    private static Path checked(File folder) throws IOException {
        Path dir = directory(folder.toPath());
        Path group = dir.getParent() == null ? null : dir.getParent().getParent();
        if (group == null || group.getParent() == null || !group.getParent().endsWith(GROUPS)
                || !dir.endsWith(STORAGE + "/AIOS") || !localProvider(group))
            throw new IOException("Select the AIOS folder in On My iPhone.");
        return dir;
    }

    static boolean valid(String name) {
        return name != null && !name.trim().isEmpty() && !name.equals(".") && !name.equals("..")
                && !name.startsWith(".aios-") && name.getBytes(StandardCharsets.UTF_8).length <= 255
                && !name.matches("(?s).*[\\\\/:\\p{Cntrl}\\u202a-\\u202e\\u2066-\\u2069].*");
    }

    private static Path child(File folder, String name) throws IOException {
        if (!valid(name)) throw new IOException("Choose a file with a simple name up to 255 UTF-8 bytes.");
        return checked(folder).resolve(name);
    }

    static File[] list(File folder) throws IOException {
        return list(folder, Integer.MAX_VALUE);
    }

    static File[] list(File folder, int limit) throws IOException {
        ArrayList<File> files = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(checked(folder))) {
            for (Path entry : entries) {
                if (--limit < 0) throw new IOException("Too many shared entries.");
                if (valid(entry.getFileName().toString()) && Files.isRegularFile(entry, NOFOLLOW_LINKS))
                    files.add(entry.toFile());
            }
        }
        files.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return files.toArray(new File[0]);
    }

    static BasicFileAttributes attributes(File file) throws IOException {
        BasicFileAttributes attr = Files.readAttributes(file.toPath(), BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attr.isRegularFile() || attr.isSymbolicLink()) throw new IOException("Not a shared file.");
        return attr;
    }

    static InputStream open(File folder, String name) throws IOException {
        Path file = child(folder, name);
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS))
            throw new IOException("File missing or linked. Refresh and try again.");
        return Files.newInputStream(file, NOFOLLOW_LINKS);
    }

    /** Caller owns the input stream. Android disallows hard-link publication in app storage.
     * CREATE_NEW checks for collisions and creates the file in one filesystem operation. */
    static File put(File folder, String sourceName, InputStream input) throws IOException {
        Path target = child(folder, sourceName);
        if (Files.exists(target, NOFOLLOW_LINKS)) throw duplicate();
        BasicFileAttributes original = null;
        boolean complete = false;
        try {
            try (OutputStream out = Files.newOutputStream(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS)) {
                original = Files.readAttributes(target, BasicFileAttributes.class, NOFOLLOW_LINKS);
                copyBounded(input, out, MAX_BYTES);
            }
            // The folder may have moved during a long transfer.
            checked(folder);
            if (!sameFile(target, original))
                throw new IOException("Transfer interrupted. Please retry.");
            complete = true;
            return target.toFile();
        } catch (FileAlreadyExistsException collision) {
            throw duplicate();
        } catch (UnsupportedOperationException unsupported) {
            throw new IOException("This storage does not support safe imports.", unsupported);
        } finally {
            if (!complete && original != null) {
                directory(target.getParent());
                if (sameFile(target, original)) Files.deleteIfExists(target);
            }
        }
    }

    private static boolean sameFile(Path path, BasicFileAttributes original) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return false;
        Object key = original.fileKey();
        return key == null || key.equals(Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).fileKey());
    }

    static void copyBounded(InputStream input, OutputStream out, long remaining) throws IOException {
        byte[] block = new byte[BUFFER];
        while (true) {
            int n = input.read(block, 0, (int) Math.min(remaining + 1, block.length));
            if (n < 0) break;
            if (n == 0) throw new IOException("Could not read the selected file.");
            if (n > remaining) throw new IOException("Choose a file of 512 MiB or less.");
            out.write(block, 0, n);
            remaining -= n;
        }
    }

    private static IOException duplicate() {
        return new IOException("A file with that name exists. Rename it and try again.");
    }
}
