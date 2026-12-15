// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Display;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;

import java.lang.ref.WeakReference;

/**
 * Foreground iPhone display hints. Reuse PanelView's layer, display mode chooser and saver
 * observer. Only the Android presentation changes here. The guest clock is set at boot.
 */
final class LiveDisplay {
    private final View panel;
    private final Runnable applyRate;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // The panel link can ask for a rate from its reader thread. Other state is UI-thread only.
    private volatile boolean active, saver;
    private volatile int heat = -1;
    private volatile String mode = ResourcePolicy.MANUAL;
    private boolean foreground, powered = true, requestedMinimal;
    private int generation, latest;
    private Runnable unregister;
    private final Runnable cool = () -> updateHeat(latest);

    LiveDisplay(View panel, Runnable applyRate) {
        this.panel = panel;
        this.applyRate = applyRate;
    }

    void foreground(boolean value) {
        foreground = value;
        reconcile();
    }

    void power(boolean value) {
        powered = value;
        reconcile();
    }

    private void reconcile() {
        Context context = panel.getContext();
        boolean next = foreground && powered && Device.current(context) == Device.PHONE;
        if (next == active) return;
        ++generation;
        if (!next) {
            active = false;
            ui.removeCallbacks(cool);
            if (unregister != null) {
                try { unregister.run(); } catch (RuntimeException ignored) {}
                unregister = null;
            }
            minimal(false);
            return;
        }

        mode = Performance.mode(context);
        PowerManager power = context.getSystemService(PowerManager.class);
        heat = latest = Performance.thermal(power);
        active = true;
        // Also release a stale heat cap when the user resumes in Manual mode.
        applyRate.run();
        updateLatency();
        if (Build.VERSION.SDK_INT >= 29 && power != null && !ResourcePolicy.MANUAL.equals(mode)) {
            try { unregister = ThermalApi.watch(power, this, generation); }
            catch (RuntimeException unavailable) { /* Keep the resume-time sample. */ }
        }
    }

    // Isolate post-Android 8 types so older framework loaders never resolve the listener.
    private static final class ThermalApi {
        static Runnable watch(PowerManager power, LiveDisplay owner, int stamp) {
            WeakReference<LiveDisplay> ref = new WeakReference<>(owner);
            PowerManager.OnThermalStatusChangedListener listener = status -> {
                LiveDisplay display = ref.get();
                if (display != null && stamp == display.generation && display.active) display.changed(status);
            };
            power.addThermalStatusListener(listener); // Main-executor callbacks, no sampling loop.
            return () -> power.removeThermalStatusListener(listener);
        }
    }

    private void changed(int status) {
        if (latest == status) return;
        latest = status;
        ui.removeCallbacks(cool);
        // Tighten immediately. Require five seconds of stable cooling before lifting a limit.
        if (status < heat) ui.postDelayed(cool, 5000);
        else updateHeat(status);
    }

    private void updateHeat(int status) {
        if (!active) return;
        boolean differentCap = ResourcePolicy.liveRate(mode, 120, heat) != ResourcePolicy.liveRate(mode, 120, status);
        heat = status;
        if (differentCap) applyRate.run();
        updateLatency();
    }

    /** Called where PanelView already computes the battery-limited rate. Safe on the link thread. */
    int limit(int hz, boolean saving) {
        if (saver != saving) {
            saver = saving;
            if (active) ui.post(this::updateLatency);
        }
        return active ? ResourcePolicy.liveRate(mode, hz, heat) : hz;
    }

    boolean throttled() {
        return active && ResourcePolicy.liveRate(mode, 90, heat) < 90;
    }

    private void updateLatency() {
        minimal(ResourcePolicy.lowLatency(mode, active, saver, heat));
    }

    private void minimal(boolean value) {
        if (Build.VERSION.SDK_INT < 30 || requestedMinimal == value
                || !(panel.getContext() instanceof Activity)) return;
        Window window = ((Activity) panel.getContext()).getWindow();
        try {
            if (value) {
                Display display = panel.getDisplay();
                if (display == null || !display.isMinimalPostProcessingSupported()
                        || window.getAttributes().preferMinimalPostProcessing) return;
            }
            window.setPreferMinimalPostProcessing(value);
            requestedMinimal = value;
        } catch (RuntimeException unavailable) {
            // The display may have gone away. This optional preference must not block the guest.
        }
    }

    /** One gesture only, after PanelView has filtered splash, lock-screen and control touches. */
    void touch(MotionEvent event) {
        if (!ResourcePolicy.lowLatency(mode, active, saver, heat) || !panel.hasWindowFocus()
                || event.getActionMasked() != MotionEvent.ACTION_DOWN || event.getPointerCount() != 1
                || !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) return;
        // The guest presents via a separate GPU surface, outside Android's normal View drawing pass.
        // Dispatch the actual touch stream sooner without injecting events or changing scroll pacing.
        panel.requestUnbufferedDispatch(event);
    }
}
