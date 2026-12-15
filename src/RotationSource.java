// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;

/**
 * Prefer the game vector's relative heading. A device may advertise a sensor but
 * never report data. In that case try Android's fused vector before the first
 * frame. Never switch reference frames mid-stream or generate substitute events.
 */
final class RotationSource implements SensorEventListener {
    private final SensorManager manager;
    private final Handler handler;
    private final Sensor primary, alternate;
    private final Runnable retry = this::tryAlternate;
    private SensorEventListener target;
    private Sensor active;
    private int interval;
    private boolean started;

    RotationSource(SensorManager manager, Handler handler) {
        this.manager = manager;
        this.handler = handler;
        primary = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        alternate = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }
    boolean available() { return primary != null || alternate != null; }

    synchronized boolean start(SensorEventListener target, int interval) {
        stop();
        this.target = target;
        this.interval = interval;
        if (listen(primary)) {
            if (alternate != null) handler.postDelayed(retry, Math.max(1200, interval / 250));
            return true;
        }
        return listen(alternate);
    }
    private boolean listen(Sensor source) {
        if (source == null) return false;
        try {
            if (!manager.registerListener(this, source, interval, handler)) return false;
            active = source;
            return true;
        } catch (SecurityException | IllegalArgumentException unavailable) { return false; }
    }
    private synchronized void tryAlternate() {
        if (active == null || started || active != primary) return;
        if (listen(alternate)) manager.unregisterListener(this, primary);
    }
    synchronized void stop() {
        handler.removeCallbacks(retry);
        if (active != null) manager.unregisterListener(this);
        started = false;
        active = null;
        target = null;
    }
    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
    @Override public void onSensorChanged(SensorEvent event) {
        SensorEventListener sink;
        synchronized (this) {
            if (target == null || event.sensor != active || event.values.length < 3) return;
            if (!started) handler.removeCallbacks(retry);
            started = true;
            sink = target;
        }
        sink.onSensorChanged(event);
    }
}
