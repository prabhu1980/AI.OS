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
    private static final int HOME=0, BRIDGE=1, PHONE=2, DEVICE=3, FILES=4, APPS=5, HARDWARE=6, ABOUT=7;
    private static final String[] TITLES={"AIOS","Bridge","Phone & messages","Device","Shared files","Apps","Hardware","About AIOS"};
    private static final int MATCH=-1, WRAP=-2, BLUE=0xff2856d6;
    private static final String OPEN="dev.aios.mobile.OPEN";
    private int page, background, ink, dim, surface, accent, tint;
    private boolean dark;
    private String draft="";
    private LinearLayout content, navigation;
    private ScrollView scroll;
    private PhonePanel phone;
    private HardwarePanel hardware;
    private FilePanel files;
    private TextView routes, resources, conditions, policy, result;
    private final BootDiagnostics diagnostics = new BootDiagnostics();
    private EditText editor;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable classify = this::suggest;

    static void fromPanel(MainActivity a,String item) {
        open(a,item.equals("Call or message")?PHONE:item.equals("Shared files")?FILES:
                item.equals("Hardware")?HARDWARE:BRIDGE,null,null);
    }
    static void openBridge(Context c,String text) { open(c,BRIDGE,text,null); }
    static void request(MainActivity a,String action,String target,String body) {
        switch(action) {
            case "dial": case "sms": open(a,PHONE,body,target); break;
            case "apps": open(a,APPS,null,null); break;
            case "wifi": case "bluetooth": case "audio": open(a,DEVICE,null,null); break;
            case "web": openBridge(a,target); break;
            case "share": case "clipboard": openBridge(a,body); break;
        }
    }
    private static void open(Context c,int page,String text,String phone) {
        Intent i=new Intent(c,ConsoleActivity.class).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("page",page).putExtra("text",text).putExtra("phone",phone);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    @Override protected void onCreate(Bundle state) {
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        if (dark) setTheme(R.style.ConsoleDark);
        super.onCreate(state);
        background=dark?0xff0a0d15:0xfff2f5fa;
        ink=dark?0xfff5f7ff:0xff10182c;
        dim=dark?0xffb4bfd5:0xff4e5c74;
        surface=dark?0xff171c28:Color.WHITE;
        accent=dark?0xffa7c5ff:BLUE;
        tint=dark?0xff202f4b:0xffe6edff;
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(surface);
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
        int width=getResources().getConfiguration().screenWidthDp;
        int pad=dp(width<378?16:22);
        content.setPadding(pad,dp(14),pad,dp(24));
        center.addView(content,new FrameLayout.LayoutParams(width>630?dp(630):MATCH,WRAP,Gravity.CENTER_HORIZONTAL));
        scroll.addView(center);
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
        navigation=new LinearLayout(this);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(dp(6),dp(6),dp(6),dp(6));
        navigation.setBackgroundColor(surface);
        root.addView(navigation,new LinearLayout.LayoutParams(MATCH,WRAP));
        setContentView(root);
        phone=new PhonePanel(this,dark);
        files=new FilePanel(this,dark);
        if(Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::back);
        if(state!=null) {
            draft=state.getString("draft","");
            phone.fill(state.getString("number",""),state.getString("message",""));
            files.restore(state);
            render(state.getInt("page",HOME));
        } else accept(getIntent());
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        b.putInt("page",page); b.putString("draft",draft);
        b.putString("number",phone.number()); b.putString("message",phone.body());
        files.save(b);
        super.onSaveInstanceState(b);
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if(!Intent.ACTION_MAIN.equals(i.getAction())) accept(i);
    }
    private void accept(Intent i) {
        try {
            String action=i.getAction();
            if (OPEN.equals(action)) {
                int dest=i.getIntExtra("page",HOME);
                if(dest<0||dest>=TITLES.length) dest=HOME;
                String text=i.getStringExtra("text"), recipient=i.getStringExtra("phone");
                if(text!=null && text.length()>16384) throw new IllegalArgumentException();
                if(dest==PHONE && recipient!=null) {
                    String normalized=SmartActions.phone(recipient);
                    if(normalized.isEmpty()) throw new IllegalArgumentException();
                    render(PHONE);
                    replace(!phone.body().isEmpty()||!phone.number().isEmpty(),
                        () -> phone.fill(normalized,text==null?"":text));
                } else if(dest==BRIDGE && text!=null) receive(text);
                else render(dest);
            } else if(Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)
                    ||Intent.ACTION_PROCESS_TEXT.equals(action)) {
                String value=GuestRequests.incomingDraft(i);
                if(value!=null && !i.hasExtra(Intent.EXTRA_STREAM)) receive(value);
                else if(i.hasExtra(Intent.EXTRA_STREAM) || (i.getClipData()!=null &&
                        i.getClipData().getItemCount()>0 && i.getClipData().getItemAt(0).getUri()!=null)) {
                    render(FILES); files.accept(i);
                } else { render(BRIDGE); notice("Share a file or up to 16 KiB of plain text."); }
            } else {
                render(HOME);
                if(Intent.ACTION_MAIN.equals(action) && Kernel.hasFirmware(this) && !Setup.needed(this)
                    && prefs().getBoolean("direct",true) && supported()) launch();
            }
        } catch(RuntimeException invalid) {
            render(HOME); notice("Could not open that request. Try sharing the item again.");
        }
    }
    private void receive(String text) {
        render(BRIDGE);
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
        if(page==HARDWARE || page==ABOUT) render(DEVICE);
        else if(Kernel.started()&&!Kernel.ended()) launch();
        else render(HOME);
    }
    @Override protected void onActivityResult(int req,int code,Intent data) {
        super.onActivityResult(req,code,data);
        if(!files.picked(req,code,data) && !phone.picked(req,code,data)) InstallActivity.picked(this,req,code,data);
    }
    @Override public void onRequestPermissionsResult(int req,String[] perms,int[] results) {
        super.onRequestPermissionsResult(req,perms,results);
        if(hardware!=null) hardware.permission(req,results);
    }
    @Override protected void onResume(){super.onResume();diagnostics.resume();refresh();}
    @Override protected void onPause(){diagnostics.pause();if(hardware!=null)hardware.stop();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);super.onDestroy();}
    private void refresh() {
        if(routes!=null) routes.setText(Connections.summary(this));
        if(resources!=null) resources.setText(Performance.resources(this));
        if(policy!=null) policy.setText(Performance.summary(this));
        if(conditions!=null) conditions.setText(Performance.conditions(this));
    }
    private void render(int dest) {
        if(hardware!=null)hardware.stop();
        handler.removeCallbacks(classify);
        if(getCurrentFocus()!=null) getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(getCurrentFocus().getWindowToken(),0);
        routes=resources=policy=conditions=result=null;
        editor=null;
        page=dest;
        content.removeAllViews();
        navigation.removeAllViews();
        String[] tabs={"Home","Bridge","Phone","Device"};
        for(int n=0;n<4;n++) {
            final int id=n;
            boolean selected=page==n||((page==HARDWARE||page==ABOUT)&&n==DEVICE)||((page==FILES||page==APPS)&&n==HOME);
            TextView tab=label(tabs[n],13,selected?accent:dim,true);
            tab.setCompoundDrawablesWithIntrinsicBounds(null,new Glyph(n,selected?accent:dim,dp(21)),null,null);
            tab.setCompoundDrawablePadding(dp(3));
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(dp(54));
            tab.setBackground(ripple(selected?tint:surface,15));
            tab.setSelected(selected);
            tab.setOnClickListener(v->render(id));
            tab.setFocusable(true);
            navigation.addView(tab,new LinearLayout.LayoutParams(0,WRAP,1));
        }
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label(TITLES[page],page==PHONE?24:28,ink,true);
        if(Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
        header.addView(title,new LinearLayout.LayoutParams(0,WRAP,1));
        TextView corner=button(page==HOME?"About":page>=FILES?"Back":Kernel.hasFirmware(this)?"Open iOS":"Setup",false,
                v->{if(page==HOME) render(ABOUT);else if(page>=FILES)back();else launch();});
        header.addView(corner);
        add(header,0);
        switch(page) {
            case HOME: home(); break;
            case BRIDGE: bridge(); break;
            case PHONE: add(phone.view(),16); break;
            case FILES: add(files.view(),16); break;
            case APPS: add(new AppsPanel(this,dark).view(),16); break;
            case DEVICE: device(); break;
            case HARDWARE:
                hardware=new HardwarePanel(this,dark); add(hardware.view(),16); break;
            case ABOUT: about(); break;
        }
        refresh();
        scroll.scrollTo(0,0);
        if(Build.VERSION.SDK_INT>=28) scroll.setAccessibilityPaneTitle(TITLES[dest]);
    }
    private void home() {
        boolean arm=supported(), installed=Kernel.hasFirmware(this);
        LinearLayout hero=column();
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff182f61,0xff101934,0xff090e20});
        gradient.setCornerRadius(dp(24)); hero.setBackground(gradient);
        int p=dp(20); hero.setPadding(p,p,p,p);
        LinearLayout line=new LinearLayout(this);line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=column();
        info.addView(label("iPhone 14  /  ARM64",14,0xffc1d6ff,true));
        TextView version=label("iOS "+Device.PHONE.version,28,Color.WHITE,true);
        version.setPadding(0,dp(7),0,dp(6)); info.addView(version);
        info.addView(label(!arm?"ARM64 phone required":installed?"Firmware installed":"Ready for setup checks",15,0xffdce6ff,false));
        line.addView(info,new LinearLayout.LayoutParams(0,WRAP,1));
        if(getResources().getConfiguration().fontScale<1.25f) {
            ImageView mark=new ImageView(this);
            mark.setImageResource(R.drawable.aios);
            mark.setBackground(round(0xff060b1b,20));mark.setClipToOutline(true);
            int side=dp(getResources().getConfiguration().screenWidthDp<390?70:84);
            line.addView(mark,side,side);
        }
        hero.addView(line);
        TextView go=button(!arm?"Check requirements":!installed?"Set up iOS":Kernel.started()&&!Kernel.ended()?"Return to iOS":"Start iOS",true,v->launch());
        go.setTextColor(0xff152651);go.setBackground(ripple(Color.WHITE,16));
        hero.addView(go,params(20)); add(hero,16);
        section("Across systems");
        row(BRIDGE,"Text bridge","Clipboard, AI actions and inbox",()->render(BRIDGE));
        row(FILES,"Shared files","Photos, documents and contacts",()->render(FILES));
        row(APPS,"Apps","Android shortcuts and iOS installs",()->render(APPS));
        section("This device");
        resources=label("",15,dim,false);add(resources,8);
        if(!arm) add(label("You can explore the bridge and Android controls here. The iOS session needs supported hardware.",15,dim,false),10);
    }
    private void bridge() {
        add(label("Send text between Android and iOS. Only text you choose is shared.",16,dim,false),14);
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
        add(button("Send to iOS clipboard",true,v->{if(valid()) GuestClipboard.sendDraft(this,draft);}),12);
        add(button("Read iOS clipboard",false,v->GuestClipboard.receiveDraft(this)),8);
        section("AIOS Link");
        add(label("For longer drafts, use the Link inbox in iOS. A new draft replaces the previous unread one.",15,dim,false),6);
        add(button("Send to Link inbox",false,v->deliver(v)),10);
        row(APPS,"Set up sharing","Install Link or the clipboard helper in iOS",()->render(APPS));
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
        section("Connection");
        routes=label("",16,dim,false);add(routes,8);
        row(8,"Wi-Fi","Manage the shared connection",()->Connections.wifi(this));
        row(9,"Bluetooth","Pair a headset, keyboard or speaker",()->Connections.bluetooth(this));
        row(10,"Audio output","Choose where guest media plays",()->Connections.audio(this));
        row(HARDWARE,"Camera & sensors","Permissions, motion, battery and haptics",()->render(HARDWARE));
        section("Performance");
        resources=label("",15,dim,false);add(resources,10);
        conditions=label("",15,dim,false);add(conditions,6);
        policy=label("",16,ink,true);add(policy,10);
        String mode=Performance.mode(this);
        row(3,"Profile  ·  "+Character.toUpperCase(mode.charAt(0))+mode.substring(1),"Change the next boot’s rendering demand",this::chooseMode);
        row(7,"Session diagnostics","Boot timing, frame rate and memory",()->diagnostics.show(this));
        section("Session");
        Switch direct=new Switch(this);direct.setText("Open iOS after setup");direct.setTextColor(ink);
        direct.setTextSize(16);direct.setMinHeight(dp(54));direct.setChecked(prefs().getBoolean("direct",true));
        direct.setOnCheckedChangeListener((v,on)->prefs().edit().putBoolean("direct",on).apply());add(direct,4);
        row(BRIDGE,"Accessibility shortcut","Optional one-tap bridge. No screen or keystroke access.",()->
            external(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        row(DEVICE,"Runtime settings","Display, gestures, installed system and logs",()->
            startActivity(new Intent(this,SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        row(ABOUT,"About AIOS","Credits, licence and test status",()->render(ABOUT));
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
    private void about() {
        section("AIOS 0.1.0  ·  Experimental");
        add(label("Native iOS user space on ARM64 Android, using a compatibility kernel. This build has not been verified on a physical phone. Firmware is separate. Use only software you are authorized to run.",16,dim,false),10);
        section("Built on iDroid");
        add(label("Credit for the native runtime, drivers, setup and original clipboard transport goes to tiann and the iDroid contributors. AIOS is an independent GPL fork.",16,ink,false),10);
        row(ABOUT,"AIOS source & credits","Architecture, changes and contributors",()->web("https://github.com/prabhu1980/AIOS/blob/main/CREDITS.md"));
        row(ABOUT,"iDroid v0.8","tiann and contributors",()->web("https://github.com/tiann/iDroid/tree/v0.8"));
        row(ABOUT,"Graphics","steelbrain and the reims-vgpu team",()->web("https://github.com/steelbrain/reims-vgpu"));
        row(ABOUT,"ASoftware iOS","Independent reference project",()->web("https://github.com/alpersamur3/asoft-ios-android"));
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
