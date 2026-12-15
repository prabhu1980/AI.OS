// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.Settings;
import android.view.Display;
import android.widget.Toast;
import java.util.Locale;

/** Reads supported diagnostics. Changes are made by the device owner in Settings. */
final class DeveloperCheck {
    private DeveloperCheck(){}
    private static String limits(Activity a) {
        switch(Setup.phantom(a)) {
            case ON: return "Child process limit detected";
            case ADB: return "Process setting previously confirmed by user";
            case OFF: return "Child process monitor off";
            default: return "No extra child process check needed";
        }
    }
    static String summary(Activity a) {
        try {
            Display d=a.getWindowManager().getDefaultDisplay();
            float hz=d.getRefreshRate(),peak=hz;
            for(Display.Mode mode:d.getSupportedModes()) {
                if(mode.getPhysicalWidth()==d.getMode().getPhysicalWidth()
                    &&mode.getPhysicalHeight()==d.getMode().getPhysicalHeight())
                    peak=Math.max(peak,mode.getRefreshRate());
            }
            return String.format(Locale.getDefault(),"Display %.0f Hz  ·  Peak %.0f Hz\n%s",hz,peak,limits(a));
        }catch(RuntimeException ignored){return "Display or process limits unavailable";}
    }
    static void show(Activity a) {
        String detail=summary(a);
        boolean enabled=false;
        try {
            enabled=Setup.developerOptions(a);
            boolean kills=Settings.Global.getInt(a.getContentResolver(),Settings.Global.ALWAYS_FINISH_ACTIVITIES,0)!=0;
            detail+="\n\nDeveloper options "+(enabled?"enabled":"disabled")+". "+
                (kills?"Turn off “Don’t keep activities” to avoid losing your place when switching apps. ":"")+
                "Keep Background process limit at Standard. If Android stops iOS during startup, check the setup guide. Process limits affect the whole phone.";
        }catch(RuntimeException ignored){detail+="\nSome settings are unavailable on this phone.";}
        final String action=enabled?Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS:Settings.ACTION_DISPLAY_SETTINGS;
        new AlertDialog.Builder(a).setTitle("Performance checks").setMessage(detail)
            .setNegativeButton("Close",null)
            .setPositiveButton(enabled?"Developer options":"Display settings",(d,w)->{
                try{a.startActivity(new Intent(action));}
                catch(ActivityNotFoundException|SecurityException e){
                    Toast.makeText(a,"Open your phone’s settings directly.",Toast.LENGTH_SHORT).show();
                }
            }).show();
    }
}
