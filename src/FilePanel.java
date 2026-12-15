// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** Shared documents use Android's temporary URI grants. Never request blanket storage access. */
final class FilePanel {
    private static final int PICK = 0x4101, EXPORT = 0x4102, TREE = 0x4103, MAX_PICK = 32;
    private static final int BLUE = 0xff2856d6;
    private static final String SETUP =
            "Start iOS and open Files. Create a folder in On My iPhone, then refresh here.";
    private static final ExecutorService IO = FolderSync.IO;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Transfer last;

    private final Activity activity;
    private final Context app;
    private final int ink, muted, accent, card;
    private final LinearLayout panel, documents;
    private final Button choose, copy, cancel, refresh, sync;
    private final TextView status, contents, syncInfo;
    private final ArrayList<Uri> pending = new ArrayList<>();
    private String exportName;
    private Transfer job;
    private boolean ready, loaded, loading;
    private int generation;

    FilePanel(Activity activity, boolean dark) {
        this.activity = activity;
        app = activity.getApplicationContext();
        ink = dark ? 0xfff6f8ff : 0xff161e30;
        muted = dark ? 0xffb9c4d9 : 0xff495772;
        accent = dark ? 0xffa7c5ff : BLUE;
        card = dark ? 0xff171c28 : Color.WHITE;
        panel = column();
        LinearLayout automatic = section();
        sync = button(automatic, "Set up folder sync", false, v -> configure());
        sync.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(1, accent, dp(22)), null, null, null);
        sync.setCompoundDrawablePadding(dp(8));
        syncInfo = label(automatic, "", false);
        LinearLayout incoming = section();
        heading(incoming, "Android to iOS", 3);
        label(incoming, "Up to 32 files · 512 MiB each", false);
        status = label(incoming, "", false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        choose = button(incoming, "Choose Android files", true, v -> pick());
        copy = button(incoming, "Copy to iOS", true, v -> start(null));
        cancel = button(incoming, "Cancel", false, v -> cancel());
        LinearLayout outgoing = section();
        heading(outgoing, "iOS to Android", 4);
        label(outgoing, "Files → On My iPhone → AIOS", false);
        contents = label(outgoing, "Checking the AIOS folder…", false);
        contents.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        refresh = button(outgoing, "Refresh folder", false, v -> {
            if (FolderSync.enabled(app)) FolderSync.request();
            reload();
        });
        documents = column();
        outgoing.addView(documents);
        bind();
    }

    View view() {
        FolderSync.observe(this);
        if (!loaded) reload();
        return panel;
    }

    private void heading(LinearLayout box, String title, int icon) {
        TextView heading = label(box, title, true);
        heading.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(icon, accent, dp(21)), null, null, null);
        heading.setCompoundDrawablePadding(dp(8));
    }

    void syncStatus(String summary, boolean received) {
        if (activity.isDestroyed() || activity.isFinishing()) return;
        boolean enabled = FolderSync.enabled(app);
        sync.setText(enabled ? "Disconnect folder" : "Set up folder sync");
        syncInfo.setText(enabled ? "Sync on · " + FolderSync.current(app) +
                (summary.isEmpty() ? "" : "\n" + summary)
                : summary.isEmpty() ? "Choose an empty Android folder or one named AIOS." : summary);
        if (received && !busy()) reload();
    }

    private void configure() {
        if (FolderSync.enabled(app)) {
            FolderSync.disable(app);
            return;
        }
        launch(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), TREE);
    }

    private void confirmSync(Uri selection) {
        String path;
        try {
            path = FolderSync.label(selection);
        } catch (IllegalArgumentException invalid) {
            syncInfo.setText("Select a local Android folder, separate from your other files.");
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Turn on two-way sync?")
                .setMessage("Android → " + path + "\nFiles → On My iPhone → AIOS\n\n"
                        + "While AIOS is open, files in these two folders copy both ways, including existing files. "
                        + "Only use dedicated folders. Subfolders and hidden files stay private.\n\n"
                        + "Edits create new versions. Existing names stay separate. Deletions stay local. "
                        + "Disconnect at any time to stop syncing and release access.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Enable sync", (dialog, which) -> {
                    try { FolderSync.enable(app, selection); }
                    catch (RuntimeException lost) { syncInfo.setText("Choose the folder again and allow access."); }
                }).show();
    }

    void save(Bundle out) {
        out.putParcelableArrayList("files.review", new ArrayList<>(pending));
        out.putString("files.export", exportName);
        if (job != null) out.putLong("files.job", job.id);
    }

    @SuppressWarnings("deprecation")
    void restore(Bundle state) {
        if (state == null || !pending.isEmpty() || busy()) return;
        exportName = state.getString("files.export");
        ArrayList<Uri> selected = state.getParcelableArrayList("files.review");
        if (selected != null) pending.addAll(selected);
        if (state.containsKey("files.job")) {
            if (last != null && last.id == state.getLong("files.job")) attach(last);
            else message("Check the destination for completed files. No transfer was restarted.");
        }
        bind();
    }

    void pick() {
        if (busy()) return;
        launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK);
    }

    private void export(String name) {
        if (busy()) return;
        exportName = name;
        int dot = name.lastIndexOf('.');
        String type = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                name.substring(dot + 1).toLowerCase(Locale.ROOT));
        launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(type == null ? "application/octet-stream" : type)
                .putExtra(Intent.EXTRA_TITLE, name), EXPORT);
    }

    private void launch(Intent intent, int code) {
        try {
            activity.startActivityForResult(intent, code);
        } catch (RuntimeException unavailable) {
            exportName = null;
            message("Android’s file picker is unavailable. Enable a document provider and try again.");
        }
    }

    boolean picked(int request, int result, Intent data) {
        if (request == TREE) {
            if (result == Activity.RESULT_OK && data != null) confirmSync(data.getData());
            return true;
        }
        if (request != PICK && request != EXPORT) return false;
        if (result != Activity.RESULT_OK || data == null) {
            exportName = null;
            message("File selection cancelled.");
        } else if (request == PICK) {
            review(data, false);
        } else {
            Uri destination = data.getData();
            if (exportName != null && pending.isEmpty()
                    && granted(destination, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
                start(destination);
            else message("Choose the file again and grant write access to its destination.");
            exportName = null;
        }
        return true;
    }

    void accept(Intent share) {
        if (share == null || !(Intent.ACTION_SEND.equals(share.getAction())
                || Intent.ACTION_SEND_MULTIPLE.equals(share.getAction()))) return;
        review(share, true);
    }

    // Parse the URI envelopes only. Even file names are queried after confirmation.
    @SuppressWarnings("deprecation")
    private void review(Intent intent, boolean shared) {
        if (busy() || !pending.isEmpty()) {
            message("Finish the current selection, then share again.");
            return;
        }
        LinkedHashSet<Uri> uris = new LinkedHashSet<>();
        try {
            if (!shared && intent.getData() != null) uris.add(intent.getData());
            ClipData clips = intent.getClipData();
            if (clips != null) {
                for (int i = 0; i < clips.getItemCount() && uris.size() <= MAX_PICK; i++) {
                    Uri uri = clips.getItemAt(i).getUri();
                    if (uri != null) uris.add(uri);
                }
            }
            if (shared && intent.hasExtra(Intent.EXTRA_STREAM)) {
                Object streams = intent.getExtras().get(Intent.EXTRA_STREAM);
                if (streams instanceof Uri) uris.add((Uri) streams);
                else if (streams instanceof ArrayList<?>) {
                    for (Object item : (ArrayList<?>) streams) {
                        if (!(item instanceof Uri)) throw new IllegalArgumentException();
                        uris.add((Uri) item);
                        if (uris.size() > MAX_PICK) break;
                    }
                }
            }
            if (uris.size() > MAX_PICK) {
                message("Choose up to 32 files at a time.");
                return;
            }
            if (uris.isEmpty()) throw new IllegalArgumentException();
            for (Uri uri : uris)
                if (!granted(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)) throw new SecurityException();
        } catch (RuntimeException invalid) {
            message("No readable documents. Choose files with the Android picker instead.");
            return;
        }
        pending.addAll(uris);
        job = null;
        message("");
        bind();
    }

    private boolean granted(Uri uri, int grant) {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null)
            return false;
        String authority = uri.getAuthority();
        authority = authority.substring(authority.lastIndexOf('@') + 1);
        return !authority.equals(activity.getPackageName())
                && !authority.startsWith(activity.getPackageName() + ".")
                && uri.toString().length() <= 4096
                && app.checkUriPermission(uri, Process.myPid(), Process.myUid(), grant)
                        == PackageManager.PERMISSION_GRANTED;
    }

    private static File locate(Context context) throws IOException {
        return GuestFolder.locate(new File(context.getFilesDir().getCanonicalFile(), "root"));
    }

    private void reload() {
        int request = ++generation;
        loaded = true;
        loading = true;
        ready = false;
        contents.setText("Checking the AIOS folder…");
        documents.removeAllViews();
        bind();
        IO.execute(() -> {
            File[] files;
            try { files = GuestFolder.list(locate(app)); }
            catch (IOException | RuntimeException unavailable) { files = null; }
            final File[] result = files;
            MAIN.post(() -> {
                if (request != generation || activity.isDestroyed()) return;
                loading = false;
                ready = result != null;
                contents.setText(!ready ? SETUP : result.length == 0 ? "The AIOS folder is empty."
                        : count(result.length) + " in AIOS");
                if (ready) showPage(result, 0);
                bind();
            });
        });
    }

    private void showPage(File[] items, int first) {
        int end = Math.min(first + 20, items.length);
        for (int i = first; i < end; i++) {
            String name = items[i].getName();
            Button row = button(documents, name, false, v -> export(name));
            row.setContentDescription("Save " + name + " on Android");
        }
        if (end < items.length) button(documents, "Show more files", false, v -> {
            documents.removeView(v);
            showPage(items, end);
        });
    }

    private static String count(int n) { return n + (n == 1 ? " file" : " files"); }

    private boolean busy() { return job != null && !job.finished; }

    private void bind() {
        boolean review = !pending.isEmpty();
        choose.setVisibility(!busy() && !review ? View.VISIBLE : View.GONE);
        copy.setVisibility(review && ready && !busy() ? View.VISIBLE : View.GONE);
        copy.setText("Copy " + count(pending.size()) + " to iOS");
        cancel.setVisibility(review || busy() ? View.VISIBLE : View.GONE);
        cancel.setEnabled(!busy() || !job.cancel);
        refresh.setEnabled(!busy() && !loading);
        documents.setVisibility(busy() || review ? View.GONE : View.VISIBLE);
        if (review) message(count(pending.size()) + " selected. "
                + (ready ? "Copy into On My iPhone → AIOS?" : "Refresh when iOS storage is ready."));
        status.setVisibility(status.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private void message(String value) {
        status.setText(value);
        status.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void cancel() {
        if (busy()) {
            job.cancel = true;
            message("Stopping the transfer…");
        } else {
            pending.clear();
            message("Selection cleared.");
        }
        bind();
    }

    private void start(Uri destination) {
        if (busy() || (destination == null && pending.isEmpty())) return;
        if (last != null && !last.finished) {
            message("Another transfer is in progress. Try again when it finishes.");
            return;
        }
        last = new Transfer(app, new ArrayList<>(pending), exportName, destination);
        pending.clear();
        attach(last);
        IO.execute(last);
    }

    private void attach(Transfer transfer) {
        job = transfer;
        transfer.owner = new WeakReference<>(this);
        message(job.report);
        bind();
    }

    /** A rotation reattaches to this operation. No URI or transfer history is retained on disk. */
    private static final class Transfer implements Runnable {
        final long id = System.nanoTime();
        final Context context;
        final ArrayList<Uri> sources;
        String name;
        Uri destination;
        WeakReference<FilePanel> owner;
        volatile boolean cancel;
        boolean finished;
        String report = "Preparing transfer…";

        Transfer(Context context, ArrayList<Uri> sources, String name, Uri destination) {
            this.context = context;
            this.sources = sources;
            this.name = name;
            this.destination = destination;
        }

        private void update(String text, boolean done) {
            MAIN.post(() -> {
                finished = done;
                report = text;
                FilePanel panel = owner.get();
                if (panel == null || panel.activity.isDestroyed() || panel.job != this) return;
                panel.message(cancel && !done ? "Stopping the transfer…" : text);
                if (done) panel.reload();
            });
        }

        @Override public void run() {
            String outcome;
            try {
                File folder = locate(context);
                if (destination != null) outcome = saveAndroid(folder);
                else outcome = importFiles(folder);
            } catch (IOException | RuntimeException failure) {
                outcome = destination == null ? SETUP : "Export stopped. Check Android for a partial file.";
            } finally {
                sources.clear();
                name = null;
                destination = null;
            }
            update(outcome, true);
        }

        private InputStream cancellable(InputStream input) throws IOException {
            if (input == null) throw new IOException();
            return new FilterInputStream(input) {
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    if (cancel) throw new IOException();
                    return super.read(b, off, len);
                }
            };
        }

        private String saveAndroid(File folder) throws IOException {
            update("Saving on Android…", false);
            try (InputStream in = cancellable(GuestFolder.open(folder, name));
                 OutputStream out = context.getContentResolver().openOutputStream(destination, "wt")) {
                if (out == null) throw new IOException();
                GuestFolder.copyBounded(in, out, 512L << 20);
            }
            return "Saved on Android.";
        }

        private String importFiles(File folder) {
            int copied = 0;
            String error = "";
            ContentResolver resolver = context.getContentResolver();
            for (int i = 0; i < sources.size() && !cancel; i++) {
                update("Copying " + (i + 1) + " of " + sources.size() + "…", false);
                Uri uri = sources.get(i);
                try {
                    String label = displayName(resolver, uri, i);
                    if (cancel) break;
                    try (InputStream input = cancellable(resolver.openInputStream(uri))) {
                        GuestFolder.put(folder, label, input);
                        copied++;
                    }
                } catch (IOException | RuntimeException failure) {
                    if (error.isEmpty()) {
                        String reason = failure.getMessage();
                        error = reason != null && reason.startsWith("A file with that name exists")
                                ? "Rename duplicate files and retry."
                                : "Check names, access, available space and the 512 MiB limit.";
                    }
                }
            }
            return (cancel ? "Stopped. " : "") + copied + " of " + sources.size() + " copied to AIOS."
                    + (!cancel && !error.isEmpty() ? " " + error : "");
        }

        private static String displayName(ContentResolver resolver, Uri uri, int index) {
            try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String value = cursor.getString(0);
                    if (value != null && !value.trim().isEmpty()) return value;
                }
            }
            return "Shared-" + System.currentTimeMillis() + "-" + (index + 1);
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout section() {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(8), dp(16), dp(16));
        box.setBackground(round(card, 20));
        add(panel, box, panel.getChildCount() == 0 ? 0 : 12);
        return box;
    }

    private TextView label(LinearLayout box, String value, boolean heading) {
        TextView label = new TextView(activity);
        label.setText(value);
        label.setTextColor(heading ? ink : muted);
        label.setTextSize(heading ? 18 : 16);
        label.setLineSpacing(0, 1.12f);
        if (heading) {
            label.setTypeface(Typeface.DEFAULT_BOLD);
            if (android.os.Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        }
        add(box, label, 8);
        return label;
    }

    private Button button(LinearLayout box, String title, boolean primary, View.OnClickListener click) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(16);
        button.setTextColor(primary ? Color.WHITE : accent);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x18ffffff : 0x182856d6),
                round(primary ? BLUE : (accent & 0xffffff) | 0x12000000, 14), null));
        button.setOnClickListener(click);
        add(box, button, 8);
        return button;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(margin);
        parent.addView(child, p);
    }
}
