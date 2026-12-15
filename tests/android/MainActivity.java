// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import java.io.File;
import java.io.FileDescriptor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/** Isolated fixture. Actual Android handlers with simulated AIOS Link documents and live clipboard pipes. */
public final class MainActivity extends Activity {
    static final String TEST_NUMBER = "+1 (202) 555-0142";
    volatile int reviews;
    volatile int callReviews;
    private boolean began;
    private boolean cancelled;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setText("AIOS • Android sync fixture");
        setContentView(label);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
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

    /** Exercise only the trusted payload staging path. Never start or install the guest app. */
    private void stageLink() throws Exception {
        result("Link IPA staging");
        Path trusted = getFilesDir().getCanonicalFile().toPath();
        Path inbox = trusted.resolve("root/private/var/mobile/Media/iDroidInbox");
        if (!LinkPackage.inbox(this).toPath().equals(inbox)) throw new AssertionError("Wrong guest inbox");

        // The real Android app directory may be an alias. No guest-owned path component may be.
        Path media = inbox.getParent();
        Path redirected = media.resolveSibling("elsewhere");
        Files.move(media, redirected, StandardCopyOption.ATOMIC_MOVE);
        Os.symlink(redirected.toString(), media.toString());
        try {
            LinkPackage.queue(this, true);
            throw new AssertionError("Accepted a linked Media directory");
        } catch (java.io.IOException expected) {
            try (Stream<Path> children = Files.list(redirected.resolve("iDroidInbox"))) {
                if (children.count() != 0) throw new AssertionError("Followed a guest symlink");
            }
        }
        Files.delete(media);
        Files.move(redirected, media, StandardCopyOption.ATOMIC_MOVE);
        File entry = LinkPackage.queue(this, true);
        Path stage = entry.toPath();
        if (!stage.getParent().equals(inbox) || entry.getName().endsWith(".part")
                || Files.exists(inbox.resolve(entry.getName() + ".part")))
            throw new AssertionError("Incomplete queue publication");
        if (!entry.equals(LinkPackage.queue(this, true))) throw new AssertionError("Duplicate pending install");
        try (Stream<Path> entries = Files.walk(stage)) {
            // Stage, Payload, AIOSLink.app and exactly three regular files.
            if (entries.count() != 6) throw new AssertionError("Unexpected extracted tree");
        }
        for (int i = 0; i < LinkFingerprint.NAMES.length; i++) {
            Path member = stage.resolve(LinkFingerprint.NAMES[i]);
            if (!Files.isRegularFile(member, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                throw new AssertionError("Missing or linked member");
            int mode = Os.lstat(member.toString()).st_mode & 0777;
            if (mode != (i == 0 ? 0755 : 0644)) throw new AssertionError("Guest file permissions");
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(member));
            StringBuilder actual = new StringBuilder();
            for (byte b : hash) actual.append(Character.forDigit((b & 255) >> 4, 16))
                    .append(Character.forDigit(b & 15, 16));
            if (!actual.toString().equals(LinkFingerprint.HASHES[i])) throw new AssertionError("Staged content");
        }

        Path wake = inbox.resolve(".wake");
        if (InstallerSignal.notify(entry)) throw new AssertionError("Missing installer accepted");
        write(wake, "unchanged");
        if (InstallerSignal.notify(entry) || !"unchanged".equals(new String(Files.readAllBytes(wake), StandardCharsets.UTF_8)))
            throw new AssertionError("Wrote to a non-FIFO wake file");
        Files.delete(wake);
        FileDescriptor reader = fifo(wake);
        try {
            Path moved = inbox.resolve(".real-wake");
            Files.move(wake, moved, StandardCopyOption.ATOMIC_MOVE);
            Os.symlink(moved.toString(), wake.toString());
            if (InstallerSignal.notify(entry)) throw new AssertionError("Followed a linked FIFO");
            Files.delete(wake);
            Files.move(moved, wake, StandardCopyOption.ATOMIC_MOVE);
            byte[] packet = new byte[1];
            if (!InstallerSignal.notify(entry) || Os.read(reader, packet, 0, 1) != 1 || packet[0] != '\n')
                throw new AssertionError("Installer not signalled");
        } finally { Os.close(reader); }
        if (InstallerSignal.notify(entry)) throw new AssertionError("Unopened FIFO accepted");
        Files.move(stage, inbox.resolve(".claimed"), StandardCopyOption.ATOMIC_MOVE);
        if (LinkPackage.queue(this, true) != null) throw new AssertionError("Queued twice on one guest");
        Files.move(inbox, media.resolve("old-inbox"), StandardCopyOption.ATOMIC_MOVE);
        File fresh = LinkPackage.queue(this, true);
        if (fresh == null || entry.equals(fresh) || !fresh.isDirectory())
            throw new AssertionError("New guest blocked by old queue preferences");
    }

    private void exercise() throws Exception {
        stageLink();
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
        result("AIOS Link network snapshot");
        write(docs.resolve(".aios-ready"), "dev.aios.link/4");
        Path network = docs.resolve("AIOS-network.txt");
        for (int i = 0; i < 70 && !Files.isRegularFile(network, java.nio.file.LinkOption.NOFOLLOW_LINKS); i++)
            Thread.sleep(100);
        if (!Files.isRegularFile(network, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.size(network) == 0 || Files.size(network) > 4096)
            throw new AssertionError("Expected a small network status document");
        String state = StandardCharsets.UTF_8.newDecoder()
                .decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(network))).toString();
        if (state.trim().isEmpty() || state.indexOf('\0') >= 0)
            throw new AssertionError("Network status must contain plain text");
        previews(docs);
        cancelCall(docs);
        live(docs);
        runOnUiThread(() -> GuestRequests.pause(this));
        Thread.sleep(200);
        publish(docs, request.replace(id, UUID.randomUUID().toString()));
        Thread.sleep(400);
        if (reviews != 2) throw new AssertionError();
    }

    /** Only synthetic frames. The fixture neither declares nor binds a notification listener. */
    private void previews(Path docs) throws Exception {
        result("message preview FIFO");
        Method send = MessagePreviews.class.getDeclaredMethod("send", Context.class,
                byte[].class, BooleanSupplier.class);
        send.setAccessible(true);
        BooleanSupplier allowed = () -> true;
        Path path = docs.resolve(".aios-message");
        FileDescriptor reader = fifo(path);
        try {
            byte[] packet = MessagePreviewText.packet("Fixture", "Meet at five ☕");
            send.invoke(null, this, packet, allowed);
            frame(reader, "Fixture\nMeet at five ☕\0");
            if (!Arrays.equals(packet, new byte[packet.length])) throw new AssertionError("Preview retained");
            send.invoke(null, this, MessagePreviewText.packet("Fixture", "Blocked"), (BooleanSupplier) () -> false);
            frame(reader, null);
            int[] checks = {0};
            send.invoke(null, this, MessagePreviewText.packet("Fixture", "Revoked"),
                    (BooleanSupplier) () -> ++checks[0] == 1);
            if (checks[0] < 2) throw new AssertionError("Missing final delivery check");
            frame(reader, null);
            send.invoke(null, this, new byte[]{0}, allowed);
            frame(reader, "\0");
        } finally { Os.close(reader); }
        Files.delete(path);
        write(path, "unchanged");
        send.invoke(null, this, MessagePreviewText.packet("Fixture", "Regular file"), allowed);
        if (!"unchanged".equals(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)))
            throw new AssertionError("Preview written to disk");
        Files.delete(path);
    }

    private static void frame(FileDescriptor reader, String expected) throws Exception {
        StructPollfd poll = new StructPollfd();
        poll.fd = reader;
        poll.events = (short) OsConstants.POLLIN;
        if (Os.poll(new StructPollfd[]{poll}, 0) != (expected == null ? 0 : 1))
            throw new AssertionError("Unexpected preview availability");
        if (expected == null) return;
        byte[] data = new byte[MessagePreviewText.MAX_BYTES + 1];
        int count = Os.read(reader, data, 0, data.length);
        if (!expected.equals(new String(data, 0, count, StandardCharsets.UTF_8)))
            throw new AssertionError("Wrong preview frame");
    }

    /** The real foreground review must display only the normalized fictional number. */
    private void cancelCall(Path docs) throws Exception {
        result("call review cancellation");
        String[] permissions = getPackageManager().getPackageInfo(getPackageName(),
                PackageManager.GET_PERMISSIONS).requestedPermissions;
        String call = android.Manifest.permission.CALL_PHONE;
        if ((permissions != null && Arrays.asList(permissions).contains(call))
                || checkSelfPermission(call) != PackageManager.PERMISSION_DENIED)
            throw new AssertionError("The fixture must have no calling permission");

        // Inspect our own review object without adding test hooks to the product.
        Field active = SimCall.class.getDeclaredField("active");
        Field dialog = SimCall.class.getDeclaredField("dialog");
        active.setAccessible(true);
        dialog.setAccessible(true);
        String request = "{\"id\":\"" + UUID.randomUUID() + "\",\"action\":\"call\",\"body\":\"\","
                + "\"target\":\"" + TEST_NUMBER + "\"}";
        publish(docs, request);
        for (int i = 0; i < 50; i++) {
            Thread.sleep(100);
            FutureTask<Boolean> inspect = new FutureTask<>(() -> {
                Object session = active.get(null);
                if (cancelled) return session == null && hasWindowFocus();
                if (session == null) return false;
                AlertDialog prompt = (AlertDialog) dialog.get(session);
                if (prompt == null || !prompt.isShowing()) return false;
                Button cancel = prompt.getButton(AlertDialog.BUTTON_NEGATIVE);
                if (cancel == null || !cancel.hasWindowFocus()) return false;
                TextView message = prompt.findViewById(android.R.id.message);
                if (callReviews != 1 || message == null
                        || !message.getText().toString().startsWith("\u2066+12025550142\u2069\n")
                        || (prompt.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) == 0
                        || !getString(android.R.string.cancel).contentEquals(cancel.getText()) || !cancel.isEnabled())
                    throw new AssertionError("Unexpected call review");
                cancelled = cancel.performClick();
                if (!cancelled) throw new AssertionError("Cancel was not handled");
                return false;
            });
            runOnUiThread(inspect);
            if (inspect.get(2, TimeUnit.SECONDS)) {
                if (Files.exists(docs.resolve(GuestMailbox.REQUEST))) throw new AssertionError("Call data retained");
                publish(docs, request);
                Thread.sleep(500);
                if (callReviews != 1 || Files.exists(docs.resolve(GuestMailbox.REQUEST)))
                    throw new AssertionError("Cancelled call replay");
                return;
            }
        }
        throw new AssertionError("Call review failed to open or dismiss");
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

class ConsoleActivity extends Activity {
    static void request(MainActivity p, String action, String target, String body) {
        if ("share".equals(action) && target.isEmpty() && "AIOS ✓".equals(body)) p.reviews++;
        if ("call".equals(action)) {
            if (!MainActivity.TEST_NUMBER.equals(target) || !body.isEmpty()) throw new AssertionError();
            p.callReviews++;
            SimCall.review(p, target);
        }
    }
    static void openBridge(Context c, String text) { throw new UnsupportedOperationException(); }
}
class PhonePanel {
    static void openGuest(Activity a, String action, String target, String body) {
        throw new AssertionError("The fixture must never open a dialer");
    }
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
class HomeReady { static boolean isSince(Context c, long t) { return true; } }
