// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.widget.TextView;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Isolated QMUX endpoint tests. No iOS guest, calling permission or SMS receiver. */
public final class MainActivity extends Activity {
    private static final String NUMBER = "+12025550142";
    private static final String PDU = "07912120550501f0 04 0b912120550541f2 0000 62215151030022 05c8329bfd06";
    private static final String DIAL = "01 1b00 00 09 01 00 3412 2000 0f00 01 0c00 2b3132303235353530313432";
    private static final String FAILED = "01 1300 80 09 01 02 3412 2000 0700 02 0400 0100 0e00";
    private static final String SMS = "01 3b00 80 05 01 04 0000 0100 2f00 11 2800 01 00000000 06 2000 "
            + PDU + " 12 0100 01";
    private boolean started;
    private volatile int reviews;
    private volatile boolean invalidReview;
    private volatile boolean carrierReady;
    private String root;

    static { System.loadLibrary("radiotest"); }
    private static native int openChannel(String root, int channel, boolean authorized);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setText("AIOS radio test");
        setContentView(label);
        report("Starting");
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused || started) return;
        started = true;
        new Thread(() -> {
            try {
                try { exercise(); }
                finally { ui(() -> { RadioLink.pause(this); RadioLink.shutdown(); }); }
                report("PASS radio session complete");
            } catch (Throwable error) {
                String detail = error instanceof AssertionError ? " " + error.getMessage() : "";
                report("FAIL " + error.getClass().getSimpleName() + detail + " " + error.getStackTrace()[0]);
            }
        }, "AIOS radio fixture").start();
    }

    private void report(String stage) {
        try {
            Files.write(new File(getFilesDir(), "report").toPath(), stage.getBytes(StandardCharsets.UTF_8));
        } catch (IOException failed) { throw new AssertionError("report"); }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private void ui(Runnable task) throws Exception {
        FutureTask<Void> op = new FutureTask<>(task, null);
        runOnUiThread(op);
        op.get(5, TimeUnit.SECONDS);
    }

    private static void await(BooleanSupplier condition, String reason) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 5000;
        while (!condition.getAsBoolean()) {
            check(SystemClock.elapsedRealtime() < deadline, reason);
            Thread.sleep(30);
        }
    }

    private static byte[] bytes(String text) {
        String data = text.replace(" ", "");
        byte[] buffer = new byte[data.length() / 2];
        for (int i = 0; i < data.length(); i += 2)
            buffer[i / 2] = (byte) Integer.parseInt(data.substring(i, i + 2), 16);
        return buffer;
    }

    private ParcelFileDescriptor open(int index) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 5000;
        int fd;
        do {
            fd = openChannel(root, index, true);
            if (fd >= 0) return ParcelFileDescriptor.adoptFd(fd);
            Thread.sleep(50);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("open qmux" + index + " errno " + (-fd));
    }

    private static boolean readable(FileDescriptor fd, int timeout) throws Exception {
        StructPollfd entry = new StructPollfd();
        entry.fd = fd;
        entry.events = (short) OsConstants.POLLIN;
        if (Os.poll(new StructPollfd[]{entry}, timeout) == 0) return false;
        check((entry.revents & OsConstants.POLLIN) != 0, "unexpected channel closure");
        return true;
    }

    private static void expect(FileDescriptor fd, String expected, String step) throws Exception {
        check(readable(fd, 5000), step + " timeout");
        byte[] actual = new byte[512];
        int count = Os.read(fd, actual, 0, actual.length);
        check(count > 0 && Arrays.equals(bytes(expected), Arrays.copyOf(actual, count)), step + " response");
    }

    private static void exchange(FileDescriptor fd, String request, String response, String step) throws Exception {
        byte[] frame = bytes(request);
        check(Os.write(fd, frame, 0, frame.length) == frame.length, step + " write");
        expect(fd, response, step);
    }

    private void text() throws Exception {
        ui(() -> RadioLink.incoming(this, new byte[][]{bytes(PDU)}));
    }

    private void exercise() throws Exception {
        String[] requested = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS)
                .requestedPermissions;
        check(requested == null || requested.length == 0, "unexpected permissions");
        File guest = new File(getFilesDir(), "root");
        check(guest.mkdir() || guest.isDirectory(), "could not create fixture root");
        root = guest.getCanonicalPath();
        ui(() -> RadioLink.resume(this));
        for (int index = 1; index <= 2; index++) {
            int fd = openChannel(root, index, false);
            if (fd >= 0) ParcelFileDescriptor.adoptFd(fd).close();
            check(fd == -OsConstants.EACCES, "non-CommCenter opener");
        }
        try (ParcelFileDescriptor first = open(1); ParcelFileDescriptor second = open(2)) {
            FileDescriptor voice = first.getFileDescriptor();
            FileDescriptor wms = second.getFileDescriptor();
            check(!RadioLink.smsReady(), "unsubscribed at startup");
            exchange(voice, DIAL, FAILED, "unallocated dial");
            exchange(voice, "01 0f00 00 00 00 00 01 2200 0400 01 0100 09",
                    "01 1700 80 00 00 01 01 2200 0c00 02 0400 0000 0000 01 0200 09 01", "allocate voice");
            ui(() -> check(reviews == 0, "unallocated review"));
            exchange(voice, DIAL, FAILED, "dial");
            await(() -> reviews == 1, "missing review");
            exchange(voice, DIAL, FAILED, "replayed dial");
            check(!invalidReview, "incorrect recipient or review context");
            report("PASS native channels, caller checks, voice review and failure response");

            exchange(wms, "01 0f00 00 00 00 00 02 2200 0400 01 0100 05",
                    "01 1700 80 00 00 01 02 2200 0c00 02 0400 0000 0000 01 0200 05 01", "allocate WMS");
            exchange(wms, "01 1000 00 05 01 00 0100 0100 0400 10 0100 01",
                    "01 1300 80 05 01 02 0100 0100 0700 02 0400 0000 0000", "WMS subscription");
            check(!RadioLink.smsReady(), "ready before routes");
            text();
            check(!readable(wms, 200), "routed before subscription complete");
            exchange(wms, "01 1900 00 05 01 00 0200 3200 0d00 01 0a00 0200 0004ff03 0001ff03",
                    "01 1300 80 05 01 02 0200 3200 0700 02 0400 0000 0000", "WMS routes");
            await(() -> RadioLink.smsReady() && carrierReady, "missing readiness notification");
            CarrierSms.consent = false;
            text();
            check(!readable(wms, 200), "SMS without consent");
            CarrierSms.consent = true;
            text();
            expect(wms, SMS, "synthetic SMS");
            check(!readable(voice, 200), "SMS on VOICE channel");
            ui(() -> RadioLink.pause(this));
            exchange(voice, DIAL.replace("3412", "3512"), FAILED.replace("3412", "3512"), "paused dial");
            text();
            check(!readable(wms, 300), "SMS while paused");
            ui(() -> RadioLink.resume(this));
            await(() -> RadioLink.smsReady() && carrierReady, "subscription lost on pause");
            text();
            expect(wms, SMS, "resumed SMS");
            check(reviews == 1 && !invalidReview, "replayed or paused review");
            report("PASS WMS subscription, exact SMS PDU, paused and resumed sessions");
        }
        await(() -> !RadioLink.smsReady() && !carrierReady, "subscription survived disconnect");
    }

    void review(String target) {
        if (!NUMBER.equals(target) || Looper.myLooper() != Looper.getMainLooper() || !hasWindowFocus())
            invalidReview = true;
        reviews++;
    }

    void ready(boolean state) { carrierReady = state; }
}

// Only the app lifecycle and the edges that would reach real telephony are mocked.
final class Device {
    static final Device PHONE = new Device();
    static Device current(Context context) { return PHONE; }
    File home(Context context) { return context.getFilesDir(); }
}

final class SimCall {
    static void review(Activity activity, String number) { ((MainActivity) activity).review(number); }
}

final class CarrierSms {
    static volatile boolean consent = true;
    static void reconcile(MainActivity activity, boolean state) { if (activity != null) activity.ready(state); }
    static void pause(MainActivity activity) { activity.ready(false); }
    static boolean allowed(MainActivity activity) { return consent; }
}
