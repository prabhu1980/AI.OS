// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRouter2;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

/** The guest uses Android networking and normal media routing. No radio or pairing privileges. */
final class Connections {
    private Connections() {}

    static String summary(Context context) {
        return network(context) + " · " + bluetoothAudio(context);
    }

    private static String network(Context context) {
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            if (manager == null) return "Network unknown";
            NetworkCapabilities active = manager.getNetworkCapabilities(manager.getActiveNetwork());
            if (active == null) return "Offline";
            String transport = active.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "VPN"
                    : active.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                    : active.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Mobile data"
                    : active.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet"
                    : "Network";
            if (active.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
                return transport + " needs sign-in";
            return active.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ? transport + " online" : transport + " limited";
        } catch (SecurityException denied) {
            return "Network unknown";
        }
    }

    // An available sink need not be the selected sink. Never expose paired device names.
    private static String bluetoothAudio(Context context) {
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null) return "Audio unknown";
            for (AudioDeviceInfo sink : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                switch (sink.getType()) {
                    case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                    case AudioDeviceInfo.TYPE_BLE_HEADSET:
                    case AudioDeviceInfo.TYPE_BLE_SPEAKER:
                    case AudioDeviceInfo.TYPE_BLE_BROADCAST:
                    case AudioDeviceInfo.TYPE_HEARING_AID:
                        return "Bluetooth audio available";
                    default: break;
                }
            }
            return "No Bluetooth audio output";
        } catch (SecurityException denied) {
            return "Audio unknown";
        }
    }

    static void wifi(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29 && open(activity, Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) return;
        settings(activity, Settings.ACTION_WIFI_SETTINGS);
    }

    static void bluetooth(Activity activity) {
        settings(activity, Settings.ACTION_BLUETOOTH_SETTINGS);
    }

    static void audio(Activity activity) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                if (MediaRouter2.getInstance(activity).showSystemOutputSwitcher()) return;
            } catch (SecurityException | IllegalStateException ignored) {
                // Some OEMs disable media routing. Keep local volume controls available.
            }
        }
        if (Build.VERSION.SDK_INT >= 29 && open(activity, Settings.Panel.ACTION_VOLUME)) return;
        settings(activity, Settings.ACTION_SOUND_SETTINGS);
    }

    private static void settings(Activity activity, String action) {
        if (!open(activity, action) && !open(activity, Settings.ACTION_SETTINGS))
            Toast.makeText(activity, R.string.bridge_settings_missing, Toast.LENGTH_LONG).show();
    }

    private static boolean open(Activity activity, String action) {
        try {
            activity.startActivity(new Intent(action));
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }
}
