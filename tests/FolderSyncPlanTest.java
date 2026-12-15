// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import dev.aios.mobile.FolderSyncPlan.Copy;
import dev.aios.mobile.FolderSyncPlan.Item;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class FolderSyncPlanTest {
    private static final long NOW = 1_000_000;

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    private static Item file(boolean android, String name) {
        return new Item(android, name, 100, NOW - 8000);
    }

    private static FolderSyncPlan plan(Map<String, String> history, Item... files) {
        List<Item> android = new ArrayList<>(), ios = new ArrayList<>();
        for (Item item : files) (item.android ? android : ios).add(item);
        return new FolderSyncPlan(android, ios, history, NOW);
    }

    public static void main(String[] args) {
        Map<String, String> empty = Collections.emptyMap();
        Item a = file(true, "readme.txt"), i = file(false, "要点.pdf");
        FolderSyncPlan initial = plan(empty, a, i);
        check(initial.copies.size() == 2, "Copy from both systems");
        check(initial.next.isEmpty(), "Failed writes cannot be acknowledged");
        for (Copy operation : initial.copies) {
            check(operation.target.equals(operation.source.name), "New files retain names");
            initial.completed(operation, file(!operation.source.android, operation.target));
        }
        Item iCopy = file(true, i.name), aCopy = file(false, a.name);
        FolderSyncPlan stable = plan(initial.next, a, i, iCopy, aCopy);
        check(stable.copies.isEmpty() && stable.next.equals(initial.next), "No repeated sync");
        check(plan(stable.next, a, i).copies.isEmpty(), "No delete propagation or resurrection");
        check(!stable.next.toString().contains("readme"), "No raw names in index");

        Item changed = new Item(true, a.name, 101, NOW - 5000);
        FolderSyncPlan revision = plan(stable.next, changed, aCopy);
        check(revision.copies.size() == 1, "An edit creates one revision");
        Copy copy = revision.copies.get(0);
        check(!copy.target.equals(changed.name) && copy.target.endsWith(".txt"), "Never replace the original");
        Item created = new Item(false, copy.target, changed.size, NOW);
        revision.completed(copy, created);
        check(plan(revision.next, changed, aCopy, created).copies.isEmpty(), "No echo of the revision");
        check(plan(stable.next, changed, aCopy, created).copies.isEmpty(), "No duplicate version");
        Item changedIos = new Item(false, a.name, 100, NOW - 5000);
        check(plan(stable.next, changed, changedIos).copies.size() == 2, "Simultaneous edits");
        check(plan(empty, a, changedIos).copies.isEmpty(), "Keep initial same-name files separate");
        check(plan(empty, a, file(true, "README.TXT")).copies.isEmpty(), "Ambiguous case");
        check(plan(empty, file(true, "café"), file(false, "cafe\u0301")).copies.isEmpty(), "Canonical names");
        FolderSyncPlan unsettled = plan(empty, new Item(true, "pending", 28, NOW - 1000));
        check(unsettled.copies.isEmpty() && unsettled.deferred == 1, "Wait for recent files");
        check(plan(empty, new Item(false, "huge", FolderSyncPlan.MAX_BYTES + 1, 100),
                new Item(true, "unknown", -1, 200)).copies.isEmpty(), "Skip oversized and unknown sizes");
        for (String privateName : Arrays.asList(".secret", ".aios-id.part", "x.tmp", "y.Download",
                "path\\name", "../x", "x~", "/a", "a\u202etxt")) {
            check(!FolderSyncPlan.eligible(privateName), "Skip hidden, unsafe and incomplete files");
        }

        Item[] many = new Item[FolderSyncPlan.MAX_BATCH + 2];
        for (int n = 0; n < many.length; n++) many[n] = file(true, "item-" + n);
        FolderSyncPlan limited = plan(empty, many);
        check(limited.copies.size() == FolderSyncPlan.MAX_BATCH && limited.deferred == 2, "File budget");
        check(plan(empty, new Item(false, "a", FolderSyncPlan.MAX_BYTES, 100), i)
                .copies.size() == 1, "Byte budget");
        boolean rejected = false;
        try {
            new FolderSyncPlan(Collections.nCopies(FolderSyncPlan.MAX_ENTRIES + 1, a),
                    Collections.emptyList(), empty, NOW);
        } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "Bound directory size");
        System.out.println("FolderSyncPlanTest passed");
    }
}
