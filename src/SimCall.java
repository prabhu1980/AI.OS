// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telecom.TelecomManager;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

/** One immutable guest request. Only a fresh tap in the focused Android dialog may place a call. */
final class SimCall {
    private enum Route { BLOCK, DIALER, CALL }
    private static final int REQUEST = 0x414c;
    private static SimCall active;
    private final Activity owner;
    private final String number;
    private AlertDialog dialog;
    private boolean awaitingPermission;

    private SimCall(Activity a, String number) {
        owner = a;
        this.number = number;
    }

    static void review(Activity a, String target) {
        if (a == null || Looper.myLooper() != Looper.getMainLooper() || active != null
                || !a.hasWindowFocus() || !visible(a)) return;
        String number = SmartActions.phone(target);
        if (number.isEmpty() || number.matches("0+")) {
            unavailable(a);
            return;
        }
        active = new SimCall(a, number);
        active.confirm(false);
    }

    private static boolean visible(Activity a) {
        KeyguardManager lock = a.getSystemService(KeyguardManager.class);
        PowerManager power = a.getSystemService(PowerManager.class);
        return !a.isFinishing() && !a.isDestroyed() && !a.isInPictureInPictureMode()
                && lock != null && !lock.isKeyguardLocked() && !lock.isDeviceLocked()
                && power != null && power.isInteractive();
    }

    private static void unavailable(Activity a) {
        Toast.makeText(a, "Use Android’s Phone app for emergency or short numbers.", Toast.LENGTH_LONG).show();
    }

    @SuppressWarnings("deprecation")
    private Route route() {
        if (number.isEmpty() || !number.equals(SmartActions.phone(number))) return Route.BLOCK;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                TelephonyManager phone = owner.getSystemService(TelephonyManager.class);
                if (phone == null) return Route.DIALER;
                if (phone.isEmergencyNumber(number)) return Route.BLOCK;
            } else if (PhoneNumberUtils.isLocalEmergencyNumber(owner, number)
                    || PhoneNumberUtils.isEmergencyNumber(number)) {
                return Route.BLOCK;
            }
            return owner.getSystemService(TelecomManager.class) == null ? Route.DIALER : Route.CALL;
        } catch (RuntimeException unavailable) {
            return Route.DIALER; // An unavailable emergency check never authorizes a direct call.
        }
    }

    private boolean granted() {
        return owner.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
    }

    private void confirm(boolean dialerOnly) {
        Route route = route();
        if (route == Route.BLOCK) {
            unavailable(owner);
            stop(owner);
            return;
        }
        dialerOnly |= route == Route.DIALER;
        boolean allowed = granted();
        String explanation = dialerOnly ? "Use the Android dialer to finish this call."
                : allowed ? "Android will place this call now. Carrier charges may apply."
                : "Allow AIOS to place calls with Android. You’ll confirm this number again before calling.";
        AlertDialog.Builder builder = new AlertDialog.Builder(owner)
                .setTitle("Call from iOS?")
                .setMessage("\u2066" + number + "\u2069\n\n" + explanation)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(dialerOnly ? "Open dialer" : allowed ? "Call now" : "Allow calls", null);
        if (!dialerOnly) builder.setNeutralButton("Dialer", null);
        AlertDialog prompt = builder.create();
        prompt.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prompt.setOnDismissListener(d -> { if (active == this && dialog == prompt) stop(owner); });
        dialog = prompt;
        try {
            prompt.show();
        } catch (WindowManager.BadTokenException unavailable) {
            stop(owner);
            return;
        }
        bind(prompt, AlertDialog.BUTTON_POSITIVE, dialerOnly ? this::dialer
                : allowed ? this::place : this::ask);
        if (!dialerOnly) bind(prompt, AlertDialog.BUTTON_NEUTRAL, this::dialer);
    }

    private void bind(AlertDialog prompt, int button, Runnable action) {
        Button control = prompt.getButton(button);
        control.setFilterTouchesWhenObscured(true);
        control.setOnTouchListener((v, event) -> Build.VERSION.SDK_INT >= 29
                && (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0);
        control.setOnClickListener(v -> {
            if (active != this || dialog != prompt || !prompt.isShowing()) return;
            if (!v.hasWindowFocus() || !visible(owner)) { stop(owner); return; }
            dialog = null; // Consume before any callbacks or repeated taps.
            prompt.dismiss();
            action.run();
        });
    }

    private void ask() {
        awaitingPermission = true;
        try {
            owner.requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQUEST);
        } catch (RuntimeException blocked) {
            permission(owner, REQUEST, null);
        }
    }

    static void permission(Activity a, int request, int[] results) {
        SimCall call = active;
        if (request != REQUEST || call == null || call.owner != a || !call.awaitingPermission) return;
        call.awaitingPermission = false;
        boolean granted = results != null && results.length == 1
                && results[0] == PackageManager.PERMISSION_GRANTED && call.granted();
        // A grant only reopens review. It is never consent to place the call.
        call.whenFocused(() -> call.confirm(!granted), SystemClock.uptimeMillis() + 1500);
    }

    private void place() {
        if (active != this || !visible(owner) || route() != Route.CALL) { stop(owner); return; }
        TelecomManager telecom = owner.getSystemService(TelecomManager.class);
        if (!granted() || telecom == null) { dialer(); return; }
        try {
            telecom.placeCall(Uri.parse("tel:" + number), Bundle.EMPTY);
            stop(owner);
        } catch (RuntimeException blocked) {
            // Never retry a failed call. The dialer requires a separate user action.
            dialer();
        }
    }

    private void dialer() {
        whenFocused(() -> {
            stop(owner);
            PhonePanel.openGuest(owner, "dial", number, "");
        }, SystemClock.uptimeMillis() + 1500);
    }

    // Android restores activity focus asynchronously after a dialog closes.
    // Only the review UI and ACTION_DIAL can wait here, never a direct call.
    private void whenFocused(Runnable action, long until) {
        if (active != this) return;
        if (!visible(owner) || SystemClock.uptimeMillis() >= until) { stop(owner); return; }
        if (owner.hasWindowFocus()) action.run();
        else owner.getWindow().getDecorView().postDelayed(() -> whenFocused(action, until), 50);
    }

    static void pause(Activity a) {
        if (active != null && !active.awaitingPermission) stop(a);
    }

    static void stop(Activity a) {
        SimCall call = active;
        if (call == null || call.owner != a) return;
        active = null;
        if (call.dialog != null) call.dialog.dismiss();
    }
}
