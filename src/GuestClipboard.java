// SPDX-License-Identifier: GPL-3.0-or-later
// Derived from tiann/iDroid v0.8, app/src/dev/idroid/panel/GuestClipboard.java.
// AIOS changes (2026-12-15): only the consented, focused AIOS Link exchange remains.
package dev.aios.mobile;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PersistableBundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;

/** Live requests require both opt-ins, a focused session and an active AIOS Link. */
final class GuestClipboard {
    private static final int HEADER = 9, LIMIT = 4096;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    // A request lives in memory and is never passed as an externally accepted intent.
    private static Request automatic;
    private static String latest;
    private static final String ORIGIN = "dev.aios.mobile.fromGuest";

    private static final class Request {
        final String text;
        volatile boolean cancelled;

        Request(String text) { this.text = text; }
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
        if (!liveEnabled(c)) return "Off · Turn on Live Clipboard on both sides to sync.";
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
        if (!permitted(a) || automatic != null) return;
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
                latest = "Both clipboards changed. Copy the text you want again.";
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
                    latest = "Private or long text skipped.";
                    return;
                }
            }
        } catch (RuntimeException denied) {
            latest = "Clipboard access unavailable. Reopen AIOS Link and copy again.";
            return;
        }
        Request job = new Request(text);
        automatic = job;
        new Thread(() -> {
            byte[] reply = new byte[LIMIT];
            int count;
            try {
                Path home = Device.PHONE.home(a).toPath();
                // Exchange only with the current Link session. Never persist clipboard contents.
                count = !job.cancelled && GuestMailbox.signal(home, docs).id.equals(signal.id)
                        ? exchange(docs.toFile(), job, reply) : 0;
            } catch (IOException | ErrnoException | RuntimeException unavailable) {
                count = 0;
            }
            final int received = count;
            ui.post(() -> {
                automatic = null;
                try {
                    if (!job.cancelled && permitted(a)) {
                        if (received < HEADER) {
                            latest = "Open AIOS Link, allow paste, then copy again.";
                        } else if (!job.text.isEmpty()) {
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
                                latest = "Private or long text skipped.";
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
                    latest = "Clipboard unavailable. Reopen AIOS Link and copy again.";
                } finally {
                    Arrays.fill(reply, (byte) 0);
                    GuestRequests.liveFinished();
                }
            });
        }, "AIOS live clipboard").start();
    }

    private static boolean ready(Context a) {
        return Device.current(a) == Device.PHONE && Kernel.hasFirmware(a)
                && !Kernel.ended() && HomeReady.isSince(a, 0);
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

    private static int exchange(File dir, Request request, byte[] reply) throws IOException, ErrnoException {
        byte[] bytes = request.text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LIMIT - HEADER) return 0;
        long token = new SecureRandom().nextLong();
        byte[] packet = ByteBuffer.allocate(HEADER + bytes.length)
                .put((byte)(bytes.length == 0 ? 'R' : 'W')).putLong(token).put(bytes).array();
        FileDescriptor input = pipe(dir, ".aios-clip-out", OsConstants.O_RDONLY);
        try {
            FileDescriptor output = pipe(dir, ".aios-clip-in", OsConstants.O_WRONLY);
            try {
                if (request.cancelled || Os.write(output, packet, 0, packet.length) != packet.length) return 0;
            } finally { Os.close(output); }
            long deadline = SystemClock.elapsedRealtime() + 15000;
            while (!request.cancelled && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(40);
                try {
                    int n = Os.read(input, reply, 0, reply.length);
                    if (n < HEADER || ByteBuffer.wrap(reply).getLong(1) != token) continue;
                    return reply[0] == 1 ? n : 0;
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
