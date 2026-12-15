// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The guest never sees a list of Android packages. Resolve saved launchers
 * locally and launch only after a tap on the Android session menu. */
final class SessionDock {
    private SessionDock(){}
    static void add(MainActivity a,LinearLayout box,int ink,Runnable dismiss){
        Set<String> selected=a.getSharedPreferences("launcher",Context.MODE_PRIVATE)
            .getStringSet("pins",Collections.emptySet());
        int unit=Math.round(48*a.getResources().getDisplayMetrics().density);
        Button floating=new Button(a);
        floating.setText("Float iOS");floating.setAllCaps(false);
        floating.setTextColor(ink);floating.setMinHeight(unit);
        floating.setOnClickListener(v->{dismiss.run();a.floatSession();});
        if(MainActivity.hasPip(a))box.addView(floating,new LinearLayout.LayoutParams(-1,-2));
        if(selected.isEmpty())return;
        PackageManager pm=a.getPackageManager();
        int count=0;
        LinearLayout row=null;
        for(String id:new TreeSet<>(selected)){
            ComponentName dest=ComponentName.unflattenFromString(id);
            if(dest==null||a.getPackageName().equals(dest.getPackageName()))continue;
            try {
                ActivityInfo info=pm.getActivityInfo(dest,0);
                if(!info.enabled||!info.exported||!info.applicationInfo.enabled)continue;
                Intent check=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(dest.getPackageName());
                boolean launcher=false;
                for(ResolveInfo entry:pm.queryIntentActivities(check,0))
                    if(entry.activityInfo!=null&&dest.getClassName().equals(entry.activityInfo.name))launcher=true;
                if(!launcher)continue;
                Drawable icon=info.loadIcon(pm);
                String label=info.loadLabel(pm).toString();
                if(count%3==0){
                    row=new LinearLayout(a); row.setGravity(Gravity.CENTER);
                    box.addView(row);
                }
                ImageButton app=new ImageButton(a);
                app.setImageDrawable(icon);app.setContentDescription("Open "+label);
                app.setTooltipText(label);app.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int inset=unit/6;app.setPadding(inset,inset,inset,inset);
                app.setBackgroundResource(android.R.drawable.list_selector_background);
                app.setOnClickListener(v->{
                    dismiss.run();
                    try{
                        a.startActivity(Intent.makeMainActivity(dest)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                    }catch(RuntimeException unavailable){
                        Toast.makeText(a,"App is unavailable. Check your pins.",Toast.LENGTH_SHORT).show();
                    }
                });
                row.addView(app,unit,unit);
                if(++count==8)break;
            }catch(PackageManager.NameNotFoundException|RuntimeException absent){/* stale pin */}
        }
    }
}
