// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

/** Subsystem modules. Each one says whether the reading is the host, a simulation, or unavailable. */
final class HalModules {
    private HalModules() {}

    /** Android bar buckets, not a measured survey. Unknown bars stay at the virtual-line fallback. */
    static int rssiDbm(int bars) {
        switch (bars) {
            case 0: return -113;
            case 1: return -103;
            case 2: return -93;
            case 3: return -83;
            case 4: return -73;
            default: return -75;
        }
    }

    static final HalModule RADIO = new HalModule() {
        public String id() { return "radio"; }
        public HalReport sample(HostFacts facts) {
            String rat = allowedRat(facts.rat);
            int bars = facts.signalBars < 0 || facts.signalBars > 4 ? -1 : facts.signalBars;
            // Guest voice is still the virtual line. Carrier audio and a real SIM identity are not bridged.
            return new HalReport(id(), "host",
                    "airplane=" + bit(facts.airplane) + " bars=" + bars + " data=" + bit(facts.packetData)
                            + " rat=" + rat + " guest=synthetic rssi=" + rssiDbm(bars));
        }
    };

    static final HalModule SENSORS = new HalModule() {
        public String id() { return "sensors"; }
        public HalReport sample(HostFacts facts) {
            // Presence is the host sensor list. Samples for Core Motion still come from iDroid's driver.
            return new HalReport(id(), "host",
                    "accel=" + bit(facts.accelerometer) + " gyro=" + bit(facts.gyroscope)
                            + " mag=" + bit(facts.magnetometer) + " baro=" + bit(facts.barometer)
                            + " prox=" + bit(facts.proximity) + " light=" + bit(facts.light)
                            + " step=" + bit(facts.stepCounter) + " guest=driver");
        }
    };

    static final HalModule LOCATION = new HalModule() {
        public String id() { return "location"; }
        public HalReport sample(HostFacts facts) {
            // The fix itself is published beside the guest root, not in this status line.
            return new HalReport(id(), facts.locationFresh ? "host" : "unavailable",
                    "fix=" + bit(facts.locationFresh) + " guest=sysctl");
        }
    };

    static final HalModule CAMERA = new HalModule() {
        public String id() { return "camera"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "host",
                    "back=" + bit(facts.cameraBack) + " front=" + bit(facts.cameraFront) + " guest=driver");
        }
    };

    static final HalModule AUDIO = new HalModule() {
        public String id() { return "audio"; }
        public HalReport sample(HostFacts facts) {
            // Media uses the packaged driver. A phone call still has no audio path.
            return new HalReport(id(), "host",
                    "mic=" + bit(facts.microphone) + " speaker=" + bit(facts.speaker) + " call=unavailable");
        }
    };

    static final HalModule WIFI = new HalModule() {
        public String id() { return "wifi"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "host", "on=" + bit(facts.wifiOn) + " scan=unavailable");
        }
    };

    static final HalModule BLUETOOTH = new HalModule() {
        public String id() { return "bluetooth"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "host", "on=" + bit(facts.bluetoothOn) + " guest=unavailable");
        }
    };

    static final HalModule NFC = new HalModule() {
        public String id() { return "nfc"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), facts.nfcPresent ? "host" : "unavailable",
                    "present=" + bit(facts.nfcPresent) + " guest=unavailable");
        }
    };

    static final HalModule HAPTICS = new HalModule() {
        public String id() { return "haptics"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), facts.vibrator ? "host" : "unavailable",
                    "vibrator=" + bit(facts.vibrator) + " guest=driver");
        }
    };

    static final HalModule BIOMETRICS = new HalModule() {
        public String id() { return "biometrics"; }
        public HalReport sample(HostFacts facts) {
            // Host hardware can exist. iOS LocalAuthentication is not given a successful match.
            return new HalReport(id(), facts.biometricHardware ? "host" : "unavailable",
                    "hardware=" + bit(facts.biometricHardware) + " match=unavailable");
        }
    };

    static final HalModule ENCLAVE = new HalModule() {
        public String id() { return "enclave"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "unavailable", "attestation=unavailable");
        }
    };

    static final HalModule POWER = new HalModule() {
        public String id() { return "power"; }
        public HalReport sample(HostFacts facts) {
            int percent = facts.batteryPercent < 0 || facts.batteryPercent > 100 ? -1 : facts.batteryPercent;
            return new HalReport(id(), percent < 0 ? "unavailable" : "host",
                    "percent=" + percent + " charging=" + bit(facts.charging)
                            + " save=" + bit(facts.powerSave));
        }
    };

    static final HalModule DISPLAY = new HalModule() {
        public String id() { return "display"; }
        public HalReport sample(HostFacts facts) {
            int brightness = facts.brightness < 0 || facts.brightness > 255 ? -1 : facts.brightness;
            return new HalReport(id(), "host",
                    "brightness=" + brightness + " night=" + bit(facts.nightDisplay) + " truetone=unavailable");
        }
    };

    static final HalModule PUSH = new HalModule() {
        public String id() { return "push"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "unavailable", "token=unavailable");
        }
    };

    static final HalModule STORE = new HalModule() {
        public String id() { return "store"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "unavailable", "receipt=unavailable");
        }
    };

    static final HalModule GAMES = new HalModule() {
        public String id() { return "games"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "unavailable", "signin=unavailable");
        }
    };

    static final HalModule CLOUD = new HalModule() {
        public String id() { return "cloud"; }
        public HalReport sample(HostFacts facts) {
            return new HalReport(id(), "unavailable", "sync=unavailable");
        }
    };

    static final HalModule[] ALL = {
            RADIO, SENSORS, LOCATION, CAMERA, AUDIO, WIFI, BLUETOOTH, NFC, HAPTICS,
            BIOMETRICS, ENCLAVE, POWER, DISPLAY, PUSH, STORE, GAMES, CLOUD
    };

    private static String bit(boolean value) {
        return value ? "1" : "0";
    }

    private static String allowedRat(String rat) {
        if ("none".equals(rat) || "gsm".equals(rat) || "umts".equals(rat)
                || "lte".equals(rat) || "nr".equals(rat)) return rat;
        return "unknown";
    }
}
