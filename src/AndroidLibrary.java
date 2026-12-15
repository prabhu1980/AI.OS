// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Read-only local document tree. Guest requests contain page-scoped handles, never paths. */
final class AndroidLibrary {
    private static final int PICK = 0x414d, READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final String TREE = "tree";
    private static final int PAGE = 8; // Reserve room for up, refresh, previous and next.
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS};
    private static volatile AndroidLibrary active;
    private final MainActivity owner;
    private final Uri tree;
    private final CancellationSignal cancel = new CancellationSignal();
    private volatile Map<String, Entry> page = Collections.emptyMap();
    private AlertDialog dialog;
    private boolean busy;

    private AndroidLibrary(MainActivity a, Uri tree) {
        owner = a;
        this.tree = tree;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("aios-read-library", Context.MODE_PRIVATE);
    }

    static boolean uses(Context c, Uri tree) {
        return tree != null && tree.toString().equals(prefs(c).getString(TREE, null));
    }

    private static String root(Uri tree) {
        // Requires a local ExternalStorageProvider tree below a volume.
        for (String part : FolderSync.label(tree).split("/"))
            if (!safeName(part)) throw new IllegalArgumentException();
        String id = DocumentsContract.getTreeDocumentId(tree);
        if (!id.substring(0, id.indexOf(':')).matches("[A-Za-z0-9_-]{1,80}")
                || !tree.equals(DocumentsContract.buildTreeDocumentUri(tree.getAuthority(), id)))
            throw new IllegalArgumentException();
        return id;
    }

    private static boolean writableGrant(Context c, Uri tree) {
        for (UriPermission permission : c.getContentResolver().getPersistedUriPermissions())
            if (tree.equals(permission.getUri()) && permission.isWritePermission()) return true;
        return false;
    }

    static View control(Activity a, boolean dark) {
        int blue = dark ? 0xffa7c5ff : 0xff2856d6;
        int unit = Math.round(16 * a.getResources().getDisplayMetrics().density);
        Button button = new Button(a) {
            private final SharedPreferences.OnSharedPreferenceChangeListener changed = (p, k) -> refresh();
            private void refresh() {
                String selected = prefs(a).getString(TREE, null);
                setText(selected == null ? "Choose a folder to browse in iOS"
                        : "Disconnect read-only folder\n" + FolderSync.label(Uri.parse(selected)));
            }
            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                prefs(a).registerOnSharedPreferenceChangeListener(changed);
                refresh();
            }
            @Override protected void onDetachedFromWindow() {
                prefs(a).unregisterOnSharedPreferenceChangeListener(changed);
                super.onDetachedFromWindow();
            }
        };
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(blue);
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(dark ? 0xff202f4b : 0xffe6edff);
        shape.setCornerRadius(unit);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x222856d6), shape, null));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(4, blue, unit * 5 / 4), null, null, null);
        button.setCompoundDrawablePadding(unit / 2);
        button.setMinHeight(unit * 3);
        button.setPadding(unit, unit / 2, unit, unit / 2);
        button.setOnClickListener(v -> {
            String selected = prefs(a).getString(TREE, null);
            if (selected != null) { disconnect(a, Uri.parse(selected)); return; }
            try {
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        .addFlags(READ | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), PICK);
            } catch (RuntimeException unavailable) {
                Toast.makeText(a, "Android’s folder picker is unavailable.", Toast.LENGTH_SHORT).show();
            }
        });
        return button;
    }

    static boolean picked(Activity a, int request, int result, Intent data) {
        if (request != PICK) return false;
        if (result != Activity.RESULT_OK || data == null || a.isFinishing() || a.isDestroyed()) return true;
        Uri selected = data.getData();
        try {
            root(selected);
            if ((data.getFlags() & READ) == 0 || writableGrant(a, selected)) throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            Toast.makeText(a, "Choose a local folder separate from two-way sync.", Toast.LENGTH_LONG).show();
            return true;
        }
        AlertDialog prompt = new AlertDialog.Builder(a).setTitle("Browse this folder in iOS?")
                .setMessage(FolderSync.label(selected) + "\n\nAIOS Link can list file and subfolder names here. "
                        + "Each file copy needs your approval. Browsing gives read-only access until you disconnect.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Connect", (d, w) -> {
                    if (prefs(a).contains(TREE)) return;
                    try {
                        if (writableGrant(a, selected)) throw new SecurityException();
                        a.getContentResolver().takePersistableUriPermission(selected, READ);
                        prefs(a).edit().putString(TREE, selected.toString()).apply();
                    } catch (RuntimeException lost) {
                        Toast.makeText(a, "Choose the local folder again to allow access.", Toast.LENGTH_LONG).show();
                    }
                }).show();
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
        return true;
    }

    private static void disconnect(Context c, Uri selected) {
        if (active != null) pause(active.owner);
        prefs(c).edit().remove(TREE).apply();
        try {
            // Android shares URI grants by app. Never revoke the two-way sync grant.
            if (!writableGrant(c, selected)) c.getContentResolver().releasePersistableUriPermission(selected, READ);
        } catch (RuntimeException revoked) { /* No active selection remains. */ }
        Context app = c.getApplicationContext();
        FolderSync.IO.execute(() -> {
            try { publish(app, "Folder disconnected."); }
            catch (IOException | RuntimeException unavailable) { /* Link may not be installed. */ }
        });
    }

    static void request(MainActivity a, String target) {
        if (Looper.myLooper() != Looper.getMainLooper() || target == null
                || (!target.isEmpty() && !target.matches("[0-9a-f]{32}"))
                || !a.hasWindowFocus() || !visible(a) || Device.current(a) != Device.PHONE) return;
        String selected = prefs(a).getString(TREE, null);
        Uri tree = selected == null ? null : Uri.parse(selected);
        AndroidLibrary session = active;
        if (session != null && (a != session.owner || !java.util.Objects.equals(session.tree, tree))) {
            pause(session.owner);
            session = null;
        }
        if (session == null) session = active = new AndroidLibrary(a, tree);
        if (session.busy || session.dialog != null) return;
        Entry chosen = session.page.get(target);
        if (chosen != null && chosen.file) session.confirm(chosen);
        else session.load(chosen, target.isEmpty());
    }

    static void pause(MainActivity a) {
        AndroidLibrary session = active;
        if (session == null || session.owner != a) return;
        active = null;
        session.page = Collections.emptyMap();
        session.cancel.cancel();
        if (session.dialog != null) session.dialog.dismiss();
    }

    private static boolean visible(Activity a) {
        KeyguardManager lock = a.getSystemService(KeyguardManager.class);
        PowerManager power = a.getSystemService(PowerManager.class);
        return !a.isFinishing() && !a.isDestroyed() && !a.isInPictureInPictureMode()
                && lock != null && !lock.isKeyguardLocked() && power != null && power.isInteractive();
    }

    private void load(Entry item, boolean first) {
        busy = true;
        FolderSync.IO.execute(() -> {
            if (active != this) return;
            Map<String, Entry> entries = new LinkedHashMap<>();
            String status;
            try {
                if (tree == null) status = "Choose a read-only Android folder in AIOS → Files.";
                else if (!first && item == null) status = "Page expired. Reopen the Android folder.";
                else if (item != null && item.file) {
                    copy(item);
                    entries.putAll(page);
                    status = "Copied to Files → On My iPhone → AIOS.";
                } else {
                    String directory = first ? root(tree) : item.id;
                    int offset = first ? 0 : item.offset;
                    list(directory, offset, entries);
                    String name = directory.substring(Math.max(directory.lastIndexOf('/'), directory.indexOf(':')) + 1);
                    if (name.codePointCount(0, name.length()) > 36)
                        name = name.substring(0, name.offsetByCodePoints(0, 36)) + "…";
                    status = name + " · Page " + (offset / PAGE + 1);
                }
            } catch (IOException | RuntimeException unavailable) {
                entries.clear();
                if (item != null && item.file) {
                    entries.putAll(page);
                    status = "Copy failed. Check Files, available space and duplicate names.";
                } else status = "Folder unavailable. Check access in AIOS → Files.";
            }
            reply(status, entries);
        });
    }

    private void reply(String status, Map<String, Entry> entries) {
        try {
            if (active != this) return;
            StringBuilder reply = new StringBuilder(status);
            for (Map.Entry<String, Entry> row : entries.entrySet()) {
                Entry entry = row.getValue();
                reply.append(entry.file ? "\nf\t" : "\nd\t").append(row.getKey()).append('\t').append(entry.label);
            }
            cancel.throwIfCanceled();
            publish(owner, reply.toString());
            if (active == this) page = entries;
        } catch (IOException | RuntimeException unavailable) {
            page = Collections.emptyMap();
        } finally {
            owner.runOnUiThread(() -> busy = false);
        }
    }

    private static void publish(Context context, String text) throws IOException {
        Path home = Device.PHONE.home(context).toPath();
        GuestMailbox.library(home, GuestMailbox.documents(home), text);
    }

    private void list(String directory, int offset, Map<String, Entry> entries) throws IOException {
        String base = root(tree);
        if (!directory.equals(base) && !directory.startsWith(base + "/")) throw new IOException();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, directory);
        ContentResolver resolver = owner.getContentResolver();
        try (Cursor cursor = resolver.query(children, COLUMNS, null, null, null, cancel)) {
            if (cursor == null) throw new IOException();
            rows(cursor, base, directory, offset, entries, cancel::throwIfCanceled);
        }
    }

    private static void rows(Cursor cursor, String base, String directory, int offset,
                             Map<String, Entry> entries, Runnable check) {
        if (!directory.equals(base)) {
            add(entries, false, directory.substring(0, directory.lastIndexOf('/')), 0, "Up one folder");
        }
        add(entries, false, directory, offset, "Refresh");
        if (offset > 0) add(entries, false, directory, offset - PAGE, "Previous page");
        int count = cursor.getCount(), end = (int) Math.min(offset + (long) PAGE, count);
        for (int row = offset; row < end; row++) {
            check.run();
            if (!cursor.moveToPosition(row)) break;
            String id = cursor.getString(0), label = cursor.getString(1);
            // Only the system's local provider uses this exact volume:path/name format.
            if (!safeName(label) || !(directory + "/" + label).equals(id)
                    || (cursor.getInt(3) & Document.FLAG_VIRTUAL_DOCUMENT) != 0) continue;
            add(entries, !Document.MIME_TYPE_DIR.equals(cursor.getString(2)), id, 0, label);
        }
        if (end < count) add(entries, false, directory, end, "Next page");
    }

    private static boolean safeName(String name) {
        if (name == null || name.length() > 255 || !GuestFolder.valid(name)
                || !StandardCharsets.UTF_8.newEncoder().canEncode(name)) return false;
        for (int i = 0; i < name.length(); ++i) {
            char c = name.charAt(i);
            if (Character.isISOControl(c) || c == 0x2028 || c == 0x2029) return false;
        }
        return true;
    }

    private static final class Entry {
        final boolean file;
        final String id, label;
        final int offset;
        Entry(boolean file, String id, int offset, String label) {
            this.file = file;
            this.id = id;
            this.offset = offset;
            this.label = label;
        }
    }

    private static void add(Map<String, Entry> entries, boolean file, String id, int offset, String label) {
        entries.put(UUID.randomUUID().toString().replace("-", ""), new Entry(file, id, offset, label));
    }

    private void confirm(Entry item) {
        String sync = FolderSync.enabled(owner) ? "\n\nTwo-way sync may also copy it to your Android sync folder." : "";
        String source = item.id.substring(item.id.indexOf(':') + 1);
        AlertDialog prompt = new AlertDialog.Builder(owner).setTitle("Copy this file to iOS?")
                .setMessage(source + "\n\nFiles → On My iPhone → AIOS\nUp to 512 MiB. Existing files stay unchanged." + sync)
                .setPositiveButton("Copy", null).setNegativeButton(android.R.string.cancel, null).create();
        prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog = prompt;
        prompt.setOnDismissListener(d -> {
            // Cancel, Back and outside taps all release Link's pending request.
            if (dialog != prompt || active != this) return;
            dialog = null;
            busy = true;
            FolderSync.IO.execute(() -> reply("Copy cancelled.", page));
        });
        try { prompt.show(); }
        catch (WindowManager.BadTokenException stopped) { dialog = null; return; }
        Button copy = prompt.getButton(AlertDialog.BUTTON_POSITIVE);
        copy.setFilterTouchesWhenObscured(true);
        copy.setOnClickListener(v -> {
            if (active != this || dialog != prompt || !v.hasWindowFocus() || !visible(owner)) return;
            dialog = null;
            prompt.dismiss();
            load(item, false);
        });
    }

    private void copy(Entry item) throws IOException {
        if (!uses(owner, tree) || !item.id.startsWith(root(tree) + "/")
                || !item.id.endsWith("/" + item.label) || !safeName(item.label)) throw new IOException();
        cancel.throwIfCanceled();
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, item.id);
        File home = Device.PHONE.home(owner).getCanonicalFile();
        File folder = GuestFolder.locate(new File(home, "root"));
        try (InputStream source = owner.getContentResolver().openInputStream(uri)) {
            if (source == null) throw new IOException();
            GuestFolder.put(folder, item.label, new FilterInputStream(source) {
                @Override public int read(byte[] bytes, int start, int count) throws IOException {
                    cancel.throwIfCanceled();
                    return super.read(bytes, start, count);
                }
            });
        }
    }
}
