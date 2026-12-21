// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

/**
 * Coarse facts from the Android host. No coordinates, SSIDs, subscriber identities,
 * or biometric samples are stored here.
 */
public final class HostFacts {
    final boolean airplane;
    final int signalBars;
    final boolean packetData;
    final String rat;
    final boolean accelerometer;
    final boolean gyroscope;
    final boolean magnetometer;
    final boolean barometer;
    final boolean proximity;
    final boolean light;
    final boolean stepCounter;
    final boolean locationFresh;
    final boolean cameraBack;
    final boolean cameraFront;
    final boolean microphone;
    final boolean speaker;
    final boolean wifiOn;
    final boolean bluetoothOn;
    final boolean nfcPresent;
    final boolean vibrator;
    final boolean biometricHardware;
    final int batteryPercent;
    final boolean charging;
    final boolean powerSave;
    final int brightness;
    final boolean nightDisplay;

    private HostFacts(Builder builder) {
        airplane = builder.airplane;
        signalBars = builder.signalBars;
        packetData = builder.packetData;
        rat = builder.rat;
        accelerometer = builder.accelerometer;
        gyroscope = builder.gyroscope;
        magnetometer = builder.magnetometer;
        barometer = builder.barometer;
        proximity = builder.proximity;
        light = builder.light;
        stepCounter = builder.stepCounter;
        locationFresh = builder.locationFresh;
        cameraBack = builder.cameraBack;
        cameraFront = builder.cameraFront;
        microphone = builder.microphone;
        speaker = builder.speaker;
        wifiOn = builder.wifiOn;
        bluetoothOn = builder.bluetoothOn;
        nfcPresent = builder.nfcPresent;
        vibrator = builder.vibrator;
        biometricHardware = builder.biometricHardware;
        batteryPercent = builder.batteryPercent;
        charging = builder.charging;
        powerSave = builder.powerSave;
        brightness = builder.brightness;
        nightDisplay = builder.nightDisplay;
    }

    public static Builder builder() {
        return new Builder();
    }

    public boolean airplane() { return airplane; }
    public int signalBars() { return signalBars; }
    public int batteryPercent() { return batteryPercent; }
    public boolean charging() { return charging; }
    public boolean locationFresh() { return locationFresh; }
    public String rat() { return rat; }

    public static final class Builder {
        private boolean airplane, packetData, accelerometer, gyroscope, magnetometer, barometer;
        private boolean proximity, light, stepCounter, locationFresh, cameraBack, cameraFront;
        private boolean microphone, speaker, wifiOn, bluetoothOn, nfcPresent, vibrator;
        private boolean biometricHardware, charging, powerSave, nightDisplay;
        private int signalBars = -1;
        private int batteryPercent = -1;
        private int brightness = -1;
        private String rat = "unknown";

        public Builder airplane(boolean value) { airplane = value; return this; }
        public Builder signalBars(int value) { signalBars = value; return this; }
        public Builder packetData(boolean value) { packetData = value; return this; }
        public Builder rat(String value) { rat = value; return this; }
        public Builder accelerometer(boolean value) { accelerometer = value; return this; }
        public Builder gyroscope(boolean value) { gyroscope = value; return this; }
        public Builder magnetometer(boolean value) { magnetometer = value; return this; }
        public Builder barometer(boolean value) { barometer = value; return this; }
        public Builder proximity(boolean value) { proximity = value; return this; }
        public Builder light(boolean value) { light = value; return this; }
        public Builder stepCounter(boolean value) { stepCounter = value; return this; }
        public Builder locationFresh(boolean value) { locationFresh = value; return this; }
        public Builder cameraBack(boolean value) { cameraBack = value; return this; }
        public Builder cameraFront(boolean value) { cameraFront = value; return this; }
        public Builder microphone(boolean value) { microphone = value; return this; }
        public Builder speaker(boolean value) { speaker = value; return this; }
        public Builder wifiOn(boolean value) { wifiOn = value; return this; }
        public Builder bluetoothOn(boolean value) { bluetoothOn = value; return this; }
        public Builder nfcPresent(boolean value) { nfcPresent = value; return this; }
        public Builder vibrator(boolean value) { vibrator = value; return this; }
        public Builder biometricHardware(boolean value) { biometricHardware = value; return this; }
        public Builder batteryPercent(int value) { batteryPercent = value; return this; }
        public Builder charging(boolean value) { charging = value; return this; }
        public Builder powerSave(boolean value) { powerSave = value; return this; }
        public Builder brightness(int value) { brightness = value; return this; }
        public Builder nightDisplay(boolean value) { nightDisplay = value; return this; }

        public HostFacts build() {
            return new HostFacts(this);
        }
    }
}
