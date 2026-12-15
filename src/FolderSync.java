// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One local SAF folder, visible sessions only. Manual transfers share the serial file queue. */
final class FolderSync {
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Activity, Boolean> VISIBLE = new WeakHashMap<>();
    private static final String TREE = "folder", CHECKED = "checked";
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS};
    private static final Runnable CHECK = FolderSync::check;
    private static CancellationSignal active;
    private static WeakReference<FilePanel> panel = new WeakReference<>(null);
    private static String report = "";

    private FolderSync() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aios-folder-sync", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).contains(TREE); }

    static void resume(Activity a) {
        VISIBLE.put(a, true);
        if (enabled(a)) request();
    }

    static void pause(Activity a) {
        VISIBLE.remove(a);
        if (VISIBLE.isEmpty()) stop();
    }

    private static void stop() {
        MAIN.removeCallbacks(CHECK);
        if (active != null) active.cancel();
    }

    static void observe(FilePanel observer) {
        panel = new WeakReference<>(observer);
        observer.syncStatus(report, false);
    }

    private static void update(String value, boolean imported) {
        report = value;
        FilePanel target = panel.get();
        if (target != null) target.syncStatus(value, imported);
    }

    /** Local storage's tree IDs are volume:relative/path. Reject provider roots and cloud trees. */
    static String label(Uri tree) {
        if (tree == null || !"content".equals(tree.getScheme()) ||
                !"com.android.externalstorage.documents".equals(tree.getAuthority())
                || !DocumentsContract.isTreeUri(tree) || tree.getPathSegments().size() != 2)
            throw new IllegalArgumentException();
        String id = DocumentsContract.getTreeDocumentId(tree);
        int colon = id.indexOf(':');
        if (colon <= 0) throw new IllegalArgumentException();
        String path = id.substring(colon + 1);
        for (String part : path.split("/", -1))
            if (!GuestFolder.valid(part) || part.startsWith(".")) throw new IllegalArgumentException();
        return path;
    }

    static String current(Context c) {
        String value = prefs(c).getString(TREE, null);
        return value == null ? "" : label(Uri.parse(value));
    }

    static void enable(Context c, Uri tree) {
        if (enabled(c)) return;
        label(tree);
        c.getContentResolver().takePersistableUriPermission(tree, ACCESS);
        prefs(c).edit().clear().putString(TREE, tree.toString()).apply();
        update("Checking the selected folder…", false);
        request();
    }

    static void disable(Context c) {
        stop();
        String tree = prefs(c).getString(TREE, null);
        prefs(c).edit().clear().apply();
        if (tree != null) {
            try { c.getContentResolver().releasePersistableUriPermission(Uri.parse(tree), ACCESS); }
            catch (SecurityException alreadyRevoked) { /* Access is already gone. */ }
        }
        update("", false);
    }

    static void request() {
        MAIN.removeCallbacks(CHECK);
        MAIN.post(CHECK);
    }

    private static void check() {
        if (VISIBLE.isEmpty() || active != null) return;
        Context app = VISIBLE.keySet().iterator().next().getApplicationContext();
        String selected = prefs(app).getString(TREE, null);
        if (selected == null) return;
        CancellationSignal cancel = active = new CancellationSignal();
        IO.execute(() -> {
            Pass pass = new Pass(app, Uri.parse(selected), cancel);
            try { pass.sync(); }
            catch (SecurityException revoked) { pass.status = "Access lost. Disconnect and choose the folder again."; }
            catch (IOException | RuntimeException unavailable) {
                pass.status = "Folder unavailable. Check access and keep each folder under 512 entries.";
            }
            MAIN.post(() -> {
                active = null;
                if (cancel.isCanceled() || !selected.equals(prefs(app).getString(TREE, null))) {
                    if (!VISIBLE.isEmpty()) request();
                    return;
                }
                if (pass.reject) {
                    disable(app);
                    update(pass.status, false);
                    return;
                }
                if (pass.plan != null) {
                    SharedPreferences.Editor edit = prefs(app).edit().clear().putString(TREE, selected)
                            .putBoolean(CHECKED, true);
                    for (Map.Entry<String, String> e : pass.plan.next.entrySet())
                        edit.putString(e.getKey(), e.getValue());
                    edit.apply();
                }
                update(pass.status, pass.received > 0);
                if (!VISIBLE.isEmpty()) MAIN.postDelayed(CHECK, pass.again ? 4_000L : 20_000L);
            });
        });
    }

    private static final class Pass {
        final Context context;
        final ContentResolver resolver;
        final Uri tree;
        final CancellationSignal cancel;
        final String directory;
        FolderSyncPlan plan;
        String status;
        int sent, received;
        boolean again, reject;

        Pass(Context context, Uri tree, CancellationSignal cancel) {
            this.context = context;
            this.resolver = context.getContentResolver();
            this.tree = tree;
            this.cancel = cancel;
            this.directory = DocumentsContract.getTreeDocumentId(tree);
        }

        void sync() throws IOException {
            cancel.throwIfCanceled();
            String path = label(tree);
            List<FolderSyncPlan.Item> android = new ArrayList<>(), ios = new ArrayList<>();
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, directory);
            try (Cursor cursor = query(children)) {
                if (!prefs(context).getBoolean(CHECKED, false) && cursor.getCount() > 0
                        && !path.substring(path.lastIndexOf('/') + 1).equalsIgnoreCase("AIOS")) {
                    reject = true;
                    status = "Use an empty folder or an existing folder named AIOS.";
                    return;
                }
                if (cursor.getCount() > FolderSyncPlan.MAX_ENTRIES) throw new IOException();
                while (cursor.moveToNext()) {
                    cancel.throwIfCanceled();
                    String name = cursor.getString(1);
                    if (!FolderSyncPlan.eligible(name) || Document.MIME_TYPE_DIR.equals(cursor.getString(2))
                            || (cursor.getInt(5) & Document.FLAG_VIRTUAL_DOCUMENT) != 0) continue;
                    android.add(item(cursor, name));
                }
            }
            File folder;
            try {
                folder = GuestFolder.locate(new File(context.getFilesDir().getCanonicalFile(), "root"));
            } catch (IOException missing) {
                status = "Open Files in iOS and create a folder in On My iPhone.";
                return;
            }
            for (File file : GuestFolder.list(folder, FolderSyncPlan.MAX_ENTRIES)) {
                cancel.throwIfCanceled();
                if (FolderSyncPlan.eligible(file.getName())) ios.add(item(file));
            }
            Map<String, String> previous = new HashMap<>();
            for (Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
                String key = entry.getKey();
                if (key.startsWith("a-") || key.startsWith("i-")) previous.put(key, (String) entry.getValue());
            }
            plan = new FolderSyncPlan(android, ios, previous, System.currentTimeMillis());
            int failed = 0;
            for (FolderSyncPlan.Copy copy : plan.copies) {
                cancel.throwIfCanceled();
                try {
                    FolderSyncPlan.Item created = copy.source.android ? toGuest(folder, copy) : toAndroid(folder, copy);
                    plan.completed(copy, created);
                    if (copy.source.android) received++; else sent++;
                } catch (IOException | IllegalArgumentException changed) {
                    failed++;
                }
            }
            again = plan.deferred > 0;
            status = sent + received == 0 ? "No new copies" : received + " to iOS · " + sent + " to Android";
            if (again) status += " · More pending";
            if (plan.held > 0) status += " · " + plan.held + " kept separate";
            if (failed > 0) status += " · " + failed + " failed. Check space and file access.";
        }

        private Cursor query(Uri uri) throws IOException {
            Cursor cursor = resolver.query(uri, COLUMNS, null, null, null, cancel);
            if (cursor == null) throw new IOException();
            return cursor;
        }

        private Uri document(String name) {
            return DocumentsContract.buildDocumentUriUsingTree(tree, directory + "/" + name);
        }

        private FolderSyncPlan.Item item(Cursor cursor, String name) throws IOException {
            if (!name.equals(cursor.getString(1)) || !(directory + "/" + name).equals(cursor.getString(0)))
                throw new IOException();
            return new FolderSyncPlan.Item(true, name, cursor.isNull(3) ? -1 : cursor.getLong(3), cursor.getLong(4));
        }

        private FolderSyncPlan.Item item(String name) throws IOException {
            try (Cursor cursor = query(document(name))) {
                if (!cursor.moveToFirst()) throw new IOException();
                return item(cursor, name);
            }
        }

        private FolderSyncPlan.Item item(File file) throws IOException {
            BasicFileAttributes a = GuestFolder.attributes(file);
            return new FolderSyncPlan.Item(false, file.getName(), a.size(), a.lastModifiedTime().toMillis());
        }

        private FolderSyncPlan.Item toGuest(File folder, FolderSyncPlan.Copy copy) throws IOException {
            try (InputStream stream = guarded(resolver.openInputStream(document(copy.source.name)), folder, copy.source)) {
                return item(GuestFolder.put(folder, copy.target, stream));
            }
        }

        private FolderSyncPlan.Item toAndroid(File folder, FolderSyncPlan.Copy copy) throws IOException {
            // Only a random staging document we just created can be removed on failure.
            String temporary = ".aios-" + UUID.randomUUID() + ".part";
            Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, directory);
            Uri staging = DocumentsContract.createDocument(resolver, root, "application/octet-stream", temporary);
            if (!document(temporary).equals(staging)) throw new IOException();
            boolean committed = false;
            try {
                try (InputStream in = guarded(GuestFolder.open(folder, copy.source.name), folder, copy.source);
                     OutputStream out = resolver.openOutputStream(staging, "w")) {
                    if (out == null) throw new IOException();
                    GuestFolder.copyBounded(in, out, FolderSyncPlan.MAX_BYTES);
                }
                cancel.throwIfCanceled();
                Uri result = DocumentsContract.renameDocument(resolver, staging, copy.target);
                if (!document(copy.target).equals(result)) throw new IOException();
                committed = true;
                return item(copy.target);
            } finally {
                if (!committed) {
                    try { DocumentsContract.deleteDocument(resolver, staging); }
                    catch (IOException | RuntimeException gone) { /* Never remove any other document. */ }
                }
            }
        }

        private InputStream guarded(InputStream source, File folder, FolderSyncPlan.Item initial) throws IOException {
            if (source == null) throw new IOException();
            return new FilterInputStream(source) {
                long remaining = initial.size;
                @Override public int read(byte[] bytes, int start, int length) throws IOException {
                    cancel.throwIfCanceled();
                    int n = super.read(bytes, start, (int) Math.min(length, remaining + 1));
                    if (n > remaining) throw new IOException();
                    if (n < 0) {
                        FolderSyncPlan.Item current = initial.android ? item(initial.name) :
                                item(new File(folder, initial.name));
                        if (remaining != 0 || !current.stamp.equals(initial.stamp)) throw new IOException();
                    } else remaining -= n;
                    return n;
                }
            };
        }
    }
}
