// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Network;
import android.media.AudioDeviceCallback;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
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
        String battery = BluetoothAccessory.status();
        return network(context) + "\n" + GuestAudio.description(context)
                + (battery == null || battery.isEmpty() ? "" : "\n" + battery);
    }

    static String network(Context context) {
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
            String state = active.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ? "online" : "limited";
            if (Build.VERSION.SDK_INT >= 28 && !active.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED))
                state = "suspended";
            return transport + " · " + state + (active.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? "" : " · metered");
        } catch (SecurityException denied) {
            return "Network unknown";
        }
    }

    // Re-read the default route after Android has committed a switch. The network
    // and audio callbacks can arrive in bursts and on different binder threads.
    private static final CopyOnWriteArraySet<Watch> observers = new CopyOnWriteArraySet<>();
    static void changed() { for(Watch w:observers) w.enqueue(); }
    static final class Watch implements AutoCloseable {
        private final Handler handler=new Handler(Looper.getMainLooper());
        private final Runnable render;
        private final ConnectivityManager network;
        private final AudioManager audio;
        private final ConnectivityManager.NetworkCallback route=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network n){enqueue();}
            @Override public void onLost(Network n){enqueue();}
            @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){enqueue();}
        };
        private final AudioDeviceCallback outputs=new AudioDeviceCallback(){
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d){enqueue();}
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d){enqueue();}
        };
        Watch(Context context,Runnable changed){
            Context app=context.getApplicationContext();
            render=()->{if(observers.contains(this))changed.run();};
            network=app.getSystemService(ConnectivityManager.class);
            audio=app.getSystemService(AudioManager.class);
            observers.add(this);
            try{if(network!=null)network.registerDefaultNetworkCallback(route,handler);}catch(RuntimeException ignored){}
            try{if(audio!=null)audio.registerAudioDeviceCallback(outputs,handler);}catch(RuntimeException ignored){}
        }
        void enqueue(){
            handler.removeCallbacks(render);
            if(observers.contains(this))handler.postDelayed(render,180);
        }
        @Override public void close(){
            if(!observers.remove(this))return;
            handler.removeCallbacks(render);
            try{if(network!=null)network.unregisterNetworkCallback(route);}catch(RuntimeException ignored){}
            try{if(audio!=null)audio.unregisterAudioDeviceCallback(outputs);}catch(RuntimeException ignored){}
        }
    }

    static void wifi(Activity activity) {
        if(Build.VERSION.SDK_INT>=29 && open(activity,Settings.Panel.ACTION_WIFI))return;
        settings(activity,Settings.ACTION_WIFI_SETTINGS);
    }
    static void mobile(Activity activity) {
        if(Build.VERSION.SDK_INT>=29 && open(activity,Settings.Panel.ACTION_INTERNET_CONNECTIVITY))return;
        if(!open(activity,Settings.ACTION_DATA_ROAMING_SETTINGS)) settings(activity,Settings.ACTION_WIRELESS_SETTINGS);
    }
    static void bluetooth(Activity activity) {
        if(!open(activity,Settings.ACTION_BLUETOOTH_SETTINGS))settings(activity,Settings.ACTION_WIRELESS_SETTINGS);
    }
    static void audio(Activity activity){
        ArrayList<AudioDeviceInfo> connected=new ArrayList<>();
        ArrayList<String> items=new ArrayList<>();
        items.add("Follow Android");
        int selected=0;
        try{
            AudioManager audio=activity.getSystemService(AudioManager.class);
            if(audio!=null)for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
                if(!GuestAudio.bluetooth(d))continue;
                connected.add(d);
                CharSequence name=d.getProductName();
                items.add(name==null||name.toString().trim().isEmpty()?"Bluetooth audio":name.toString());
                if(GuestAudio.preferred()==d.getId())selected=connected.size();
            }
        }catch(RuntimeException ignored){}
        items.add("Connect Bluetooth device");
        items.add("Android audio controls");
        new AlertDialog.Builder(activity).setTitle("iOS audio output")
            .setSingleChoiceItems(items.toArray(new String[0]),selected,(dialog,i)->{
                dialog.dismiss();
                if(i==connected.size()+1) bluetooth(activity);
                else if(i==connected.size()+2) systemAudio(activity);
                else{
                    GuestAudio.prefer(i==0?0:connected.get(i-1).getId());
                    changed();
                    Toast.makeText(activity,i==0?"Following Android output":
                        "Bluetooth requested for iOS playback",Toast.LENGTH_SHORT).show();
                }
            }).setNegativeButton("Cancel",null).show();
    }

    private static void systemAudio(Activity activity) {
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
