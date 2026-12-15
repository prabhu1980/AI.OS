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
        LinearLayout controls=new LinearLayout(a);
        controls.setGravity(Gravity.CENTER);
        if(MainActivity.hasPip(a)){
            Button floating=action(a,controls,ink,"Float iOS");
            floating.setOnClickListener(v->{dismiss.run();a.floatSession();});
        }
        Button side=action(a,controls,ink,"Hold side");
        side.setContentDescription("Press and hold the iOS side button");
        side.setFilterTouchesWhenObscured(true);
        // Tap, long press and accessibility activation all send one bounded hold.
        side.setOnClickListener(v->{if(v.hasWindowFocus()&&v.isShown())a.holdSideButton(dismiss);});
        side.setOnLongClickListener(View::performClick);
        box.addView(controls,new LinearLayout.LayoutParams(-1,-2));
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

    private static Button action(MainActivity a,LinearLayout row,int ink,String label){
        float scale=a.getResources().getDisplayMetrics().density;
        int gap=Math.round(4*scale);
        Button button=new Button(a);
        button.setText(label);button.setAllCaps(false);
        button.setTextColor(ink);button.setTextSize(13);
        button.setMinWidth(0);button.setMinHeight(Math.round(48*scale));
        button.setPadding(gap,gap,gap,gap);
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(0x338f99a8);shape.setCornerRadius(17*scale);
        button.setBackgroundTintList(null);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x4479b5ff),shape,null));
        LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-2,1);
        cell.setMargins(gap,gap,gap,gap);
        row.addView(button,cell);
        return button;
    }
}
