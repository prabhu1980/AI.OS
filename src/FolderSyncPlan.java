// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Additive sync. Metadata-only comparisons, no content crawling or deletion propagation. */
final class FolderSyncPlan {
    static final int MAX_ENTRIES = 512;
    static final int MAX_BATCH = 8;
    static final long MAX_BYTES = 512L << 20;
    static final long QUIET_MS = 3000;

    static final class Item {
        final String name, id, key, stamp;
        final boolean android;
        final long size, modified;

        Item(boolean android, String name, long size, long modified) {
            this.android = android;
            this.name = name;
            this.size = size;
            this.modified = modified;
            id = normalize(name);
            key = (android ? "a-" : "i-") + digest(id);
            stamp = size + "/" + modified;
        }
    }

    static final class Copy {
        final Item source;
        final String target;

        Copy(Item source, String target) {
            this.source = source;
            this.target = target;
        }
    }

    final List<Copy> copies = new ArrayList<>();
    final Map<String, String> next = new HashMap<>();
    private final Set<String> used = new HashSet<>();
    private long bytes;
    int held, deferred;

    FolderSyncPlan(List<Item> android, List<Item> ios, Map<String, String> previous, long now) {
        if (android.size() > MAX_ENTRIES || ios.size() > MAX_ENTRIES)
            throw new IllegalArgumentException("Too many entries for folder sync");
        Map<String, Item> a = index(android), i = index(ios);
        // Stable ordering keeps copy batches reproducible regardless of provider ordering.
        for (String id : new TreeSet<>(used)) {
            if ((a.containsKey(id) && a.get(id) == null) || (i.containsKey(id) && i.get(id) == null)) {
                held++; // ambiguous normalization or case collision
                continue;
            }
            Item left = a.get(id), right = i.get(id);
            if (left != null && right != null && !previous.containsKey(left.key)
                    && !previous.containsKey(right.key)) held++;
            consider(left, right, previous, now);
            consider(right, left, previous, now);
        }
    }

    private Map<String, Item> index(List<Item> entries) {
        Map<String, Item> items = new HashMap<>();
        for (Item item : entries) {
            used.add(item.id);
            items.put(item.id, items.containsKey(item.id) ? null : item);
        }
        return items;
    }

    private void consider(Item item, Item peer, Map<String, String> previous, long now) {
        if (item == null) return;
        String prior = previous.get(item.key);
        if (prior != null) next.put(item.key, prior);
        if (item.stamp.equals(prior)) return; // Removing a peer never resurrects the old copy.
        if (peer != null && prior == null) {
            next.put(item.key, item.stamp); // Existing same-name files stay in place.
            return;
        }
        if (!eligible(item.name) || item.size < 0 || item.size > MAX_BYTES
                || item.modified <= 0 || item.modified > now + 60_000L) {
            held++;
            return;
        }
        if (now - item.modified < QUIET_MS || copies.size() >= MAX_BATCH || item.size > MAX_BYTES - bytes) {
            deferred++;
            return;
        }
        String target = peer == null ? item.name : revision(item);
        if (peer != null && (!eligible(target) || !used.add(normalize(target)))) {
            held++;
            return;
        }
        copies.add(new Copy(item, target));
        bytes += item.size;
    }

    /** Only record successful writes. A temporary provider error must never lose pending work. */
    void completed(Copy copy, Item created) {
        if (copy.source.android == created.android || !copy.target.equals(created.name)
                || copy.source.size != created.size) throw new IllegalArgumentException("Unexpected sync output");
        next.put(copy.source.key, copy.source.stamp);
        next.put(created.key, created.stamp); // also prevents copying a new revision back
    }

    static boolean eligible(String name) {
        if (!GuestFolder.valid(name) || name.startsWith(".") || name.endsWith("~")) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return !(lower.endsWith(".part") || lower.endsWith(".tmp") || lower.endsWith(".download")
                || lower.endsWith(".crdownload") || lower.endsWith(".partial"));
    }

    private static String revision(Item source) {
        int dot = source.name.lastIndexOf('.');
        if (dot < 1) dot = source.name.length();
        return source.name.substring(0, dot) + (source.android ? " (Android " : " (iOS ")
                + digest(source.key + source.stamp).substring(0, 10) + ")" + source.name.substring(dot);
    }

    private static String normalize(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder(64);
            for (byte b : bytes) key.append(Character.forDigit((b & 255) >> 4, 16))
                    .append(Character.forDigit(b & 15, 16));
            return key.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
