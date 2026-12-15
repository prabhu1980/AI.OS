// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.provider.Telephony;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** New default-messaging-app posts only. No notification history, storage, queue or retry. */
public final class MessagePreviews extends NotificationListenerService {
    private static final String CONSENT = "consentedAt";
    private static volatile Session current;
    private static volatile long connectedAt;
    private static final AtomicBoolean writing = new AtomicBoolean();
    private static final AtomicBoolean clearing = new AtomicBoolean();
    private static final WeakHashMap<Activity, Boolean> secured = new WeakHashMap<>();

    private static final class Session implements ViewTreeObserver.OnWindowFocusChangeListener {
        final MainActivity activity;
        final ViewTreeObserver observer;
        volatile long focusedAt;
        long lastMessage;
        boolean previewPending;

        Session(MainActivity activity) {
            this.activity = activity;
            observer = activity.getWindow().getDecorView().getViewTreeObserver();
            observer.addOnWindowFocusChangeListener(this);
            onWindowFocusChanged(activity.hasWindowFocus());
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            focusedAt = focused ? System.currentTimeMillis() : 0;
            if (!focused && previewPending) {
                previewPending = false;
                clearGuest(activity.getApplicationContext());
            }
        }
    }

    static void resume(MainActivity a) {
        if (current != null) pause(current.activity);
        boolean enabled = Device.current(a) == Device.PHONE && consent(a) > 0;
        if (Build.VERSION.SDK_INT >= 33) {
            if (enabled) a.setRecentsScreenshotEnabled(false);
        } else {
            // Older Android releases have no Recents-only control. Restore only flags we set.
            int secure = WindowManager.LayoutParams.FLAG_SECURE;
            if (enabled && (a.getWindow().getAttributes().flags & secure) == 0) {
                a.getWindow().addFlags(secure);
                secured.put(a, true);
            } else if (!enabled && secured.remove(a) != null) a.getWindow().clearFlags(secure);
        }
        if (enabled) current = new Session(a);
    }

    static void pause(MainActivity a) {
        Session old = current;
        if (old == null || old.activity != a) return;
        current = null;
        old.onWindowFocusChanged(false);
        if (old.observer.isAlive()) old.observer.removeOnWindowFocusChangeListener(old);
    }

    @Override public void onListenerConnected() { connectedAt = System.currentTimeMillis(); }
    @Override public void onListenerDisconnected() { connectedAt = 0; }

    @Override public void onDestroy() {
        connectedAt = 0;
        super.onDestroy();
    }

    private static SharedPreferences preferences(Context c) {
        return c.getSharedPreferences("aios-message-previews", MODE_PRIVATE);
    }

    private static long consent(Context c) { return preferences(c).getLong(CONSENT, 0); }

    private static boolean granted(Context context) {
        if (Build.VERSION.SDK_INT < 27) return connectedAt > 0;
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            return manager != null && manager.isNotificationListenerAccessGranted(
                    new ComponentName(context, MessagePreviews.class));
        } catch (RuntimeException unavailable) { return false; }
    }

    private boolean allowed(Session session, String source, long posted) {
        if (session == null || current != session || connectedAt <= 0 || session.focusedAt <= 0) return false;
        long since = consent(this);
        if (since <= 0 || !MessagePreviewText.fresh(posted, Math.max(since,
                Math.max(session.focusedAt, connectedAt)), System.currentTimeMillis())) return false;
        MainActivity activity = session.activity;
        if (activity.isFinishing() || activity.isDestroyed() || activity.isInPictureInPictureMode()
                || !activity.hasWindowFocus() || Device.current(activity) != Device.PHONE) return false;
        KeyguardManager guard = getSystemService(KeyguardManager.class);
        PowerManager power = getSystemService(PowerManager.class);
        return power != null && power.isInteractive() && guard != null && !guard.isDeviceLocked()
                && !guard.isKeyguardLocked() && granted(this) && source != null
                && source.equals(Telephony.Sms.getDefaultSmsPackage(this));
    }

    @SuppressWarnings("deprecation")
    @Override public void onNotificationPosted(StatusBarNotification post) {
        if (post == null || current == null || writing.get() || clearing.get()) return;
        try {
            Session session = current;
            String source = post.getPackageName();
            if (!Process.myUserHandle().equals(post.getUser())
                    || (Build.VERSION.SDK_INT >= 29 && !source.equals(post.getOpPkg()))
                    || !allowed(session, source, post.getPostTime())) return;
            Notification n = post.getNotification();
            if (n == null || n.visibility == Notification.VISIBILITY_SECRET
                    || (n.flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_ONGOING_EVENT)) != 0
                    || !Notification.CATEGORY_MESSAGE.equals(n.category)) return;
            Bundle extras = n.extras;
            if (extras == null || extras.containsKey(Notification.EXTRA_TEXT_LINES)
                    || extras.containsKey(Notification.EXTRA_REMOTE_INPUT_HISTORY)) return;
            long timestamp = n.when;
            CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence body;
            if (extras.containsKey(Notification.EXTRA_MESSAGES)) {
                // Decode the newest element alone. Never request historic messages or a conversation.
                if (Build.VERSION.SDK_INT < 30) return;
                Parcelable[] items = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
                if (items == null || items.length == 0) return;
                List<Notification.MessagingStyle.Message> messages =
                        Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                                new Parcelable[]{items[items.length - 1]});
                if (messages.size() != 1) return;
                Notification.MessagingStyle.Message latest = messages.get(0);
                if (latest.getSenderPerson() == null) return; // an outgoing reply
                timestamp = latest.getTimestamp();
                body = latest.getText();
                if (title == null) title = latest.getSenderPerson().getName();
            } else {
                body = extras.getCharSequence(Notification.EXTRA_TEXT);
            }
            if (timestamp <= session.lastMessage || !allowed(session, source, timestamp)) return;
            session.lastMessage = timestamp;
            byte[] packet = MessagePreviewText.packet(title, body);
            if (packet == null) return;
            if (!writing.compareAndSet(false, true)) {
                Arrays.fill(packet, (byte) 0);
                return;
            }
            final long sentAt = timestamp;
            session.previewPending = true;
            // No executor backlog. Drop arrivals during this single attempt, even if Link is unavailable.
            new Thread(() -> {
                try { send(this, packet, () -> allowed(session, source, sentAt)); }
                finally { writing.set(false); }
            }, "AIOS live preview").start();
        } catch (RuntimeException invalid) {
            // Malformed or restricted notifications must never appear in logs.
        }
    }

    private static void clearGuest(Context app) {
        if (!clearing.compareAndSet(false, true)) return;
        new Thread(() -> {
            try { send(app, new byte[]{0}, () -> true); }
            finally { clearing.set(false); }
        }, "AIOS clear preview").start();
    }

    // Serialize the last foreground check and write with a subsequent empty-frame reset.
    private static synchronized void send(Context context, byte[] packet, BooleanSupplier allowed) {
        FileDescriptor fd = null;
        try {
            if (!allowed.getAsBoolean()) return;
            Path home = Device.PHONE.home(context).getCanonicalFile().toPath();
            File pipe = GuestMailbox.documents(home).resolve(".aios-message").toFile();
            if (!pipe.equals(pipe.getCanonicalFile())) return;
            StructStat before = Os.lstat(pipe.getPath());
            if (!OsConstants.S_ISFIFO(before.st_mode) || before.st_uid != Process.myUid() || before.st_nlink != 1)
                return;
            fd = Os.open(pipe.getPath(), OsConstants.O_WRONLY | OsConstants.O_NONBLOCK
                    | OsConstants.O_NOFOLLOW | OsConstants.O_CLOEXEC, 0);
            StructStat opened = Os.fstat(fd);
            if (!OsConstants.S_ISFIFO(opened.st_mode) || before.st_dev != opened.st_dev
                    || before.st_ino != opened.st_ino || !allowed.getAsBoolean()) return;
            // One small write. With no reader or no space, discard the preview.
            Os.write(fd, packet, 0, packet.length);
        } catch (IOException | ErrnoException | RuntimeException dropped) {
            // No storage or retries, including when the Link leaves the foreground.
        } finally {
            Arrays.fill(packet, (byte) 0);
            if (fd != null) try { Os.close(fd); } catch (ErrnoException ignored) {}
        }
    }

    static View control(Activity activity, boolean dark) {
        int ink = dark ? 0xfff6f8ff : 0xff161e30;
        int dim = dark ? 0xffb9c4d9 : 0xff495772;
        int accent = dark ? 0xffa7c5ff : 0xff2856d6;
        int unit = Math.round(8 * activity.getResources().getDisplayMetrics().density);
        Switch toggle = new Switch(activity);
        toggle.setText("Message previews");
        toggle.setTextSize(17);
        toggle.setTextColor(ink);
        toggle.setMinHeight(unit * 7);
        toggle.setSwitchPadding(unit);
        TextView info = new TextView(activity);
        info.setTextSize(15);
        info.setTextColor(dim);
        Button settings = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        settings.setAllCaps(false);
        settings.setTextColor(accent);
        settings.setMinHeight(Math.round(48 * activity.getResources().getDisplayMetrics().density));
        Runnable refresh = () -> {
            boolean enabled = consent(activity) > 0;
            boolean access = granted(activity);
            toggle.setChecked(enabled);
            settings.setText(access ? "Manage or revoke Android access" : "Android notification access");
            info.setText((enabled ? (access ? "On" : "Waiting for Android access") : "Off")
                    + " · Android access covers all notifications. AIOS shares new previews from the default "
                    + "SMS app only while AIOS Link is open and the phone is unlocked.");
        };
        LinearLayout box = new LinearLayout(activity) {
            @Override public void onWindowFocusChanged(boolean focused) {
                super.onWindowFocusChanged(focused);
                if (focused) refresh.run();
            }
        };
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(toggle);
        box.addView(info);
        box.addView(settings);
        settings.setOnClickListener(v -> openSettings(activity, info));
        toggle.setOnClickListener(v -> {
            if (!toggle.isChecked()) {
                preferences(activity).edit().remove(CONSENT).apply();
                refresh.run();
                return;
            }
            toggle.setChecked(false);
            new AlertDialog.Builder(activity).setTitle("Share new message previews?")
                    .setMessage("Android notification access exposes notifications from all apps. AIOS filters "
                            + "for your default SMS app and sends only the latest title and text to active AIOS Link. "
                            + "Code and password filters may miss sensitive text.\n\nAIOS keeps no preview history. "
                            + "Turn this off to stop sharing. Revoke notification access separately in Android.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Enable previews", (dialog, which) -> {
                        preferences(activity).edit().putLong(CONSENT, System.currentTimeMillis()).apply();
                        refresh.run();
                        if (!granted(activity)) openSettings(activity, info);
                    }).show();
        });
        refresh.run();
        return box;
    }

    private static void openSettings(Activity activity, TextView info) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                new ComponentName(activity, MessagePreviews.class).flattenToString()));
                return;
            } catch (RuntimeException unavailable) { /* Some devices only expose the list. */ }
        }
        try { activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        catch (RuntimeException unavailable) { info.setText("Find notification access in Android Settings."); }
    }
}
