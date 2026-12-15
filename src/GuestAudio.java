// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.content.Context;
import android.media.*;
import android.os.Handler;
import android.os.Looper;

/** Bind the preference only to the guest media track. Android keeps its normal
 * call, notification, headset and system routing policy. No MAC or name stored. */
final class GuestAudio {
    private static AudioTrack current;
    private static AudioManager manager;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static volatile int preferredId;
    private static final AudioRouting.OnRoutingChangedListener listener = routing -> Connections.changed();
    private static final AudioDeviceCallback devices = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { update(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { update(); }
    };

    static boolean bluetooth(AudioDeviceInfo device) {
        if (device==null || !device.isSink()) return false;
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_BROADCAST:
            case AudioDeviceInfo.TYPE_HEARING_AID: return true;
            default: return false;
        }
    }
    private static AudioDeviceInfo sink(AudioManager m,int id) {
        if(m==null)return null;
        for(AudioDeviceInfo d:m.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if(bluetooth(d)&&(id==0||id==d.getId()))return d;
        return null;
    }
    static synchronized void attach(Context c, AudioTrack track) {
        if(current!=null)detach(current);
        current=track;
        manager=c.getSystemService(AudioManager.class);
        try {
            track.addOnRoutingChangedListener(listener,UI);
            if(manager!=null) manager.registerAudioDeviceCallback(devices,UI);
        }catch(RuntimeException ignored){}
        update();
    }
    static synchronized void detach(AudioTrack track) {
        if(current!=track)return;
        try{track.removeOnRoutingChangedListener(listener);}catch(RuntimeException ignored){}
        try{if(manager!=null)manager.unregisterAudioDeviceCallback(devices);}catch(RuntimeException ignored){}
        current=null;manager=null;
        Connections.changed();
    }
    static synchronized void prefer(int id) { preferredId=id;update(); }
    static synchronized int preferred(){return preferredId;}
    private static synchronized void update(){
        if(current==null)return;
        try{
            AudioDeviceInfo d=preferredId==0?null:sink(manager,preferredId);
            if(d==null)preferredId=0;
            if(!current.setPreferredDevice(d))preferredId=0;
        }catch(RuntimeException unavailable){preferredId=0;}
        Connections.changed();
    }
    static synchronized String description(Context c){
        try{
            AudioManager m=c.getSystemService(AudioManager.class);
            AudioDeviceInfo actual=current==null?null:current.getRoutedDevice();
            if(bluetooth(actual))return "iOS audio · Bluetooth";
            if(actual!=null&&actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                return "iOS audio · Phone speaker";
            if(actual!=null)return "iOS audio · Other output";
            if(sink(m,0)!=null)return "Bluetooth audio available";
            return "No Bluetooth audio connected";
        }catch(RuntimeException unavailable){return "Audio route unavailable";}
    }
}
