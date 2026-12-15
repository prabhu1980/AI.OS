// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.KeyguardManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

/** Translate an explicit quick-menu activation into one guest key down and up. */
final class SideButton {
    private final MainActivity activity;
    private final SideButtonState state = new SideButtonState();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::advance;

    SideButton(MainActivity activity) { this.activity = activity; }

    private boolean eligible() {
        KeyguardManager lock = activity.getSystemService(KeyguardManager.class);
        return lock != null && !lock.isKeyguardLocked() && activity.sideButtonReady();
    }

    void request(PanelLink link, Runnable dismiss) {
        if (link == null || !eligible()
                || !state.request(link.sideButtonKey(), SystemClock.uptimeMillis())) {
            Toast.makeText(activity, "Open iOS and release the volume keys first.", Toast.LENGTH_SHORT).show();
            return;
        }
        dismiss.run();
        advance();
    }

    void focus(boolean focused) {
        if (focused) advance();
        else cancel();
    }

    private void advance() {
        ui.removeCallbacks(tick);
        if (!state.active()) return;
        long delay = state.advance(SystemClock.uptimeMillis(), eligible(), activity.hasWindowFocus());
        if (delay > 0 && !ui.postDelayed(tick, delay)) state.cancel();
    }

    void cancel() {
        ui.removeCallbacks(tick);
        state.cancel();
    }
}
