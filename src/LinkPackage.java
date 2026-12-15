// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Only the APK's own, signature-protected Link payload uses the automatic installer. */
final class LinkPackage {
    private static final int VERSION = 3;
    private LinkPackage(){}

    static File inbox(Context app) throws IOException {
        // Android may alias /data/user/0 to /data/data. Resolve that trusted prefix once.
        Path home = Device.PHONE.home(app).getCanonicalFile().toPath();
        Path inbox = new InstallJobs(home.toFile()).inbox.toPath();
        Path parent = home;
        for (Path child : home.relativize(inbox)) {
            parent = parent.resolve(child);
            if (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
                try { Files.createDirectory(parent); }
                catch (FileAlreadyExistsException raced) { /* Guest created it first. */ }
            }
            if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)
                    || !parent.toFile().equals(parent.toFile().getCanonicalFile()))
                throw new IOException("Invalid guest inbox");
        }
        return inbox.toFile();
    }

    // Called only on Installer's serial worker. The daemon scans complete entries at startup
    // and ignores dotfiles and unfinished .part directories. A pending entry can be woken again.
    static File queue(Context app, boolean automatic) throws IOException {
        File inbox = inbox(app);
        SharedPreferences prefs = app.getSharedPreferences("link-stage", Context.MODE_PRIVATE);
        Path marker = new File(inbox, ".aios-link-v" + VERSION).toPath();
        if (prefs.getInt("queued", 0) == VERSION) {
            String id = prefs.getString("entry", "");
            if (id.matches("[0-9]{8}-[0-9]{6}-[0-9]{3}-[0-9a-f-]{36}")) {
                File pending = new File(inbox, id);
                if (Files.isDirectory(pending.toPath(), LinkOption.NOFOLLOW_LINKS)) return pending;
            }
            // Android preferences survive replacing the guest. The guest's own stamp does not.
            if (automatic && Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return null;
        }
        File entry = new File(inbox, InstallJobs.newId());
        File stage = new File(inbox, entry.getName() + ".part");
        if (!stage.getAbsoluteFile().equals(stage.getCanonicalFile()) || !stage.mkdir())
            throw new IOException("Cannot reserve staging directory");
        try {
            extract(app, stage);
            if (!inbox.equals(inbox.getCanonicalFile()) || !Files.isDirectory(stage.toPath(), LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(entry.toPath(), LinkOption.NOFOLLOW_LINKS) || !stage.renameTo(entry))
                throw new IOException("Cannot publish AIOS Link");
        } catch (IOException | RuntimeException failure) {
            if (inbox.equals(inbox.getCanonicalFile())) InstallJobs.deletePart(stage);
            throw failure;
        }
        // A stamp failure must never prevent waking an already published package.
        try { Files.createFile(marker); }
        catch (IOException ignored) { /* Existing stamp or unavailable storage. */ }
        prefs.edit().putInt("queued", VERSION).putString("entry", entry.getName()).apply();
        return entry;
    }

    private static void extract(Context app, File stage) throws IOException {
        File ipa=File.createTempFile("aios-link-", ".ipa", app.getCacheDir());
        try {
            try(InputStream input=app.getAssets().open("AIOS-Link.ipa")){
                Files.copy(input,ipa.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            if (BundleAssets.install(ipa,"",stage,false) != 3) throw new IOException("Incomplete AIOS Link");
        } finally {ipa.delete();}
    }
}
