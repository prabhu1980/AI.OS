// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.content.Context;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.FileObserver;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.JsonReader;
import android.util.JsonToken;
import android.view.ViewTreeObserver;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Track the foreground iPhone session. Only explicit, validated requests launch Android controls. */
final class GuestRequests implements ViewTreeObserver.OnWindowFocusChangeListener {
    private static GuestRequests current;
    private static volatile long lastContact;
    static String status(Context c) {
        if (lastContact > 0 && android.os.SystemClock.elapsedRealtime() - lastContact < 45000)
            return "AIOS Link responded recently";
        if (c.getSharedPreferences("link-stage",0).getInt("queued",0) >= 4)
            return "Link queued · Open AIOS Link in iOS to connect";
        return "AIOS Link installs after iOS reaches Home";
    }
    private final MainActivity panel;
    private final HandlerThread thread = new HandlerThread("AIOS handoff");
    private final Handler worker;
    private final Path home;
    private final Connections.Watch routes;
    private final ViewTreeObserver focus;
    private volatile boolean closed;
    private FileObserver appsWatch, docsWatch;
    private Path documents;
    private int attempt;
    private ClipboardManager clipboard;
    private final ClipboardManager.OnPrimaryClipChangedListener copied = this::checkClipboard;

    /** Android selection/share actions produce a draft only. Do not dereference URIs or retain spans. */
    static String incomingDraft(Intent source) {
        if (source == null || !"text/plain".equals(source.getType())) return null;
        String key;
        if (Intent.ACTION_PROCESS_TEXT.equals(source.getAction())) key = Intent.EXTRA_PROCESS_TEXT;
        else if (Intent.ACTION_SEND.equals(source.getAction())) key = Intent.EXTRA_TEXT;
        else return null;
        try {
            CharSequence raw = source.getCharSequenceExtra(key);
            if (raw == null || raw.length() == 0 || raw.length() > GuestMailbox.MAX_BYTES) return null;
            String draft = raw.toString();
            return draft.indexOf('\0') < 0 && draft.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                    <= GuestMailbox.MAX_BYTES ? draft : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static void resume(MainActivity panel) {
        if (current != null) current.close();
        current = Device.current(panel) == Device.PHONE ? new GuestRequests(panel) : null;
    }

    static void pause(MainActivity panel) {
        if (current == null || current.panel != panel) return;
        current.close();
        current = null;
    }

    static void liveChanged() {
        if (current != null) current.listen();
    }

    static void liveFinished() {
        if (current != null) current.checkClipboard();
    }

    static boolean connected() {
        return lastContact > 0 && android.os.SystemClock.elapsedRealtime() - lastContact < 45000;
    }

    /** Re-write the location file and hardware board after a lab change. */
    static void republish() {
        GuestRequests session = current;
        if (session != null) session.worker.post(session::network);
    }

    static void homeReady() {
        GuestRequests session = current;
        if (session != null) session.worker.post(() -> {
            if (!session.closed && session.documents == null) session.rediscover();
        });
    }

    /** Run on a worker. Success means staged in the guest inbox, not read or pasted. */
    static boolean deliver(Context c, String text) {
        if (Device.current(c) != Device.PHONE) return false;
        try {
            GuestMailbox.deliver(Device.PHONE.home(c).toPath(), text);
            return true;
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    private GuestRequests(MainActivity panel) {
        this.panel = panel;
        home = Device.PHONE.home(panel).toPath();
        focus = panel.getWindow().getDecorView().getViewTreeObserver();
        focus.addOnWindowFocusChangeListener(this);
        thread.start();
        worker = new Handler(thread.getLooper());
        routes = new Connections.Watch(panel, () -> worker.post(this::network));
        listen();
        worker.post(this::discover);
    }

    private void listen() {
        try {
            if (clipboard != null) clipboard.removePrimaryClipChangedListener(copied);
            clipboard = null;
            if (!closed && GuestClipboard.liveEnabled(panel)) {
                clipboard = panel.getSystemService(ClipboardManager.class);
                if (clipboard != null) clipboard.addPrimaryClipChangedListener(copied);
                checkClipboard();
            }
        } catch (SecurityException unavailable) {
            clipboard = null;
        }
    }

    private void close() {
        closed = true;
        routes.close();
        listen();
        GuestClipboard.livePause();
        if (focus.isAlive()) focus.removeOnWindowFocusChangeListener(this);
        worker.removeCallbacksAndMessages(null);
        try {
            LocationPublisher.clear(home);
        } catch (java.io.IOException unavailable) {
            // The next open replaces or deletes the same file.
        }
        worker.post(() -> {
            if (appsWatch != null) appsWatch.stopWatching();
            if (docsWatch != null) docsWatch.stopWatching();
            thread.quitSafely();
        });
    }

    private final Runnable heartbeat = this::network;
    private void network() {
        worker.removeCallbacks(heartbeat);
        if (closed || documents == null) {
            try {
                LocationPublisher.clear(home);
            } catch (IOException unavailable) {
                return;
            }
            return;
        }
        try {
            boolean active = GuestMailbox.ready(home, documents);
            if (!active) {
                LocationPublisher.clear(home);
                return;
            }
            GuestMailbox.connection(home, documents, Connections.summary(panel));
            String hardware = dev.aios.mobile.hal.AndroidHost.snapshot(panel.getApplicationContext());
            if (!hardware.isEmpty()) GuestMailbox.hardware(home, documents, hardware);
            LocationPublisher.publish(panel.getApplicationContext(), home);
            lastContact = android.os.SystemClock.elapsedRealtime();
        } catch (IOException | RuntimeException unavailable) {
            return; // Dormant until the next Link activation.
        }
        // Link renews its marker while visible. No polling while it is away.
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        if (!focused) GuestClipboard.livePause();
        if (focused && !closed) worker.post(() -> {
            if (documents != null) { network(); read(); checkClipboard(); }
            else rediscover();
        });
    }

    private void checkClipboard() {
        if (closed || !GuestClipboard.liveEnabled(panel)) return;
        worker.removeCallbacks(clipboardEvent);
        worker.postDelayed(clipboardEvent, 120);
    }

    // A notification wakes a short exchange. Never start a guest app or poll pasteboards.
    private final Runnable clipboardEvent = this::clipboardEvent;

    private void clipboardEvent() {
        Path docs = documents;
        if (closed || docs == null) return;
        try {
            GuestMailbox.LiveSignal signal = GuestMailbox.signal(home, docs);
            panel.runOnUiThread(() -> {
                if (!closed && current == this) GuestClipboard.synchronize(panel, docs, signal);
            });
        } catch (IOException | RuntimeException inactive) {
            // Link removes its marker while inactive. There is no transfer to retry.
        }
    }

    private final Runnable retry = this::discover;
    private final Runnable changed = this::rediscover;
    private final Runnable arrival = this::read;

    @SuppressWarnings("deprecation")
    private FileObserver watch(Path directory, boolean appDirectory) {
        int events = FileObserver.MOVED_TO | FileObserver.CREATE | FileObserver.DELETE_SELF
                | FileObserver.MOVE_SELF | (appDirectory ? FileObserver.DELETE : FileObserver.CLOSE_WRITE);
        FileObserver observer = new FileObserver(directory.toString(), events) {
            @Override public void onEvent(int event, String name) {
                if (closed) return;
                if (name == null || (appDirectory && GuestMailbox.uuid(name))) {
                    worker.removeCallbacks(changed);
                    worker.postDelayed(changed, 400);
                } else if (!appDirectory && GuestMailbox.REQUEST.equals(name)) {
                    worker.removeCallbacks(arrival);
                    worker.postDelayed(arrival, 80);
                } else if (!appDirectory && ".aios-ready".equals(name)) {
                    worker.post(heartbeat);
                } else if (!appDirectory && GuestMailbox.LIVE.equals(name)) {
                    checkClipboard();
                }
            }
        };
        observer.startWatching();
        return observer;
    }

    private void rediscover() {
        if (closed) return;
        worker.removeCallbacks(retry);
        attempt = 0;
        if (appsWatch != null) appsWatch.stopWatching();
        if (docsWatch != null) docsWatch.stopWatching();
        appsWatch = docsWatch = null;
        documents = null;
        discover();
    }

    private void discover() {
        if (closed) return;
        try {
            if (appsWatch == null) appsWatch = watch(GuestMailbox.applications(home), true);
            documents = GuestMailbox.documents(home);
            docsWatch = watch(documents, false);
            network();
            read();
            checkClipboard();
        } catch (IOException | RuntimeException absent) {
            // Registration populates the container after creation. Stop polling after 63 seconds.
            if (!closed && attempt < 6) worker.postDelayed(retry, 1000L << attempt++);
        }
    }

    private static Map<String, String> parse(String json) throws IOException {
        Map<String, String> data = new HashMap<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (data.size() >= 4 || data.containsKey(key) || reader.peek() != JsonToken.STRING)
                    throw new IOException();
                data.put(key, reader.nextString());
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException();
        }
        if (!GuestMailbox.valid(data.get("id"), data.get("action"), data.get("target"), data.get("body")))
            throw new IOException();
        return data;
    }

    private void read() {
        if (closed || documents == null) return;
        try {
            Path file = documents.resolve(GuestMailbox.REQUEST);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return;
            long modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toMillis();
            Map<String, String> request = parse(GuestMailbox.readRequest(home, documents, System.currentTimeMillis()));
            String id = request.get("id");
            SharedPreferences seen = panel.getSharedPreferences("handoff", Context.MODE_PRIVATE);
            seen.getString("recent", ""); // Preload disk state on this worker.
            panel.runOnUiThread(() -> {
                if (closed || current != this || panel.isFinishing() || panel.isDestroyed()
                        || !panel.hasWindowFocus() || Device.current(panel) != Device.PHONE
                        || !GuestMailbox.fresh(modified, System.currentTimeMillis())) return;
                // Keep a bounded replay cache across restarts. No target, draft or device details.
                String recent = GuestMailbox.remember(seen.getString("recent", ""), id);
                if (recent == null) return;
                seen.edit().putString("recent", recent).apply();
                ConsoleActivity.request(panel, request.get("action"), request.get("target"), request.get("body"));
            });
        } catch (IOException | RuntimeException invalidOrUnavailable) {
            // Untrusted, partial or expired requests never open Android and never enter logs.
        }
    }
}
