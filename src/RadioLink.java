// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.content.Context;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * App-private QMUX host. The transport remains attached while the panel loses focus,
 * but no carrier traffic may cross in that state. No screen or Link app dependency.
 * Device sockets follow iDroid HapticLink's ownership and packet boundaries.
 */
final class RadioLink {
    private static final String TAG = "AIOSRadio";
    // Linux UAPI flags omitted by Android's public OsConstants stubs.
    private static final int MSG_DONTWAIT = 0x40, MSG_NOSIGNAL = 0x4000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean delivering = new AtomicBoolean();
    private static volatile RadioLink current;
    private static volatile MainActivity foreground;
    private static volatile long generation;
    private final Channel[] ports = new Channel[2];

    static synchronized void boot(Context c) {
        if (Device.current(c) != Device.PHONE) { shutdown(); return; }
        if (current != null) return;
        RadioLink next = new RadioLink();
        try {
            File home = Device.PHONE.home(c).getCanonicalFile();
            for (int i = 0; i < 2; i++)
                next.ports[i] = next.new Channel(new File(home, "aios-qmux" + (i+1) + ".sock"));
            current = next;
            for (Channel ch : next.ports) new Thread(ch::listen, "AIOS modem").start();
            Log.i(TAG, "QMUX transport listening, waiting for guest");
        } catch (IOException | RuntimeException unavailable) {
            if (current == next) current = null;
            next.close();
            Log.w(TAG, "QMUX transport unavailable");
        }
    }

    static synchronized void shutdown() {
        RadioLink old = current;
        current = null;
        if (old != null) old.close();
        changed();
    }

    private void close() {
        for (Channel ch : ports) if (ch != null) ch.stop();
    }

    static void resume(MainActivity a) {
        if (Device.current(a) != Device.PHONE) return;
        boot(a);
        generation++;
        foreground = a;
        focus(a);
    }

    static void pause(MainActivity a) {
        if (foreground != a) return;
        foreground = null;
        generation++;
        CarrierSms.pause(a);
    }

    static void focus(MainActivity a) {
        if (a == foreground) {
            generation++;
            CarrierSms.reconcile(a, smsReady());
        }
    }

    private static void changed() {
        MAIN.post(() -> {
            MainActivity a = foreground;
            CarrierSms.reconcile(a, smsReady());
        });
    }

    // Ambiguous subscriptions must never leak or duplicate an incoming message.
    private static Channel subscriber() {
        RadioLink link = current;
        if (link == null) return null;
        Channel found = null;
        for (Channel ch : link.ports) {
            QmiSession s = ch.session;
            if (s == null || !s.smsReady()) continue;
            if (found != null) return null;
            found = ch;
        }
        return found;
    }

    static boolean smsReady() { return subscriber() != null; }

    static boolean listening() { return current != null; }

    /** Next NAS query reads the lab file. The guest already polls serving-system state. */
    static void refreshLab() {}

    private static void clear(byte[][] values) {
        if (values != null) for (byte[] v : values) if (v != null) Arrays.fill(v, (byte)0);
    }

    static void incoming(MainActivity a, byte[][] pdus) {
        long when = generation;
        Channel ch = subscriber();
        QmiSession session = ch == null ? null : ch.session;
        long recipient = session == null ? 0 : session.smsSubscription();
        if (foreground != a || session == null || recipient == 0 || pdus == null || pdus.length == 0 || pdus.length > 16
                || !a.hasWindowFocus() || !CarrierSms.allowed(a) || !delivering.compareAndSet(false,true)) {
            clear(pdus);
            return;
        }
        new Thread(() -> {
            byte[][] payloads = new byte[pdus.length][];
            try {
                synchronized (session) {
                    if (session != ch.session || session.smsSubscription() != recipient) return;
                    for (int i = 0; i < pdus.length; i++) {
                        payloads[i] = session.incoming(pdus[i]);
                        if (payloads[i] == null) return;
                    }
                }
                for (byte[] frame : payloads) {
                    // Check Android permissions and focus outside the session lock.
                    if (!CarrierSms.allowed(a) || subscriber() != ch) return;
                    synchronized (session) {
                        if (when != generation || foreground != a || current != ch.owner()
                                || session != ch.session || session.smsSubscription() != recipient
                                || !ch.send(frame)) return;
                    }
                }
            } finally {
                clear(pdus);
                clear(payloads);
                delivering.set(false);
            }
        }, "AIOS carrier delivery").start();
    }

    private final class Channel {
        final LocalSocket bound = new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
        final LocalServerSocket listener;
        volatile QmiSession session;
        volatile LocalSocket peer;

        RadioLink owner() { return RadioLink.this; }

        Channel(File socket) throws IOException {
            try {
                if (!socket.equals(socket.getCanonicalFile())) throw new IOException();
                try {
                    if (!OsConstants.S_ISSOCK(Os.lstat(socket.getPath()).st_mode) || !socket.delete())
                        throw new IOException();
                } catch (android.system.ErrnoException absent) {
                    if (absent.errno != OsConstants.ENOENT) throw new IOException();
                }
                bound.bind(new LocalSocketAddress(socket.getPath(), LocalSocketAddress.Namespace.FILESYSTEM));
                listener = new LocalServerSocket(bound.getFileDescriptor());
            } catch (IOException | RuntimeException failure) {
                bound.close();
                throw failure;
            }
        }

        void stop() {
            try { Os.shutdown(bound.getFileDescriptor(), OsConstants.SHUT_RDWR); } catch (Exception ignored) {}
            LocalSocket sock = peer;
            if (sock != null) {
                try { Os.shutdown(sock.getFileDescriptor(), OsConstants.SHUT_RDWR); } catch (Exception ignored) {}
            }
        }

        void listen() {
            try {
                while (current == owner()) {
                    LocalSocket next;
                    try { next = listener.accept(); }
                    catch (IOException stopped) { break; }
                    try (LocalSocket sock = next) {
                        peer = sock;
                        if (current != owner() || sock.getPeerCredentials().getUid() != android.os.Process.myUid())
                            continue;
                        session = new QmiSession(this::request, this::network);
                        Log.i(TAG, "Guest opened QMUX channel");
                        serve(sock);
                    } catch (IOException | RuntimeException disconnected) {
                        // No payload or device details in logs. Discard the old session.
                    } finally {
                        QmiSession old = session;
                        session = null;
                        peer = null;
                        if (old != null) { old.close(); changed(); }
                    }
                }
            } finally {
                try { bound.close(); } catch (IOException ignored) {}
            }
        }

        private QmiNas.State network() {
            MainActivity a = foreground;
            long epoch = generation;
            if (a == null || current != owner()) return QmiNas.State.UNKNOWN;
            dev.aios.mobile.hal.HostFacts facts = dev.aios.mobile.hal.AndroidHost.read(a.getApplicationContext());
            QmiNas.State sample = AndroidRadio.read(a.getApplicationContext());
            QmiNas.State host = current == owner() && a == foreground && generation == epoch
                    ? sample : QmiNas.State.UNKNOWN;
            // Airplane mode and signal bars come from the phone. Voice registration
            // is still the virtual line, and a call still has no audio path.
            String labRat = dev.aios.mobile.hal.LabOverride.read(
                    a.getApplicationContext().getFilesDir().toPath().resolve("aios-lab.txt")).rat();
            return QmiNas.line(host, facts.airplane(), facts.signalBars(), labRat);
        }

        void request(String number) {
            MainActivity a = foreground;
            if (a == null) return;
            long since = SystemClock.uptimeMillis(), epoch = generation;
            QmiSession source = session;
            int client = source == null ? 0 : source.voiceClient();
            MAIN.post(() -> {
                if (source != null && source == session && client != 0 && source.voiceClient() == client
                        && current == owner() && a == foreground
                        && epoch == generation && SystemClock.uptimeMillis() - since < 1500
                        && a.hasWindowFocus() && !a.isFinishing() && !a.isDestroyed())
                    SimCall.review(a, number);
            });
        }

        boolean send(byte[] frame) {
            LocalSocket sock = peer;
            if (sock == null || current != owner()) return false;
            try {
                return Os.sendto(sock.getFileDescriptor(), frame, 0, frame.length,
                        MSG_DONTWAIT | MSG_NOSIGNAL, null, 0) == frame.length;
            } catch (Exception noReader) { return false; }
        }

        void serve(LocalSocket sock) throws IOException {
            InputStream stream = sock.getInputStream();
            byte[] buf = new byte[4097];
            try {
                int count;
                requests: while (current == owner() && (count = stream.read(buf)) > 0) {
                    if (count > 4096) break;
                    byte[] packet = Arrays.copyOf(buf, count);
                    Arrays.fill(buf, 0, count, (byte)0);
                    try {
                        QmiSession state = session;
                        boolean ready = state.smsReady();
                        byte[] response = state.receive(packet);
                        if (response != null && !send(response)) break;
                        // takeIndications() already dropped the batch. A full guest buffer
                        // must close the channel, or the call can advance without the
                        // notification that describes it. Same failure as a dropped response.
                        for (byte[] extra : state.takeIndications()) {
                            if (!send(extra)) break requests;
                        }
                        if (state.smsReady() != ready) changed();
                    } finally { Arrays.fill(packet, (byte)0); }
                }
            } finally { Arrays.fill(buf, (byte)0); }
        }
    }
}
