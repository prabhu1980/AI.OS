// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Synthetic guest metadata only. FilePanel and both Android document pickers are real. */
public final class FilesActivity extends Activity {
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
        } catch (IOException failure) {
            throw new IllegalStateException("Fixture setup failed", failure);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(0xff0a0d15);
        LinearLayout page = new LinearLayout(this);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad, pad, pad);
        panel = new FilePanel(this, true);
        panel.restore(state);
        page.addView(panel.view());
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        panel.save(state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        FolderSync.resume(this);
    }

    @Override protected void onPause() {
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
        if (!panel.picked(request, result, intent)) super.onActivityResult(request, result, intent);
    }
}
