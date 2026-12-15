// SPDX-License-Identifier: GPL-3.0-or-later
// Derived from tiann/iDroid v0.8, app/src/dev/idroid/panel/GuestClipboard.java.
// AIOS changes (2026-12-14): direct draft handoff, readiness, cancellation and reply validation.
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PersistableBundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;

/** Manual requests use the installed helper. Live requests require both opt-ins and an active Link. */
final class GuestClipboard {
    private static final int HEADER = 9, LIMIT = 4096;
    private static final int TOO_LONG = -1, OPENING = -2, EMPTY = -3;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    // A request lives in memory and is never passed as an externally accepted intent.
    private static Request active;
    private static Request automatic;
    private static String latest;
    private static final String ORIGIN = "dev.aios.mobile.fromGuest";
    private enum Direction { TO_IOS, TO_DRAFT, TO_ANDROID }

    private static final class Request implements ViewTreeObserver.OnWindowFocusChangeListener {
        final Direction direction;
        final String text;
        final long expires = SystemClock.elapsedRealtime() + 15000;
        boolean started;
        volatile boolean cancelled;

        Request(Direction direction, String text) {
            this.direction = direction;
            this.text = text;
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            // Never reveal a late response after switching apps. A sent packet cannot be recalled.
            if (!focused) cancelled = true;
        }
    }

    private static SharedPreferences preferences(Context c) {
        return c.getSharedPreferences("live-clipboard", Context.MODE_PRIVATE);
    }

    static boolean liveEnabled(Context c) {
        return preferences(c).getBoolean("enabled", false);
    }

    static void setLiveEnabled(Context c, boolean enabled) {
        livePause();
        latest = null;
        long now = System.currentTimeMillis();
        preferences(c).edit().clear().putBoolean("enabled", enabled)
                .putLong("since", now).putLong("android", now).apply();
        GuestRequests.liveChanged();
    }

    static String liveStatus(Context c) {
        if (!liveEnabled(c)) return "Off · Manual transfers only";
        return latest != null ? latest : "Open or update AIOS Link in iOS and turn on Live Clipboard there.";
    }

    static void livePause() {
        if (automatic != null) automatic.cancelled = true;
    }

    private static boolean permitted(MainActivity a) {
        return !a.isDestroyed() && !a.isFinishing() && a.hasWindowFocus()
                && liveEnabled(a) && ready(a);
    }

    private static boolean sensitive(ClipDescription description) {
        PersistableBundle extras = description == null ? null : description.getExtras();
        return extras != null && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
    }

    private static boolean fromGuest(ClipDescription description) {
        PersistableBundle extras = description == null ? null : description.getExtras();
        return extras != null && extras.getBoolean(ORIGIN, false);
    }

    private static long stamp(ClipDescription description) {
        return description == null ? 0 : description.getTimestamp();
    }

    // Called only on the focused panel's main thread. Compare metadata first, so unrelated
    // focus changes and clipboard classification callbacks never read the same text twice.
    static void synchronize(MainActivity a, Path docs, GuestMailbox.LiveSignal signal) {
        if (!permitted(a) || active != null || automatic != null) return;
        ClipboardManager manager = a.getSystemService(ClipboardManager.class);
        if (manager == null) return;
        SharedPreferences prefs = preferences(a);
        long now = System.currentTimeMillis();
        long since = prefs.getLong("since", now);
        boolean unseen = !signal.id.equals(prefs.getString("marker", ""));
        if (unseen) prefs.edit().putString("marker", signal.id).apply();
        if (unseen && signal.action == 'I') {
            prefs.edit().putLong("android", Math.max(now, since)).apply();
            latest = "Both sides enabled. Copy new plain text to sync.";
            return;
        }
        String text = "";
        long androidStamp;
        try {
            ClipDescription description = manager.getPrimaryClipDescription();
            androidStamp = stamp(description);
            boolean incoming = unseen && signal.action == 'R'
                    && GuestMailbox.newCopy(signal.modified, since, now);
            boolean outgoing = GuestMailbox.newCopy(androidStamp, prefs.getLong("android", now), now)
                    && !fromGuest(description);
            if (outgoing) prefs.edit().putLong("android", androidStamp).apply();
            if (!incoming && !outgoing) return;
            if (sensitive(description)) {
                latest = "Private clipboard skipped.";
                return;
            }
            if (incoming && outgoing) {
                latest = "Both clipboards changed. Choose a manual direction.";
                return;
            }
            if (outgoing) {
                if (description == null || !description.hasMimeType("text/plain")) return;
                ClipData clip = manager.getPrimaryClip();
                if (clip == null || clip.getItemCount() != 1 || clip.getItemAt(0).getText() == null
                        || clip.getItemAt(0).getUri() != null || clip.getItemAt(0).getIntent() != null
                        || sensitive(clip.getDescription()) || fromGuest(clip.getDescription())
                        || stamp(clip.getDescription()) != androidStamp) return;
                text = clip.getItemAt(0).getText().toString();
                if (!GuestMailbox.liveText(text)) {
                    latest = "Text skipped. Use manual transfer for private or long clips.";
                    return;
                }
            }
        } catch (RuntimeException denied) {
            latest = "Clipboard access unavailable. Use manual transfer.";
            return;
        }
        Request job = new Request(text.isEmpty() ? Direction.TO_ANDROID : Direction.TO_IOS, text);
        automatic = job;
        new Thread(() -> {
            byte[] reply = new byte[LIMIT];
            int count;
            try {
                Path home = Device.PHONE.home(a).toPath();
                // No automatic assistant launches, wake bytes or durable clipboard files.
                count = !job.cancelled && GuestMailbox.signal(home, docs).id.equals(signal.id)
                        ? exchange(docs.toFile(), job, reply, ".aios-clip-") : 0;
            } catch (IOException | ErrnoException | RuntimeException unavailable) {
                count = 0;
            }
            final int received = count;
            ui.post(() -> {
                automatic = null;
                try {
                    if (!job.cancelled && permitted(a)) {
                        if (received < HEADER) {
                            latest = "Open AIOS Link and allow paste, or use manual transfer.";
                        } else if (job.direction == Direction.TO_IOS) {
                            latest = "Last sync · Android to iOS";
                        } else {
                            ClipDescription before = manager.getPrimaryClipDescription();
                            if (stamp(before) != androidStamp || sensitive(before)) {
                                latest = "Android changed. Kept your newer clipboard.";
                                return;
                            }
                            String value = StandardCharsets.UTF_8.newDecoder()
                                    .decode(ByteBuffer.wrap(reply, HEADER, received - HEADER)).toString();
                            if (!GuestMailbox.liveText(value)) {
                                latest = "Text skipped. Use manual transfer for private or long clips.";
                                return;
                            }
                            ClipData clip = ClipData.newPlainText("AIOS", value);
                            PersistableBundle extras = new PersistableBundle();
                            extras.putBoolean(ORIGIN, true);
                            clip.getDescription().setExtras(extras);
                            manager.setPrimaryClip(clip);
                            latest = "Last sync · iOS to Android";
                        }
                    }
                } catch (IOException | RuntimeException unavailable) {
                    latest = "Clipboard unavailable. Use manual transfer.";
                } finally {
                    Arrays.fill(reply, (byte) 0);
                    GuestRequests.liveFinished();
                }
            });
        }, "AIOS live clipboard").start();
    }

    static void menu(Activity a) {
        String[] items = {a.getString(R.string.clip_send), a.getString(R.string.clip_get),
                a.getString(R.string.share_install)};
        new AlertDialog.Builder(a, R.style.Idroid_Dialog).setTitle(R.string.clip_title)
                .setItems(items, (dialog, i) -> {
                    if (i == 2) Installer.manageHelper(a, Device.PHONE);
                    else copy(a, i == 0);
                }).show();
    }

    /** The existing settings menu explicitly requests the Android clipboard. */
    static void copy(Activity a, boolean toGuest) {
        if (!toGuest) {
            begin(a, Direction.TO_ANDROID, "");
            return;
        }
        try {
            ClipboardManager manager = a.getSystemService(ClipboardManager.class);
            ClipData clip = manager == null ? null : manager.getPrimaryClip();
            CharSequence content = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
            if (content == null || content.length() == 0) notice(a, R.string.clip_failed);
            else sendDraft(a, content.toString());
        } catch (SecurityException denied) {
            notice(a, R.string.bridge_android);
        }
    }

    /** An empty payload means read on the wire. Reject it for sends before opening the guest. */
    static void sendDraft(Activity a, String text) {
        if (text == null || text.isEmpty()) {
            notice(a, R.string.bridge_send_empty);
        } else if (text.length() > LIMIT - HEADER || text.getBytes(StandardCharsets.UTF_8).length > LIMIT - HEADER) {
            notice(a, R.string.clip_long);
        } else {
            begin(a, Direction.TO_IOS, text);
        }
    }

    /** Read into the AIOS editor directly. This path never changes Android's system clipboard. */
    static void receiveDraft(Activity a) {
        begin(a, Direction.TO_DRAFT, "");
    }

    private static boolean ready(Context a) {
        return Device.current(a) == Device.PHONE && Kernel.hasFirmware(a)
                && !Kernel.ended() && HomeReady.isSince(a, 0);
    }

    private static void notice(Context c, int message) {
        Toast.makeText(c, message, Toast.LENGTH_LONG).show();
    }

    private static void begin(Activity a, Direction direction, String text) {
        livePause();
        if (active != null) { notice(a, R.string.bridge_busy); return; }
        if (!ready(a)) { notice(a, R.string.bridge_start_first); return; }
        Request request = new Request(direction, text);
        active = request;
        Context app = a.getApplicationContext();
        ui.postAtTime(() -> {
            if (active == request && !request.started) {
                active = null;
                notice(app, R.string.bridge_expired);
            }
        }, request, SystemClock.uptimeMillis() + 15000);
        if (a instanceof MainActivity) {
            if (a.hasWindowFocus()) onPanelFocus((MainActivity) a);
            return;
        }
        // Reorder rather than discarding the editor on the way into iOS.
        Intent intent = new Intent(a, MainActivity.class).addFlags(
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (a instanceof SettingsActivity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            a.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            ui.removeCallbacksAndMessages(request);
            active = null;
            notice(a, R.string.bridge_start_first);
        }
    }

    static void onPanelFocus(MainActivity panel) {
        Request request = active;
        if (request == null || request.started || panel.isFinishing() || panel.isDestroyed()) return;
        ui.removeCallbacksAndMessages(request);
        if (SystemClock.elapsedRealtime() >= request.expires || !ready(panel)) {
            active = null;
            notice(panel, R.string.bridge_expired);
            return;
        }
        request.started = true;
        ViewTreeObserver observer = panel.getWindow().getDecorView().getViewTreeObserver();
        observer.addOnWindowFocusChangeListener(request);
        Runnable waiting = () -> {
            if (!request.cancelled) notice(panel, R.string.bridge_progress);
        };
        ui.postDelayed(waiting, 900);
        new Thread(() -> {
            byte[] reply = new byte[LIMIT];
            int result;
            try { result = launch(panel.getApplicationContext(), request, reply); }
            catch (IOException | ErrnoException | RuntimeException failed) { result = 0; }
            final int count = result;
            ui.post(() -> {
                ui.removeCallbacks(waiting);
                if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(request);
                active = null;
                try {
                    if (!request.cancelled && !panel.isDestroyed() && !panel.isFinishing() && panel.hasWindowFocus())
                        finish(panel, request.direction, count, reply);
                } finally {
                    Arrays.fill(reply, (byte) 0);
                }
            });
        }, "AIOS clipboard transfer").start();
    }

    private static void finish(MainActivity panel, Direction direction, int count, byte[] reply) {
        if (count == TOO_LONG) { notice(panel, R.string.clip_long); return; }
        if (count == EMPTY) { notice(panel, R.string.bridge_no_text); return; }
        if (count < HEADER || (direction != Direction.TO_IOS && count == HEADER)) {
            new AlertDialog.Builder(panel, R.style.Idroid_Dialog)
                    .setTitle(R.string.clip_title).setMessage(R.string.bridge_failed)
                    .setPositiveButton(R.string.share_install, (d, i) -> Installer.manageHelper(panel, Device.PHONE))
                    .setNegativeButton(android.R.string.cancel, null).show();
            return;
        }
        if (direction == Direction.TO_IOS) { notice(panel, R.string.bridge_sent); return; }
        String text = new String(reply, HEADER, count - HEADER, StandardCharsets.UTF_8);
        if (direction == Direction.TO_DRAFT) {
            ConsoleActivity.openBridge(panel, text);
            return;
        }
        ClipboardManager manager = panel.getSystemService(ClipboardManager.class);
        if (manager == null) { notice(panel, R.string.bridge_android); return; }
        try {
            manager.setPrimaryClip(ClipData.newPlainText("iOS", text));
            notice(panel, R.string.clip_ok);
        } catch (SecurityException denied) {
            notice(panel, R.string.bridge_android);
        }
    }

    private static int launch(Context app, Request request, byte[] reply) throws IOException, ErrnoException {
        // Android can map /data/user/0 to /data/data. Resolve that trusted prefix once,
        // then demand direct paths for the untrusted guest portion.
        File home = Device.PHONE.home(app).getCanonicalFile();
        File inbox = new InstallJobs(home).inbox;
        File apps = new File(home, "root/private/var/mobile/Containers/Data/Application");
        if (request.cancelled || !inbox.equals(inbox.getCanonicalFile()) || !apps.equals(apps.getCanonicalFile()))
            return 0;
        File selected = new File(inbox, ".clipboard-client");
        java.nio.file.Files.deleteIfExists(selected.toPath());
        FileDescriptor wake = pipe(inbox, ".wake", OsConstants.O_WRONLY);
        try { if (Os.write(wake, new byte[]{'C'}, 0, 1) != 1) return 0; }
        finally { Os.close(wake); }
        long end = SystemClock.elapsedRealtime() + 12000;
        while (!request.cancelled && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(240);
            File dir = InstallJobs.clipboardCache(apps, selected);
            if (dir == null || !new File(dir, "idroid-clip-in").exists()) continue;
            try {
                int n = exchange(dir, request, reply, "idroid-clip-");
                // Status 3 guarantees that pasteboard access has not started yet.
                if (n != OPENING) return n;
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.ENXIO && e.errno != OsConstants.ENOENT) throw e;
            }
        }
        return 0;
    }

    private static FileDescriptor pipe(File dir, String name, int mode) throws ErrnoException, IOException {
        FileDescriptor fd = Os.open(new File(dir, name).getPath(),
                mode | OsConstants.O_NONBLOCK | OsConstants.O_NOFOLLOW | OsConstants.O_CLOEXEC, 0);
        boolean valid = false;
        try {
            valid = OsConstants.S_ISFIFO(Os.fstat(fd).st_mode);
            if (!valid) throw new IOException();
            return fd;
        } finally {
            if (!valid) Os.close(fd);
        }
    }

    private static int exchange(File dir, Request request, byte[] reply, String prefix) throws IOException, ErrnoException {
        byte[] bytes = request.text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LIMIT - HEADER) return TOO_LONG;
        long token = new SecureRandom().nextLong();
        byte[] packet = ByteBuffer.allocate(HEADER + bytes.length)
                .put((byte)(bytes.length == 0 ? 'R' : 'W')).putLong(token).put(bytes).array();
        FileDescriptor input = pipe(dir, prefix + "out", OsConstants.O_RDONLY);
        try {
            FileDescriptor output = pipe(dir, prefix + "in", OsConstants.O_WRONLY);
            try {
                if (request.cancelled || Os.write(output, packet, 0, packet.length) != packet.length) return 0;
            } finally { Os.close(output); }
            long deadline = SystemClock.elapsedRealtime() + 15000;
            while (!request.cancelled && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(40);
                try {
                    int n = Os.read(input, reply, 0, reply.length);
                    if (n < HEADER || ByteBuffer.wrap(reply).getLong(1) != token) continue;
                    switch (reply[0]) {
                        case 1: return n;
                        case 2: return TOO_LONG;
                        case 3: return OPENING;
                        default: return bytes.length == 0 ? EMPTY : 0;
                    }
                } catch (ErrnoException e) { if (e.errno != OsConstants.EAGAIN) throw e; }
            }
            return 0;
        } finally {
            Arrays.fill(packet, (byte) 0);
            Arrays.fill(bytes, (byte) 0);
            Os.close(input);
        }
    }
}
