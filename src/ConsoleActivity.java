// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.*;
import android.content.*;
import android.content.ClipboardManager;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Android entry and foreground review surface. The actual iOS screen is MainActivity. */
public final class ConsoleActivity extends Activity {
    private static final int HOME=0, SYNC=1, PHONE=2, DEVICE=3, FILES=4, APPS=5, HARDWARE=6, ABOUT=7, TEXT=8, SETUP=9, FACETIME=10, SUPPORT=11;
    private static final String[] TITLES={"AIOS","Sync","Phone & messages","Device","Files","Apps","Hardware","About AIOS","Text actions","Start here","FaceTime","Compatibility"};
    private static final int MATCH=-1, WRAP=-2, BLUE=0xff2856d6;
    private static final String OPEN="dev.aios.mobile.OPEN";
    private int page, background, ink, dim, surface, accent, tint;
    private boolean dark, welcome, autoStarted;
    private int gutter;
    private BootAnimation.Mark mark;
    private String draft="";
    private LinearLayout content;
    private ScrollView scroll;
    private PhonePanel phone;
    private HardwarePanel hardware;
    private int hardwarePage=HardwarePages.DEFAULT, compatTab=ConsoleTabs.COMPAT_DEFAULT;
    private FilePanel files;
    private FirstRun first;
    private Connections.Watch monitor;
    private String invitation;
    private TextView linkState;
    private static final String PICK_FROM_GUEST="dev.aios.mobile.GUEST_FILES";
    private TextView routes, resources, conditions, policy, result, developer, clipboard;
    private final BootDiagnostics diagnostics = new BootDiagnostics();
    private EditText editor;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable classify = this::suggest;

    static void fromPanel(MainActivity a,String item) {
        switch(item) {
            case "Files": open(a,FILES,null); break;
            case "Mobile data": Connections.mobile(a); break;
            case "Bluetooth": Connections.bluetooth(a); break;
            case "Apps": open(a,APPS,null); break;
            case "Device": open(a,DEVICE,null); break;
            default: open(a,SYNC,null);
        }
    }
    static void openBridge(Context c,String text) {open(c,text==null?SYNC:TEXT,text);}
    // Only the validated, focused guest mailbox invokes this entry point. Exported
    // Android intents cannot trigger system actions, replace the clipboard or grant access.
    static void request(MainActivity a,String action,String target,String body) {
        if(!a.hasWindowFocus()||a.isFinishing()||a.isDestroyed())return;
        KeyguardManager lock=a.getSystemService(KeyguardManager.class);
        if(lock==null||lock.isKeyguardLocked())return;
        try {
            switch(action) {
                case "call": SimCall.review(a,target); break;
                case "files":
                    a.startActivity(new Intent(a,ConsoleActivity.class).setAction(PICK_FROM_GUEST)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    break;
                case "browse": AndroidLibrary.request(a,target); break;
                case "battery": BluetoothAccessory.choose(a); break;
                case "mobile": Connections.mobile(a); break;
                case "dial": case "sms": PhonePanel.openGuest(a,action,target,body); break;
                case "apps": open(a,APPS,null); break;
                case "wifi": Connections.wifi(a); break;
                case "bluetooth": Connections.bluetooth(a); break;
                case "audio": Connections.audio(a); break;
                case "web":
                    if("facetime.apple.com".equalsIgnoreCase(Uri.parse(target).getHost())){
                        open(a,FACETIME,FaceTimeInvite.find(target));break;
                    }
                    SmartActions.Suggestion link=SmartActions.suggest(target);
                    if("web".equals(link.kind)&&target.equals(link.target))PhonePanel.dispatch(a,link);
                    break;
                case "share": a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT,body),"Share from iOS")); break;
                case "clipboard":
                    if(GuestClipboard.liveEnabled(a)){
                        a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("AIOS",body));
                        if(Build.VERSION.SDK_INT<33) Toast.makeText(a,"Copied to Android",Toast.LENGTH_SHORT).show();
                    }else openBridge(a,body);
                    break;
            }
        } catch(ActivityNotFoundException|SecurityException unavailable) {
            Toast.makeText(a,"Android could not open that action.",Toast.LENGTH_SHORT).show();
        }
    }
    private static void open(Context c,int page,String text) {
        Intent i=new Intent(c,ConsoleActivity.class).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("page",page).putExtra("text",text);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    @Override protected void onCreate(Bundle state) {
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        if (dark) setTheme(R.style.ConsoleDark);
        super.onCreate(state);
        // A verified, configured upgrade starts in the existing runtime. Avoid
        // constructing the launcher or flashing it behind the guest.
        if(state==null && direct(getIntent())) {
            autoStarted=true;
            launch();finish();return;
        }
        background=dark?0xff080b11:0xfff3f5f9;
        ink=dark?0xfff5f7ff:0xff10182c;
        dim=dark?0xffb4bfd5:0xff4e5c74;
        surface=dark?0xff151a23:Color.WHITE;
        accent=dark?0xffa7c5ff:BLUE;
        tint=dark?0xff202f4b:0xffe6edff;
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        if(!dark) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        // Drafts are held in this task only. Never include them in Recents images.
        if(Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false);
        LinearLayout root=column();
        root.setBackgroundColor(background);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        FrameLayout center=new FrameLayout(this);
        content=column();
        content.setClipToPadding(false);
        int width=getResources().getConfiguration().screenWidthDp;
        gutter=dp(width<378?16:22);
        content.setPadding(gutter,dp(14),gutter,dp(24));
        center.addView(content,new FrameLayout.LayoutParams(width>630?dp(630):MATCH,WRAP,Gravity.CENTER_HORIZONTAL));
        scroll.addView(center);
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
        setContentView(root);
        phone=new PhonePanel(this,dark);
        files=new FilePanel(this,dark);
        if(Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);
        if(state!=null) {
            draft=state.getString("draft","");
            phone.fill(state.getString("number",""),state.getString("message",""));
            files.restore(state);
            hardwarePage=HardwarePages.clamp(state.getInt("hardwarePage",HardwarePages.DEFAULT));
            compatTab=ConsoleTabs.clampCompat(state.getInt("compatTab",ConsoleTabs.COMPAT_DEFAULT));
            render(state.getInt("page",HOME));
        } else accept(getIntent());
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        if(autoStarted){super.onSaveInstanceState(b);return;}
        b.putInt("page",page); b.putString("draft",draft);
        if(hardware!=null) hardwarePage=hardware.page();
        b.putInt("hardwarePage",hardwarePage); b.putInt("compatTab",compatTab);
        b.putString("number",phone.number()); b.putString("message",phone.body());
        files.save(b);
        super.onSaveInstanceState(b);
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if(direct(i)) launch(); else if(!Intent.ACTION_MAIN.equals(i.getAction()))accept(i);
    }
    private boolean direct(Intent i){
        return Intent.ACTION_MAIN.equals(i.getAction())&&prefs().getBoolean("direct",true)
            && Kernel.hasFirmware(this)&&!Setup.needed(this)&&supported();
    }
    private void accept(Intent i) {
        try {
            String action=i.getAction();
            if(PICK_FROM_GUEST.equals(action)){
                render(FILES);
                if(Kernel.started()&&!Kernel.ended())files.pick();
            }else if (OPEN.equals(action)) {
                int dest=i.getIntExtra("page",HOME);
                if(dest<0||dest>=TITLES.length) dest=HOME;
                String text=i.getStringExtra("text");
                if(text!=null && text.length()>16384)throw new IllegalArgumentException();
                if(dest==FACETIME){invitation=FaceTimeInvite.find(text);scrub(i);}
                if(dest==TEXT && text!=null)receive(text);else render(dest);
            } else if(Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)
                    ||Intent.ACTION_PROCESS_TEXT.equals(action)) {
                String value=GuestRequests.incomingDraft(i);
                if(value!=null && !i.hasExtra(Intent.EXTRA_STREAM)){
                    if(value.toLowerCase(Locale.ROOT).contains("facetime.apple.com")){
                        invitation=FaceTimeInvite.find(value);scrub(i);render(FACETIME);
                    }else receive(value);
                }
                else if(i.hasExtra(Intent.EXTRA_STREAM) || (i.getClipData()!=null &&
                        i.getClipData().getItemCount()>0 && i.getClipData().getItemAt(0).getUri()!=null)) {
                    render(FILES); files.accept(i);
                } else { render(TEXT); notice("Share a file or up to 16 KiB of plain text."); }
            } else {
                render(HOME);
            }
        } catch(RuntimeException invalid) {
            render(HOME); notice("Could not open that request. Try sharing the item again.");
        }
    }
    private void scrub(Intent i){
        i.replaceExtras((Bundle)null);i.setClipData(null);i.setData(null);
        setIntent(new Intent(this,ConsoleActivity.class));
    }
    private void receive(String text) {
        render(TEXT);
        replace(!draft.isEmpty()&&!text.equals(draft),()->{draft=text; editor.setText(text);});
    }
    private void replace(boolean ask,Runnable use) {
        if(!ask) {use.run();return;}
        new AlertDialog.Builder(this).setTitle("Replace your draft?")
            .setMessage("Keep your current text or replace it with the incoming draft.")
            .setNegativeButton("Keep",null).setPositiveButton("Replace",(d,w)->use.run()).show();
    }
    private SharedPreferences prefs(){return getSharedPreferences("console",0);}
    private boolean supported() {
        String arch=System.getProperty("os.arch","");
        return ("aarch64".equals(arch)||"arm64".equals(arch)) && Setup.checkCpu().missingRequired==null
            && new File(getApplicationInfo().nativeLibraryDir,"libikernel.so").isFile();
    }
    private void launch() {
        if(!supported()) {requirements();return;}
        startActivity(new Intent(this,MainActivity.class).addFlags(
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    private void requirements() {
        String reason=supported()?"The setup guide checks this phone before download.":
            "This environment cannot start native iOS. Use the ARM64 build on a physical ARM64 phone with LSE atomics.";
        new AlertDialog.Builder(this).setTitle("iPhone 14 profile").setMessage(reason+
            "\n\nAim for 8 GB of RAM or more and 50 GB free for setup. The guide checks the kernel and GPU. Firmware is separate and subject to Apple’s licence.")
            .setPositiveButton("Close",null).setNeutralButton("View device",(d,w)->render(DEVICE)).show();
    }
    @Override public void onBackPressed(){back();}
    private void back() {
        if(page==HOME) { finish();return; }
        if(page==HARDWARE) render(DEVICE);
        else if(page==TEXT) render(SYNC);
        else if(Kernel.started()&&!Kernel.ended()) launch();
        else render(HOME);
    }
    @Override protected void onActivityResult(int req,int code,Intent data) {
        super.onActivityResult(req,code,data);
        if(AndroidLibrary.picked(this,req,code,data)){render(FILES);return;}
        if(req==0x4103 && code==RESULT_OK && data!=null && data.getData()!=null
            && AndroidLibrary.uses(this,data.getData())) {
            notice("Select a different folder for two-way sync.");return;
        }
        if(!files.picked(req,code,data) && !phone.picked(req,code,data)) InstallActivity.picked(this,req,code,data);
    }
    @Override public void onRequestPermissionsResult(int req,String[] perms,int[] results) {
        super.onRequestPermissionsResult(req,perms,results);
        CarrierSms.permission(this,req,results);
        BluetoothAccessory.permission(this,req,results);
        if(hardware!=null) hardware.permission(req,results);
    }
    @Override protected void onResume(){super.onResume();if(autoStarted)return;diagnostics.resume();FolderSync.resume(this);monitor=new Connections.Watch(this,this::refresh);refresh();}
    @Override protected void onPause(){if(monitor!=null){monitor.close();monitor=null;}FolderSync.pause(this);if(!autoStarted)diagnostics.pause();if(hardware!=null)hardware.stop();super.onPause();}
    @Override protected void onStop(){BluetoothAccessory.stop(this);super.onStop();}
    @Override protected void onDestroy(){BluetoothAccessory.stop(this);FolderSync.pause(this);handler.removeCallbacksAndMessages(null);super.onDestroy();}
    private void refresh() {
        if(first!=null)first.refresh();
        if(hardware!=null){
            if(page==HARDWARE) hardware.resume();
            else hardware.sync();
        }
        if(linkState!=null)linkState.setText(GuestRequests.status(this));
        if(clipboard!=null)clipboard.setText(GuestClipboard.liveStatus(this));
        if(developer!=null)developer.setText(DeveloperCheck.summary(this));
        if(routes!=null) routes.setText(Connections.summary(this));
        if(resources!=null) resources.setText(Performance.resources(this));
        if(policy!=null) policy.setText(Performance.summary(this));
        if(conditions!=null) conditions.setText(Performance.conditions(this));
    }
    private void render(int dest) {
        if(hardware!=null){hardwarePage=hardware.page();hardware.stop();}
        handler.removeCallbacks(classify);
        if(getCurrentFocus()!=null) getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(getCurrentFocus().getWindowToken(),0);
        linkState=null;first=null;mark=null;developer=clipboard=routes=resources=policy=conditions=result=null;
        editor=null;
        page=dest;
        content.removeAllViews();
        content.setPadding(gutter,dp(page==HOME?0:10),gutter,dp(22));
        getWindow().setStatusBarColor(page==HOME?0xff050b1d:background);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR|(page==HOME?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR));
        if(page!=HOME) {
            LinearLayout header=horizontal();
            header.addView(icon(18,"Back",false,v->back()));
            TextView title=label(TITLES[page],22,ink,true);
            if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
            header.addView(title,new LinearLayout.LayoutParams(0,WRAP,1));
            header.addView(icon(0,"Home",false,v->render(HOME)));
            add(header,0);
            if(Kernel.started()&&!Kernel.ended())add(button("Return to iOS",true,v->launch()),8);
        }
        switch(page) {
            case HOME: home(); break;
            case SYNC: sync(); break;
            case TEXT: textActions(); break;
            case SETUP: first=new FirstRun(this,dark,this::launch);add(first.view(),12);break;
            case FACETIME: add(new FaceTime(this,dark,invitation).view(),12);invitation=null;break;
            case SUPPORT: compatibility();break;
            case PHONE: add(phone.view(),16); break;
            case FILES: add(AndroidLibrary.control(this,dark),12);add(files.view(),12);break;
            case APPS: add(new AppsPanel(this,dark).view(),16); break;
            case DEVICE: device(); break;
            case HARDWARE:
                hardware=new HardwarePanel(this,dark,hardwarePage); add(hardware.view(),8); break;
            case ABOUT: about(); break;
        }
        refresh();
        scroll.scrollTo(0,0);
        if(!welcome&&mark!=null){welcome=true;mark.play();}
        if(BootAnimation.enabled()&&page!=HOME){
            content.setAlpha(.5f);content.animate().alpha(1).setDuration(150).start();
        } else {content.animate().cancel();content.setAlpha(1);}
        if(Build.VERSION.SDK_INT>=28) scroll.setAccessibilityPaneTitle(TITLES[dest]);
    }
    private LinearLayout horizontal(){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private ImageButton icon(int kind,String name,boolean night,View.OnClickListener click){
        ImageButton b=new ImageButton(this);
        b.setImageDrawable(new Glyph(kind,night?Color.WHITE:ink,dp(23)));
        b.setContentDescription(name);b.setTooltipText(name);
        b.setBackground(ripple(night?0x20b6d0fe:Color.TRANSPARENT,24));
        b.setMinimumWidth(dp(48));b.setMinimumHeight(dp(48));b.setOnClickListener(click);
        return b;
    }
    private void shortcut(LinearLayout tray,int glyph,int color,String name,View.OnClickListener click){
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);tile.setContentDescription(name);
        tile.setFocusable(true);tile.setBackground(ripple(Color.TRANSPARENT,19));
        ImageView image=new ImageView(this);
        image.setBackground(round(color,17));image.setImageDrawable(new Glyph(glyph,Color.WHITE,dp(25)));
        image.setScaleType(ImageView.ScaleType.CENTER);
        tile.addView(image,dp(51),dp(51));
        TextView title=label(name,14,ink,true);title.setGravity(Gravity.CENTER);title.setPadding(0,dp(6),0,0);
        tile.addView(title);tile.setOnClickListener(click);
        tile.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo n){
                super.onInitializeAccessibilityNodeInfo(v,n);n.setClassName(Button.class.getName());
            }
        });
        tray.addView(tile,new LinearLayout.LayoutParams(0,WRAP,1));
    }
    private void home() {
        boolean arm=supported(), installed=Kernel.hasFirmware(this);
        boolean ready=installed&&!Setup.needed(this);
        LinearLayout hero=column();
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xff050b1d,0xff101f3a,0xff163768});
        float r=dp(34);
        gradient.setCornerRadii(new float[]{0,0,0,0,r,r,r,r});hero.setBackground(gradient);
        hero.setPadding(gutter,dp(10),gutter,dp(22));
        LinearLayout line=horizontal();
        TextView name=label("AIOS",25,Color.WHITE,true);name.setLetterSpacing(.06f);
        if(Build.VERSION.SDK_INT>=28)name.setAccessibilityHeading(true);
        line.addView(name,new LinearLayout.LayoutParams(0,WRAP,1));
        line.addView(icon(7,"About AIOS",true,v->render(ABOUT)));
        View gap=new View(this);line.addView(gap,dp(10),1);
        line.addView(icon(12,"Device",true,v->render(DEVICE)));
        hero.addView(line);
        mark=new BootAnimation.Mark(this);
        hero.addView(mark,new LinearLayout.LayoutParams(MATCH,dp(getResources().getConfiguration().screenHeightDp<700?108:144)));
        TextView version=label("iOS "+Device.PHONE.version,28,Color.WHITE,true);
        version.setGravity(Gravity.CENTER);hero.addView(version);
        TextView detail=label("iPhone 14  ·  "+(!arm?"Requires ARM64":ready?"Installed":installed?"Finish setup":"ARM64"),15,0xffc5d7ee,false);
        detail.setGravity(Gravity.CENTER);hero.addView(detail,params(3));
        String action=!arm?"Check requirements":!installed?"Set up iOS":!ready?"Continue setup":
            Kernel.started()&&!Kernel.ended()?"Return to iOS":"Open iOS";
        TextView go=button(action,true,v->{if(!ready&&arm)render(SETUP);else launch();});
        go.setTextColor(0xff14284b);go.setBackground(ripple(0xffeff6ff,18));
        go.setCompoundDrawablesWithIntrinsicBounds(null,null,new Glyph(19,0xff14284b,dp(21)),null);
        go.setPadding(dp(40),dp(9),dp(18),dp(9));
        hero.addView(go,params(19));
        LinearLayout.LayoutParams lp=params(0);lp.leftMargin=lp.rightMargin=-gutter;content.addView(hero,lp);
        LinearLayout tray=horizontal();add(tray,24);
        shortcut(tray,1,0xff008454,"AIOS Link",v->render(SYNC));
        shortcut(tray,13,0xff1669d3,"Start here",v->render(SETUP));
        boolean wrap=getResources().getConfiguration().fontScale>1.12f||getResources().getConfiguration().screenWidthDp<356;
        if(wrap){tray=horizontal();add(tray,12);}
        shortcut(tray,5,0xff6749d1,"Apps",v->render(APPS));
        shortcut(tray,4,0xff096f99,"Files",v->render(FILES));
        LinearLayout phone=card();
        add(phone,18);
        tilePair(phone,8,"Network & devices",()->render(DEVICE),7,"Compatibility",()->render(SUPPORT));
        credit();
    }
    private void credit(){
        TextView stamp=label("",14,dim,false);stamp.setGravity(Gravity.CENTER);
        Signature.apply(stamp);add(stamp,22);
    }
    private void sync(){
        linkState=label("",16,ink,true);add(linkState,12);
        Switch live=new Switch(this);
        live.setText("Live Clipboard");live.setTextSize(19);live.setTextColor(ink);
        live.setChecked(GuestClipboard.liveEnabled(this));live.setMinHeight(dp(56));
        live.setOnCheckedChangeListener((v,on)->{
            GuestClipboard.setLiveEnabled(this,on);refresh();
        });
        add(live,18);
        clipboard=label("",15,accent,true);add(clipboard,4);
        add(label("Copy plain text and return to Link within a minute. iOS may ask for paste permission.",16,dim,false),10);
        add(MessagePreviews.control(this,dark),14);
        add(CarrierSms.control(this,dark),8);
        row(6,"FaceTime","Join an invitation in the browser",()->render(FACETIME));
        row(FILES,"Folder sync",FolderSync.enabled(this)?FolderSync.current(this):"Choose a shared folder",()->render(FILES));
        section("From Android");
        add(label("AIOS uses your active network and media output. Language, appearance, text size and clock format follow Android changes at iOS startup.",16,dim,false),8);
        row(12,"Device settings","Network, sound and performance",()->render(DEVICE));
        section("More actions");
        row(APPS,"Repair AIOS Link","Reinstall the bundled iOS app",()->render(APPS));
        row(16,"Text actions","On-device suggestions and clipboard tools",()->render(TEXT));
        row(PHONE,"Phone & messages","Draft with a contact or number",()->render(PHONE));
    }
    private void textActions(){
        editor=new EditText(this);
        editor.setTextColor(ink); editor.setHintTextColor(dim);editor.setTextSize(17);
        GradientDrawable field=round(surface,18);
        field.setStroke(dp(1),dark?0xff879bbd:0xff7485a5);
        editor.setBackground(field); editor.setPadding(dp(16),dp(14),dp(16),dp(14));
        editor.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        editor.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.setGravity(Gravity.TOP|Gravity.START);editor.setMinLines(3);editor.setMaxLines(7);
        editor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16384)});
        editor.setHint("Paste a number, message or link");editor.setText(draft);
        editor.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e) {
                draft=e.toString();handler.removeCallbacks(classify);
                if(result!=null)result.setVisibility(View.GONE);
                handler.postDelayed(classify,220);
            }
        });
        add(editor,14);
        LinearLayout pair=new LinearLayout(this);
        pair.addView(button("Paste",false,v->paste()),new LinearLayout.LayoutParams(0,WRAP,1));
        LinearLayout.LayoutParams middle=new LinearLayout.LayoutParams(0,WRAP,1);
        middle.setMargins(dp(6),0,dp(6),0);
        pair.addView(button("Copy",false,v->{
            if(!valid()) return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("AIOS",draft));
            notice("Copied to Android");
        }),middle);
        pair.addView(button("Clear",false,v->editor.setText("")),new LinearLayout.LayoutParams(0,WRAP,1));
        if(getResources().getConfiguration().fontScale>1.45f || getResources().getConfiguration().screenWidthDp<340) {
            pair.setOrientation(LinearLayout.VERTICAL);
            for(int i=0;i<pair.getChildCount();i++)pair.getChildAt(i).setLayoutParams(params(i==0?0:6));
        }
        add(pair,8);
        result=button("",false,v->{}); add(result,8);suggest();
        row(16,"Live clipboard","Automatic sharing with AIOS Link",()->render(SYNC));
        section("AIOS Link");
        add(label("For longer drafts, use the Link inbox in iOS. A new draft replaces the previous unread one.",15,dim,false),6);
        add(button("Send to Link inbox",false,v->deliver(v)),10);

        row(FILES,"Share a file","Open the two-way Files folder",()->render(FILES));
    }
    private void paste() {
        try {
            ClipData data=getSystemService(ClipboardManager.class).getPrimaryClip();
            CharSequence text=data==null||data.getItemCount()==0?null:data.getItemAt(0).getText();
            if(text==null||text.length()==0){notice("Copy plain text in Android first.");return;}
            if(text.length()>16384){notice("Choose up to 16 KiB of text.");return;}
            replace(!draft.isEmpty(),()->editor.setText(text.toString()));
        }catch(SecurityException e){notice("Clipboard access unavailable. Paste into the field directly.");}
    }
    private boolean valid() {
        if(draft.isEmpty()){editor.setError("Enter text first.");return false;}
        if(draft.getBytes(StandardCharsets.UTF_8).length>16384){editor.setError("Use up to 16 KiB of text.");return false;}
        return true;
    }
    private void deliver(View v) {
        if(!valid())return;
        String value=draft; v.setEnabled(false);
        new Thread(()->{
            boolean ok=GuestRequests.deliver(getApplicationContext(),value);
            runOnUiThread(()->{if(!isDestroyed()){
                v.setEnabled(true);
                notice(ok?"Draft placed in the Link inbox. Open AIOS Link in iOS to read it.":"Install and open AIOS Link in iOS, then retry.");
            }});
        },"AIOS inbox").start();
    }
    private void suggest() {
        if(result==null)return;
        if(draft.trim().isEmpty()){result.setVisibility(View.GONE);return;}
        SmartActions.Suggestion action=SmartActions.suggest(draft);
        result.setVisibility(View.VISIBLE);
        result.setText("share".equals(action.kind)?"Share with Android":"On-device AI  ·  "+action.label);
        result.setOnClickListener(v->{
            if(action.kind.equals("dial")||action.kind.equals("sms")){
                render(PHONE);
                replace(!phone.number().isEmpty()||!phone.body().isEmpty(),()->phone.fill(action.target,action.body));
            } else PhonePanel.dispatch(this,action);
        });
    }
    private void device() {
        LinearLayout connection=card();
        add(connection,12);
        connection.addView(label("Connection",16,ink,true));
        routes=label("",14,dim,false);connection.addView(routes,params(6));
        tilePair(connection,8,"Wi-Fi",()->Connections.wifi(this),3,"Mobile data",()->Connections.mobile(this));
        tilePair(connection,9,"Bluetooth",()->Connections.bluetooth(this),10,"Audio output",()->Connections.audio(this));
        tilePair(connection,9,"Accessory battery",()->BluetoothAccessory.choose(this),HARDWARE,"Hardware",()->render(HARDWARE));
        LinearLayout performance=card();
        add(performance,10);
        performance.addView(label("Performance",16,ink,true));
        resources=label("",14,dim,false);performance.addView(resources,params(6));
        conditions=label("",14,dim,false);performance.addView(conditions,params(4));
        policy=label("",15,ink,true);performance.addView(policy,params(6));
        String mode=Performance.mode(this);
        compactRow(performance,3,"Profile  ·  "+Character.toUpperCase(mode.charAt(0))+mode.substring(1),this::chooseMode);
        developer=label("",14,dim,false);
        compactRow(performance,12,"Developer options",()->DeveloperCheck.show(this));
        performance.addView(developer,params(4));
        compactRow(performance,7,"Session diagnostics",()->diagnostics.show(this));
        LinearLayout session=card();
        add(session,10);
        session.addView(label("Session",16,ink,true));
        Switch direct=new Switch(this);direct.setText("Open iOS after setup");direct.setTextColor(ink);
        direct.setTextSize(15);direct.setMinHeight(dp(48));direct.setChecked(prefs().getBoolean("direct",true));
        direct.setOnCheckedChangeListener((v,on)->prefs().edit().putBoolean("direct",on).apply());
        session.addView(direct,params(4));
        compactRow(session,SYNC,"Accessibility shortcut",()->
            external(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        compactRow(session,DEVICE,"Runtime settings",()->
            startActivity(new Intent(this,SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        compactRow(session,ABOUT,"About AIOS",()->render(ABOUT));
    }
    private void chooseMode() {
        String[] modes={"adaptive","responsive","manual"};
        String[] labels={"Adaptive\nReduce demand when RAM, heat or battery limits apply.",
                "Responsive\nRender at 2× for fewer pixels and keep high refresh when possible.",
                "Manual\nUse runtime settings. Android still enforces its limits."};
        int at=java.util.Arrays.asList(modes).indexOf(Performance.mode(this));
        new AlertDialog.Builder(this).setTitle("Next iOS boot").setSingleChoiceItems(labels,at,(d,i)->{
            Performance.setMode(this,modes[i]);d.dismiss();render(DEVICE);scroll.post(()->scroll.smoothScrollTo(0,resources.getTop()-dp(32)));
        }).setNegativeButton("Cancel",null).show();
    }
    private void compatibility(){
        add(compatTabs(),10);
        if(ConsoleTabs.showsOverview(compatTab)) {
            LinearLayout through=card();
            add(through,10);
            through.addView(label("Through Android",16,ink,true));
            through.addView(label("Link uses Android for calls, previews, Wi-Fi, data, Bluetooth and audio.",14,dim,false),params(6));
            compactRow(through,1,"AIOS Link",()->render(SYNC));
            compactRow(through,5,"Pinned Android apps",()->render(APPS));
            LinearLayout browser=card();
            add(browser,10);
            browser.addView(label("In the browser",16,ink,true));
            compactRow(browser,6,"FaceTime",()->render(FACETIME));
            LinearLayout simulated=card();
            add(simulated,10);
            simulated.addView(label("Simulated inside iOS",16,ink,true));
            simulated.addView(label("Apple Phone can place a simulated call with no audio and no SIM. Use AIOS Link for a real call.",14,dim,false),params(6));
            simulated.addView(label("Game Center can start. Sign-in and scores stay unavailable. A captured photo is not verified.",14,dim,false),params(6));
        } else {
            LinearLayout unavailable=card();
            add(unavailable,10);
            unavailable.addView(label("Unavailable in native iOS",16,ink,true));
            unavailable.addView(label("Carrier SMS, iMessage, native FaceTime, iCloud sync, App Store downloads and Apple Watch pairing.",14,ink,false),params(6));
            unavailable.addView(label("Apple Account sign-in stops without Secure Enclave attestation. Leave account fields blank. This iPhone 14 profile does not support Apple Intelligence.",14,ink,false),params(6));
            unavailable.addView(label("Stock iOS Wi-Fi and Bluetooth switches cannot change Android radios. Use AIOS Link for pairing and audio.",14,ink,false),params(6));
            LinearLayout testing=card();
            add(testing,10);
            testing.addView(label("Needs hardware testing",16,ink,true));
            testing.addView(label("Siri, camera capture, sensors, Bluetooth audio, live SIM calls through Link, notifications and sustained speed.",14,dim,false),params(6));
        }
    }
    private LinearLayout compatTabs() {
        LinearLayout bar=horizontal();
        bar.setPadding(dp(4),dp(4),dp(4),dp(4));
        bar.setBackground(round(surface,18));
        bar.addView(compatTab("Overview",ConsoleTabs.OVERVIEW),new LinearLayout.LayoutParams(0,WRAP,1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,WRAP,1);
        right.setMarginStart(dp(4));
        bar.addView(compatTab("Limits",ConsoleTabs.LIMITS),right);
        return bar;
    }
    private TextView compatTab(String title,int dest) {
        boolean on=compatTab==dest;
        TextView tab=label(title,14,on?Color.WHITE:dim,true);
        tab.setGravity(Gravity.CENTER);tab.setMinHeight(dp(40));
        tab.setBackground(ripple(on?BLUE:Color.TRANSPARENT,14));
        tab.setOnClickListener(v->{compatTab=dest;render(SUPPORT);});
        tab.setFocusable(true);
        return tab;
    }
    private void about() {
        credit();
        section("AIOS 0.9.0-alpha");
        add(label("Experimental iPhone 14 profile for ARM64 Android. Use a spare phone and test data. Firmware is separate. Use only software you are authorized to run.",16,dim,false),10);
        section("Built on iDroid");
        add(label("Credit for the native runtime, drivers, setup and original clipboard transport goes to tiann and the iDroid contributors. AIOS is an independent GPL fork.",16,ink,false),10);
        row(7,"Compatibility","Supported features and limitations",()->render(SUPPORT));
        row(ABOUT,"AIOS source & credits","Architecture, changes and contributors",()->web("https://github.com/prabhu1980/AIOS/blob/main/CREDITS.md"));
        row(ABOUT,"iDroid v0.8","tiann and contributors",()->web("https://github.com/tiann/iDroid/tree/v0.8"));
        row(ABOUT,"Graphics","steelbrain and the reims-vgpu team",()->web("https://github.com/steelbrain/reims-vgpu"));
        row(ABOUT,"ASoftware iOS","Independent reference project",()->web("https://github.com/alpersamur3/asoft-ios-android"));
        add(label("Android is a trademark of Google LLC. The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the Creative Commons 3.0 Attribution License.",14,dim,false),16);
        row(ABOUT,"Apple software terms","Read before using any firmware",()->web("https://www.apple.com/legal/sla/"));
    }
    private void web(String url){external(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
    private void external(Intent i){try{startActivity(i);}catch(ActivityNotFoundException|SecurityException e){notice("No app available to open this action.");}}
    private void notice(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);return box;}
    private LinearLayout.LayoutParams params(int top){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH,WRAP);lp.topMargin=dp(top);return lp;}
    private void add(View view,int top){
        if(view.getParent() instanceof ViewGroup) ((ViewGroup)view.getParent()).removeView(view);
        content.addView(view,params(top));
    }
    private GradientDrawable round(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    private Drawable ripple(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(0x38658aff),round(color,radius),null);}
    private TextView label(String text,int size,int color,boolean bold){
        TextView v=new TextView(this);
        v.setText(text);v.setTextColor(color);v.setTextSize(size);
        v.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        v.setLineSpacing(0,1.08f);return v;
    }
    private TextView button(String text,boolean primary,View.OnClickListener click){
        TextView v=label(text,16,primary?Color.WHITE:accent,true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View view,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(view,info);info.setClassName(Button.class.getName());
            }
        });
        v.setBackground(ripple(primary?BLUE:tint,15));v.setPadding(dp(12),dp(9),dp(12),dp(9));
        v.setMinHeight(dp(50));v.setGravity(Gravity.CENTER);v.setOnClickListener(click);v.setFocusable(true);
        return v;
    }
    private void section(String s) {TextView l=label(s,19,ink,true);if(Build.VERSION.SDK_INT>=28)l.setAccessibilityHeading(true);add(l,22);}
    private LinearLayout card() {
        LinearLayout group=column();
        group.setPadding(dp(12),dp(12),dp(12),dp(12));
        group.setBackground(round(surface,18));
        return group;
    }
    private void tilePair(LinearLayout parent,int leftIcon,String left,Runnable leftAction,int rightIcon,String right,Runnable rightAction) {
        LinearLayout row=horizontal();
        row.addView(tile(leftIcon,left,leftAction),new LinearLayout.LayoutParams(0,WRAP,1));
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(0,WRAP,1);
        gap.setMarginStart(dp(8));
        row.addView(tile(rightIcon,right,rightAction),gap);
        parent.addView(row,params(8));
    }
    private TextView tile(int icon,String name,Runnable action) {
        TextView view=label(name,14,ink,true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(52));
        view.setPadding(dp(8),dp(10),dp(8),dp(10));
        view.setBackground(ripple(tint,14));
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(null,new Glyph(icon,accent,dp(20)),null,null);
        view.setCompoundDrawablePadding(dp(6));
        view.setOnClickListener(v->action.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo n){
                super.onInitializeAccessibilityNodeInfo(v,n);n.setClassName(Button.class.getName());
            }
        });
        return view;
    }
    private void compactRow(LinearLayout parent,int icon,String name,Runnable action) {
        LinearLayout line=horizontal();
        line.setBackground(ripple(tint,14));
        line.setPadding(dp(10),dp(10),dp(10),dp(10));
        ImageView img=new ImageView(this);img.setImageDrawable(new Glyph(icon,accent,dp(20)));
        line.addView(img,dp(28),dp(28));
        TextView title=label(name,15,ink,true);title.setPadding(dp(10),0,0,0);
        line.addView(title,new LinearLayout.LayoutParams(0,WRAP,1));
        line.setOnClickListener(v->action.run());line.setFocusable(true);
        parent.addView(line,params(8));
    }
    private void row(int icon,String name,String detail,Runnable action) {
        LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBackground(ripple(surface,18));line.setPadding(dp(14),dp(13),dp(14),dp(13));
        ImageView img=new ImageView(this);img.setImageDrawable(new Glyph(icon,accent,dp(22)));
        img.setBackground(round(tint,12));img.setPadding(dp(9),dp(9),dp(9),dp(9));
        line.addView(img,dp(40),dp(40));
        LinearLayout labels=column();labels.setPadding(dp(12),0,dp(8),0);
        labels.addView(label(name,17,ink,true));labels.addView(label(detail,14,dim,false));
        line.addView(labels,new LinearLayout.LayoutParams(0,WRAP,1));
        TextView arrow=label("›",23,dim,false);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(arrow);line.setOnClickListener(v->action.run());line.setFocusable(true);add(line,10);
    }
}
