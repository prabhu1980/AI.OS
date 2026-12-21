// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile.hal;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

/**
 * Reads coarse Android hardware facts. Failures become "unknown" or false.
 * Coordinates, network names, and subscriber identities are not copied out.
 */
public final class AndroidHost {
    private AndroidHost() {}

    public static String snapshot(Context context) {
        return HalRegistry.snapshot(read(context), HalConfig.all());
    }

    public static HostFacts read(Context context) {
        HostFacts.Builder facts = HostFacts.builder();
        if (context == null) return facts.build();
        Context app = context.getApplicationContext();
        facts.airplane(airplane(app));
        facts.signalBars(signalBars(app));
        facts.packetData(false);
        facts.rat(radioTechnology(app));
        sensors(app, facts);
        facts.locationFresh(freshFix(app));
        PackageManager packages = app.getPackageManager();
        facts.cameraBack(packages.hasSystemFeature(PackageManager.FEATURE_CAMERA));
        facts.cameraFront(packages.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT));
        audio(app, facts);
        facts.wifiOn(wifi(app));
        facts.bluetoothOn(bluetooth());
        facts.nfcPresent(nfc(app));
        facts.vibrator(vibrator(app));
        facts.biometricHardware(biometric(packages));
        power(app, facts);
        display(app, facts);
        return LabOverride.read(app.getFilesDir().toPath().resolve("aios-lab.txt")).apply(facts.build());
    }

    private static boolean airplane(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** 0–4 from the host radio, or −1 when the reading is missing or not permitted. */
    private static int signalBars(Context context) {
        try {
            if (Build.VERSION.SDK_INT < 28) return -1;
            boolean phone = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
                    == PackageManager.PERMISSION_GRANTED;
            boolean basic = Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.READ_BASIC_PHONE_STATE")
                    == PackageManager.PERMISSION_GRANTED;
            if (!phone && !basic) return -1;
            TelephonyManager telephony = context.getSystemService(TelephonyManager.class);
            if (telephony == null) return -1;
            SignalStrength strength = telephony.getSignalStrength();
            if (strength == null) return -1;
            int level = strength.getLevel();
            return level >= 0 && level <= 4 ? level : -1;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    /** Coarse radio family only. Carrier names are not copied. */
    private static String radioTechnology(Context context) {
        try {
            if (Build.VERSION.SDK_INT < 24) return "unknown";
            boolean phone = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
                    == PackageManager.PERMISSION_GRANTED;
            boolean basic = Build.VERSION.SDK_INT >= 33
                    && context.checkSelfPermission("android.permission.READ_BASIC_PHONE_STATE")
                    == PackageManager.PERMISSION_GRANTED;
            if (!phone && !basic) return "unknown";
            android.telephony.TelephonyManager telephony =
                    context.getSystemService(android.telephony.TelephonyManager.class);
            if (telephony == null) return "unknown";
            int type = Build.VERSION.SDK_INT >= 30 ? telephony.getDataNetworkType() : telephony.getNetworkType();
            switch (type) {
                case android.telephony.TelephonyManager.NETWORK_TYPE_NR: return "nr";
                case android.telephony.TelephonyManager.NETWORK_TYPE_LTE: return "lte";
                case android.telephony.TelephonyManager.NETWORK_TYPE_UMTS:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSUPA:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSPA:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSPAP:
                    return "umts";
                case android.telephony.TelephonyManager.NETWORK_TYPE_GPRS:
                case android.telephony.TelephonyManager.NETWORK_TYPE_EDGE:
                case android.telephony.TelephonyManager.NETWORK_TYPE_GSM:
                    return "gsm";
                case android.telephony.TelephonyManager.NETWORK_TYPE_UNKNOWN:
                    return "none";
                default:
                    return "unknown";
            }
        } catch (RuntimeException unavailable) {
            return "unknown";
        }
    }

    private static void sensors(Context context, HostFacts.Builder facts) {
        try {
            SensorManager manager = context.getSystemService(SensorManager.class);
            if (manager == null) return;
            facts.accelerometer(present(manager, Sensor.TYPE_ACCELEROMETER));
            facts.gyroscope(present(manager, Sensor.TYPE_GYROSCOPE));
            facts.magnetometer(present(manager, Sensor.TYPE_MAGNETIC_FIELD));
            facts.barometer(present(manager, Sensor.TYPE_PRESSURE));
            facts.proximity(present(manager, Sensor.TYPE_PROXIMITY));
            facts.light(present(manager, Sensor.TYPE_LIGHT));
            facts.stepCounter(present(manager, Sensor.TYPE_STEP_COUNTER));
        } catch (RuntimeException unavailable) {
            // Leave the sensor bits false.
        }
    }

    private static boolean present(SensorManager manager, int type) {
        return manager.getDefaultSensor(type) != null;
    }

    private static boolean freshFix(Context context) {
        try {
            if (context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED
                    && context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) return false;
            LocationManager manager = context.getSystemService(LocationManager.class);
            if (manager == null) return false;
            Location best = null;
            for (String provider : manager.getProviders(true)) {
                Location fix = manager.getLastKnownLocation(provider);
                if (fix == null) continue;
                if (best == null || fix.getElapsedRealtimeNanos() > best.getElapsedRealtimeNanos()) best = fix;
            }
            if (best == null) return false;
            long ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - best.getElapsedRealtimeNanos()) / 1_000_000L;
            return ageMs >= 0 && ageMs <= 120_000L;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static void audio(Context context, HostFacts.Builder facts) {
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null) return;
            boolean mic = false;
            boolean speaker = false;
            for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_ALL)) {
                if (device.isSink()) speaker = true;
                if (device.isSource()) mic = true;
            }
            facts.microphone(mic);
            facts.speaker(speaker);
        } catch (RuntimeException unavailable) {
            // Leave both false.
        }
    }

    private static boolean wifi(Context context) {
        try {
            WifiManager wifi = context.getSystemService(WifiManager.class);
            return wifi != null && wifi.isWifiEnabled();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean bluetooth() {
        try {
            android.bluetooth.BluetoothAdapter adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean nfc(Context context) {
        try {
            return NfcAdapter.getDefaultAdapter(context) != null;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean vibrator(Context context) {
        try {
            android.os.Vibrator vibrator = context.getSystemService(android.os.Vibrator.class);
            return vibrator != null && vibrator.hasVibrator();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean biometric(PackageManager packages) {
        boolean fingerprint = packages.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
        boolean face = Build.VERSION.SDK_INT >= 29
                && packages.hasSystemFeature(PackageManager.FEATURE_FACE);
        return fingerprint || face;
    }

    private static void power(Context context, HostFacts.Builder facts) {
        try {
            BatteryManager battery = context.getSystemService(BatteryManager.class);
            if (battery != null) {
                int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                facts.batteryPercent(percent);
                facts.charging(battery.isCharging());
            }
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power != null) facts.powerSave(power.isPowerSaveMode());
        } catch (RuntimeException unavailable) {
            // Leave the power fields unknown.
        }
    }

    private static void display(Context context, HostFacts.Builder facts) {
        try {
            facts.brightness(Settings.System.getInt(context.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, -1));
            if (Build.VERSION.SDK_INT >= 26) {
                // Settings.Secure.NIGHT_DISPLAY_ACTIVATED is hidden on some stubs. Read the name.
                facts.nightDisplay(Settings.Secure.getInt(context.getContentResolver(),
                        "night_display_activated", 0) == 1);
            }
        } catch (RuntimeException unavailable) {
            // Leave brightness unknown.
        }
    }
}
