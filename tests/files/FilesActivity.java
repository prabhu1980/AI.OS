// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

// Only the guest runtime is simulated. Android's picker, grants and AIOS handlers are real.
class MainActivity extends Activity {}
enum Device {
    PHONE;
    static Device current(Context context) { return PHONE; }
    File home(Context context) { return context.getFilesDir(); }
}

public final class FilesActivity extends MainActivity {
    private FilePanel panel;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            File group = new File(getFilesDir(), "root/private/var/mobile/Containers/Shared/AppGroup/"
                    + "11111111-2222-3333-4444-555555555555");
            Files.createDirectories(group.toPath().resolve("File Provider Storage"));
            Files.write(group.toPath().resolve(".com.apple.mobile_container_manager.metadata.plist"),
                    "<plist><string>group.com.apple.FileProvider.LocalStorage</string></plist>"
                            .getBytes(StandardCharsets.UTF_8));
            Path link = getFilesDir().toPath().resolve(GuestMailbox.APPS)
                    .resolve("22222222-3333-4444-5555-666666666666");
            Files.createDirectories(link.resolve("Documents"));
            Files.write(link.resolve(GuestMailbox.META),
                    "<plist><string>dev.aios.link</string></plist>".getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Fixture setup failed", failure);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(0xff0a0d15);
        LinearLayout page = new LinearLayout(this);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad, pad, pad);
        if (getIntent().getBooleanExtra("library", false)) {
            page.setOrientation(LinearLayout.VERTICAL);
            page.addView(AndroidLibrary.control(this, true));
            TextView grant = new TextView(this);
            page.addView(grant);
            browse(page, grant, "Browse root", "");
            browse(page, grant, "Open subfolder", "Samples");
            browse(page, grant, "Request copy", "payload.bin");
        } else {
            panel = new FilePanel(this, true);
            panel.restore(state);
            page.addView(panel.view());
        }
        scroll.addView(page);
        setContentView(scroll);
    }

    // Like Link, resolve a visible label to the opaque token in the most recent reply.
    private void browse(LinearLayout page, TextView grant, String title, String label) {
        Button button = new Button(this);
        button.setText(title);
        button.setOnClickListener(v -> {
            List<UriPermission> grants = getContentResolver().getPersistedUriPermissions();
            boolean readOnly = grants.size() == 1 && grants.get(0).isReadPermission()
                    && !grants.get(0).isWritePermission() && AndroidLibrary.uses(this, grants.get(0).getUri());
            grant.setText(grants.isEmpty() ? "No grant" : readOnly ? "Read only" : "Wrong grant");
            String token = label.isEmpty() ? "" : null;
            if (token == null) {
                try {
                    Path reply = GuestMailbox.documents(getFilesDir().toPath()).resolve(".aios-files");
                    for (String line : Files.readAllLines(reply, StandardCharsets.UTF_8)) {
                        String[] row = line.split("\t", -1);
                        if (row.length == 3 && row[2].equals(label)) token = row[1];
                    }
                } catch (IOException unavailable) {
                    throw new IllegalStateException("Missing Link listing", unavailable);
                }
            }
            if (!GuestMailbox.valid(UUID.randomUUID().toString(), "browse", token, ""))
                throw new IllegalStateException("Missing or invalid browse token");
            AndroidLibrary.request(this, token);
        });
        page.addView(button);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (panel != null) panel.save(state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        FolderSync.resume(this);
    }

    @Override protected void onPause() {
        AndroidLibrary.pause(this);
        FolderSync.pause(this);
        super.onPause();
    }

    // Only the fixture supplies a starting directory. DocumentsUI still grants access
    // through its normal user-facing controls and the app still asks for confirmation.
    @Override public void startActivityForResult(Intent intent, int code) {
        String folder = getIntent().getStringExtra("testFolder");
        if (Intent.ACTION_OPEN_DOCUMENT_TREE.equals(intent.getAction()) && folder != null
                && folder.matches("aios-[0-9a-f]{12}")) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Documents/" + folder));
        }
        super.startActivityForResult(intent, code);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        if (AndroidLibrary.picked(this, request, result, intent)) return;
        if (panel == null || !panel.picked(request, result, intent)) super.onActivityResult(request, result, intent);
    }
}
