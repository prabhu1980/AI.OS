// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.system.Os;
import android.system.OsConstants;
import android.widget.TextView;

import java.io.File;
import java.io.FileDescriptor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Isolated fixture. Actual Android handlers, simulated guest files and helper pipes. */
public final class MainActivity extends Activity {
    volatile int reviews;
    volatile String draft;
    private boolean began;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setText("AIOS • Android bridge test fixture");
        setContentView(label);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) GuestClipboard.onPanelFocus(this);
        if (!began && focused) {
            began = true;
            new Thread(() -> {
                try { exercise(); result("PASS"); }
                catch (Throwable failure) {
                    result("FAIL " + failure.getClass().getSimpleName() + " " + failure.getStackTrace()[0]);
                }
            }).start();
        }
    }

    private void result(String s) {
        try { write(getFilesDir().toPath().resolve("report"), s); }
        catch (Exception unavailable) { throw new AssertionError(); }
    }

    private static void write(Path file, String s) throws Exception {
        Files.write(file, s.getBytes(StandardCharsets.UTF_8));
    }

    private static void publish(Path docs, String text) throws Exception {
        Path tmp = docs.resolve("test.part");
        write(tmp, text);
        Files.move(tmp, docs.resolve(GuestMailbox.REQUEST), StandardCopyOption.ATOMIC_MOVE);
    }

    private static FileDescriptor fifo(Path path) throws Exception {
        Os.mkfifo(path.toString(), 0600);
        return Os.open(path.toString(), OsConstants.O_RDWR, 0);
    }

    private void exercise() throws Exception {
        result("intents");
        String message = "AIOS ✓";
        Intent select = new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, message);
        if (!message.equals(GuestRequests.incomingDraft(select))) throw new AssertionError();
        if (GuestRequests.incomingDraft(select.setType("application/octet-stream")) != null)
            throw new AssertionError();
        if (Connections.summary(this).isEmpty()) throw new AssertionError();

        Path apps = Files.createDirectories(getFilesDir().toPath().resolve(GuestMailbox.APPS));
        getSharedPreferences("handoff", MODE_PRIVATE).edit().clear().commit();
        runOnUiThread(() -> GuestRequests.resume(this));
        Thread.sleep(300);
        Path link = Files.createDirectory(apps.resolve(UUID.randomUUID().toString()));
        Path docs = Files.createDirectory(link.resolve("Documents"));
        write(link.resolve(GuestMailbox.META), "<string>dev.aios.link</string>");
        if (!GuestRequests.deliver(this, message) ||
                !message.equals(new String(Files.readAllBytes(docs.resolve(GuestMailbox.INBOX)), StandardCharsets.UTF_8)))
            throw new AssertionError();
        String id = UUID.randomUUID().toString();
        String request = "{\"id\":\"" + id + "\",\"action\":\"share\",\"body\":\"AIOS ✓\",\"target\":\"\"}";
        result("discovery");
        publish(docs, request);
        for (int i = 0; i < 50 && reviews == 0; i++) Thread.sleep(100);
        if (reviews != 1) throw new AssertionError();
        result("replay");
        publish(docs, request);
        Thread.sleep(400);
        publish(docs, request.replace(id, UUID.randomUUID().toString()).replace("share", "invalid"));
        Thread.sleep(400);
        if (reviews != 1) throw new AssertionError();
        publish(docs, request.replace(id, UUID.randomUUID().toString()));
        for (int i = 0; i < 30 && reviews < 2; i++) Thread.sleep(100);
        if (reviews != 2) throw new AssertionError();
        live(docs);
        runOnUiThread(() -> GuestRequests.pause(this));
        Thread.sleep(200);
        publish(docs, request.replace(id, UUID.randomUUID().toString()));
        Thread.sleep(400);
        if (reviews != 2) throw new AssertionError();

        result("pipes");
        Path inbox = Files.createDirectories(new InstallJobs(getFilesDir()).inbox.toPath());
        String uuid = UUID.randomUUID().toString();
        Path container = Files.createDirectory(apps.resolve(uuid));
        Path cache = Files.createDirectories(container.resolve("Library/Caches"));
        write(container.resolve(GuestMailbox.META), "<string>dev.idroid.install</string>");
        FileDescriptor wake = fifo(inbox.resolve(".wake"));
        FileDescriptor in = fifo(cache.resolve("idroid-clip-in"));
        FileDescriptor out = fifo(cache.resolve("idroid-clip-out"));
        for (int i = 0; i < 2; i++) {
            result("waiting on wake " + i);
            if (i == 0) runOnUiThread(() -> GuestClipboard.sendDraft(this, message));
            else runOnUiThread(() -> GuestClipboard.receiveDraft(this));
            byte[] packet = new byte[4096];
            if (Os.read(wake, packet, 0, 1) != 1 || packet[0] != 'C') throw new AssertionError();
            result("waiting on packet " + i);
            write(inbox.resolve(".clipboard-client"), "dev.idroid.install\n" + uuid);
            int n = Os.read(in, packet, 0, packet.length);
            if (i == 0) {
                if (packet[0] != 'W' || !message.equals(new String(packet, 9, n-9, StandardCharsets.UTF_8)))
                    throw new AssertionError();
                n = 9;
            } else {
                if (packet[0] != 'R' || n != 9) throw new AssertionError();
                byte[] payload = message.getBytes(StandardCharsets.UTF_8);
                System.arraycopy(payload, 0, packet, 9, payload.length);
                n = 9 + payload.length;
            }
            packet[0] = 1;
            Os.write(out, packet, 0, n);
            Thread.sleep(500);
        }
        if (!message.equals(draft)) throw new AssertionError();
        Os.close(wake);
        Os.close(in);
        Os.close(out);
    }

    private void live(Path docs) throws Exception {
        // The script refuses physical devices. Use a test emulator with host clipboard sharing off.
        result("live opt-in");
        ClipboardManager board = getSystemService(ClipboardManager.class);
        if (GuestClipboard.liveEnabled(this) || board == null) throw new AssertionError();
        FileDescriptor in = fifo(docs.resolve(".aios-clip-in"));
        FileDescriptor out = fifo(docs.resolve(".aios-clip-out"));
        Path signal = docs.resolve(GuestMailbox.LIVE);
        write(signal, "I" + UUID.randomUUID());
        runOnUiThread(() -> GuestClipboard.setLiveEnabled(this, true));
        Thread.sleep(550);
        ClipData privateClip = ClipData.newPlainText("fixture", "private fixture data");
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        privateClip.getDescription().setExtras(extras);
        runOnUiThread(() -> board.setPrimaryClip(privateClip));
        Thread.sleep(550);
        result("automatic Android to guest");
        String plain = "Live handoff ✓";
        runOnUiThread(() -> board.setPrimaryClip(ClipData.newPlainText("fixture", plain)));
        byte[] packet = new byte[4096];
        int n = Os.read(in, packet, 0, packet.length);
        if (packet[0] != 'W' || !plain.equals(new String(packet, 9, n-9, StandardCharsets.UTF_8)))
            throw new AssertionError();
        packet[0] = 1;
        Os.write(out, packet, 0, 9);
        Thread.sleep(500);
        result("automatic guest to Android");
        String operation = "R" + UUID.randomUUID();
        write(signal, operation);
        n = Os.read(in, packet, 0, packet.length);
        if (packet[0] != 'R' || n != 9) throw new AssertionError();
        String incoming = "Live guest reply";
        byte[] response = incoming.getBytes(StandardCharsets.UTF_8);
        packet[0] = 1;
        System.arraycopy(response, 0, packet, 9, response.length);
        Os.write(out, packet, 0, 9 + response.length);
        Thread.sleep(500);
        if (!incoming.contentEquals(board.getPrimaryClip().getItemAt(0).getText())) throw new AssertionError();
        write(signal, operation);
        Thread.sleep(450);
        runOnUiThread(() -> GuestClipboard.setLiveEnabled(this, false));
        Thread.sleep(250);
        runOnUiThread(() -> board.setPrimaryClip(ClipData.newPlainText("fixture", "Disconnected")));
        Thread.sleep(350);
        android.system.StructPollfd poll = new android.system.StructPollfd();
        poll.fd = in;
        poll.events = (short) OsConstants.POLLIN;
        if (Os.poll(new android.system.StructPollfd[]{poll}, 50) != 0) throw new AssertionError();
        Os.close(in);
        Os.close(out);
    }
}

class SettingsActivity extends Activity {}
class ConsoleActivity extends Activity {
    static void request(MainActivity p, String action, String target, String body) {
        if ("share".equals(action) && target.isEmpty() && "AIOS ✓".equals(body)) p.reviews++;
    }
    static void openBridge(Context c, String text) { ((MainActivity)c).draft = text; }
}
class Kernel {
    static boolean hasFirmware(Context c) { return true; }
    static boolean ended() { return false; }
}
class Device {
    static final Device PHONE = new Device();
    File home(Context c) { return c.getFilesDir(); }
    static Device current(Context c) { return PHONE; }
}
class Installer { static void manageHelper(Activity a, Device d) {} }
class HomeReady { static boolean isSince(Context c, long t) { return true; } }
