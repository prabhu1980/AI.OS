"""Apply AIOS to a verified pristine upstream app tree. Reject missing hooks."""
from pathlib import Path
import shutil

PACKAGE = 'dev.aios.mobile'
OLD = 'dev.idroid.panel'


def overlay(app):
    java = app / 'src/dev/aios/mobile'
    java.parent.mkdir(parents=True, exist_ok=True)
    (app / 'src/dev/idroid/panel').rename(java)
    for file in app.rglob('*'):
        if file.suffix not in ('.xml','.java','.c'):
            continue
        value = file.read_text(encoding='utf-8').replace(OLD, PACKAGE)
        if file.suffix == '.xml':
            value = value.replace('iDroid Assistant','AIOS Link').replace('iDroid','AIOS')
        if file.suffix == '.c':
            value = value.replace('Java_dev_idroid_panel_', 'Java_dev_aios_mobile_')
        file.write_text(value, encoding='utf-8')

    def change(file, old, new, count=1):
        file = (java / (file+'.java')) if isinstance(file, str) else file
        text = file.read_text(encoding='utf-8')
        if text.count(old) != count:
            raise ValueError(f'Unexpected hook in {file.name}: {old}')
        file.write_text(text.replace(old,new), encoding='utf-8')

    for name in ('ic_launcher_foreground','ic_launcher_monochrome'):
        (app/'res/drawable'/(name+'.xml')).unlink()
    manifest = app/'AndroidManifest.xml'
    change(manifest,'<application','''<uses-permission android:name="android.permission.CALL_PHONE"/>
    <uses-permission android:name="android.permission.READ_BASIC_PHONE_STATE"/>
    <uses-permission android:name="android.permission.RECEIVE_SMS"/>
    <uses-feature android:name="android.hardware.telephony" android:required="false"/>
    <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30"/>
    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT"/>
    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION"/>
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/>
    <uses-feature android:name="android.hardware.bluetooth" android:required="false"/>
    <uses-feature android:name="android.hardware.bluetooth_le" android:required="false"/>
    <queries>
        <intent><action android:name="android.provider.Telephony.SMS_DELIVER"/></intent>
        <intent><action android:name="android.intent.action.DIAL"/><data android:scheme="tel"/></intent>
        <intent><action android:name="android.intent.action.MAIN"/>
            <category android:name="android.intent.category.LAUNCHER"/></intent>
    </queries>
    <application''')
    start = '            <intent-filter>'
    source = manifest.read_text(encoding='utf-8')
    old = source[source.index(start):source.index('        </activity>')]
    change(manifest, old, '''        </activity>
        <service android:name=".MessagePreviews" android:exported="false"
            android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" android:label="AIOS message previews">
            <intent-filter><action android:name="android.service.notification.NotificationListenerService"/></intent-filter>
        </service>
        <service android:name=".BridgeAccess" android:label="@string/bridge_access_label"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" android:exported="true">
            <intent-filter><action android:name="android.accessibilityservice.AccessibilityService"/></intent-filter>
            <meta-data android:name="android.accessibilityservice" android:resource="@xml/bridge_access"/>
        </service>
        <activity android:name=".ConsoleActivity" android:exported="true"
            android:launchMode="singleTop" android:windowSoftInputMode="adjustResize"
            android:theme="@style/Console">
            <intent-filter>
                <action android:name="android.intent.action.SEND"/>
                <action android:name="android.intent.action.SEND_MULTIPLE"/>
                <category android:name="android.intent.category.DEFAULT"/>
                <data android:mimeType="*/*"/>
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.PROCESS_TEXT"/>
                <category android:name="android.intent.category.DEFAULT"/>
                <data android:mimeType="text/plain"/>
            </intent-filter>
'''+old)
    change(manifest,'android:name=".MainActivity"\n            android:exported="true"',
           'android:name=".MainActivity"\n            android:exported="false"')
    change('Device','new Device[] {PHONE, PAD, MAC, WATCH}', 'new Device[] {PHONE}')
    change('Setup','''boolean arm64 = false;
        for (String abi : Build.SUPPORTED_64_BIT_ABIS) arm64 |= abi.equals("arm64-v8a");''',
           '''boolean arm64 = Build.SUPPORTED_64_BIT_ABIS.length > 0
                && "arm64-v8a".equals(Build.SUPPORTED_64_BIT_ABIS[0]);''')
    change('Setup','if (!line.startsWith("Features")) continue;', '''if (line.startsWith("vendor_id") || line.startsWith("cpu family"))
                    return new CpuCheck("", null, true);
                if (!line.startsWith("Features")) continue;''')
    change('SetupActivity','getString(R.string.welcome_choose)', '"iPhone 14  ·  iOS 27.2.1"')
    change('SetupActivity','text(body, getText(R.string.welcome_note), 13, GREY);',
           '''text(body, "Experimental. Only use firmware you are authorized to run on this device. "
                + "Apple software is separate and subject to its licence.", 15, GREY);''')
    change('MotionSensors','private final Sensor rotation, rate, userAcceleration;',
           'private final Sensor rate, userAcceleration;\n    private final RotationSource rotation;')
    change('MotionSensors','rotation = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);','')
    change('MotionSensors','handler = new Handler(thread.getLooper());',
           'handler = new Handler(thread.getLooper());\n        rotation = new RotationSource(manager, handler);')
    change('MotionSensors','if (rotation == null) return;', 'if (!rotation.available()) return;')
    change('MotionSensors','if (micros[sensor] != 0) manager.unregisterListener(motion);',
           'if (micros[sensor] != 0) { rotation.stop(); manager.unregisterListener(motion); }')
    change('MotionSensors','manager.registerListener(motion, rotation, at, handler);',
           'if (!rotation.start(motion, at)) { micros[sensor] = 0; return; }')
    change('MotionSensors','manager.unregisterListener(this);','rotation.stop();\n        manager.unregisterListener(this);')
    change('Kernel','int quality = prefs.getInt(PhoneDisplay.SCALE, 3);',
           'int quality = Performance.scale(c, prefs.getInt(PhoneDisplay.SCALE, 3));')
    change('Gpu','int limit = RefreshMode.current(c).hz;',
           'int limit = Performance.refresh(c, RefreshMode.current(c).hz);',2)
    for cls in ('SetupActivity','MainActivity'):
        change(cls, 'UpdateCheck.onLaunch(this);','// Automatic release checks disabled.')
    change('UpdateCheck','"tiann/iDroid"', '"prabhu1980/AIOS"')
    change('ExitReport','return "iDroid "', 'return "AIOS "')
    change('SettingsActivity','label(head, "iDroid",','label(head, "AIOS",')
    change('SettingsActivity','https://idroid.run','https://github.com/prabhu1980/AIOS')
    change('SettingsActivity','"idroid.run"','"AIOS on GitHub"')
    change('SettingsActivity','"- iDroid: "', '"- AIOS: "')
    # The fork publishes experimental builds, not the original project's beta feed.
    settings = (java/'SettingsActivity.java').read_text(encoding='utf-8')
    update_block = settings[settings.index('        updateDetail = row(g,'):settings.index('        g = group(getString(R.string.settings_device));')]
    if 'R.string.settings_beta_note' not in update_block: raise ValueError('Settings structure changed')
    change('SettingsActivity', update_block, '''        row(g, "AIOS releases", getString(R.string.settings_version, version()),
                v -> UpdateCheck.open(this, SOURCE + "/releases"));
''')
    change('SettingsActivity','paragraph(getString(R.string.about_trademark));',
           'paragraph("Based on iDroid v0.8 by tiann and contributors. Independently modified by the AIOS project.");')
    change('SettingsActivity','if (hasAsset("NOTICES.txt"))',
           '''row(g, "AIOS credits", "Sources and modifications", v -> showText("AIOS-CREDITS.md"));
        if (hasAsset("NOTICES.txt"))''')
    change('UpdateCheck','"iDroid/" + current','"AIOS/" + current')
    change('MainActivity', 'if (hasWindowFocus()) GuestClipboard.onPanelFocus(this);','')
    change('MainActivity', 'if (hasFocus) GuestClipboard.onPanelFocus(this);','')
    change('SettingsActivity','''row(g, getString(R.string.share_install), getString(current == Device.PAD ? R.string.share_detail_pad : R.string.share_detail),
                    v -> Installer.manageHelper(this, current));''',
           '''row(g, "AIOS Link", "Manage automatic sharing and device connections",
                    v -> ConsoleActivity.openBridge(this, null));''')
    change('SettingsActivity','row(guest, getString(R.string.clip_title), getString(R.string.clip_detail), v -> GuestClipboard.menu(this));',
           'row(guest, "Live Clipboard", "Sync recent plain text", v -> ConsoleActivity.openBridge(this, null));')
    # External shares and the picker go through the same confirmation.
    change('InstallActivity','''super.onCreate(savedInstanceState);
        finish();''','''super.onCreate(savedInstanceState);
        if (Setup.needed(this)) {
            Toast.makeText(this, R.string.ipa_no_ios, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        new android.app.AlertDialog.Builder(this, R.style.Idroid_Dialog)
                .setTitle("Install in iOS?")
                .setMessage("Only install applications from sources you trust. Guest code shares the AIOS app sandbox.")
                .setNegativeButton("Cancel", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .setPositiveButton("Install", (d, w) -> {
                    try { installConfirmed(); }
                    catch (RuntimeException invalid) {
                        Toast.makeText(this, R.string.ipa_invalid_selection, Toast.LENGTH_LONG).show();
                    } finally { finish(); }
                }).show();
    }
    private void installConfirmed() {''')
    change('InstallActivity','for (Uri u : files(getIntent())) {','''for (Uri u : files(getIntent())) {
            if (u == null || !"content".equals(u.getScheme()) || u.getAuthority() == null
                    || u.getAuthority().equals(LogProvider.AUTHORITY)) continue;''')
    change('PanelView','new BootAnimation()', 'new BootAnimation(getResources())')
    # Do not make an already running guest wait for the introductory artwork.
    change('PanelView','homeShown(now) && now - splashStart >= (long) (BootAnimation.INTRO * 1000)', 'homeShown(now)')
    change('PanelView','SPLASH_FADE_MS = 500;', 'SPLASH_FADE_MS = 220;')
    change('PanelView','if (splashFade != 0 && now - splashFade >= SPLASH_FADE_MS)',
           'if (splashFade != 0 && (!BootAnimation.enabled() || now - splashFade >= SPLASH_FADE_MS))')
    change('PanelView','up || now - splashStart < (long) (BootAnimation.INTRO * 1000)',
           'up || (BootAnimation.enabled() && now - splashStart < (long) (BootAnimation.INTRO * 1000))')
    change('PanelView','return Math.min(BootAnimation.INTRO, (now - splashStart) / 1000f);',
           'return BootAnimation.enabled() ? Math.min(BootAnimation.INTRO, (now - splashStart) / 1000f) : BootAnimation.INTRO;')
    change('PanelView','SPLASH_WIDTH = 0.22f;', 'SPLASH_WIDTH = 0.30f;')
    change('PanelView','private volatile int requestedHz;', 'private volatile int requestedHz;\n    final LiveDisplay live = new LiveDisplay(this, this::applyRateNow);')
    change('PanelView','applyRate(effectiveHz(saver));', 'applyRate(live.limit(effectiveHz(saver), saver));',2)
    change('PanelView','&& !saverOn && requestedHz >= 90', '&& !saverOn && !live.throttled() && requestedHz >= 90')
    change('PanelView','post(() -> keepScreenOn(on));', 'post(() -> { keepScreenOn(on); live.power(on); });')
    change('PanelView','        trackScroll(e);', '        if (action == MotionEvent.ACTION_DOWN) live.touch(e);\n        trackScroll(e);')
    change('MainActivity','resumed = true;', 'resumed = true;\n        if (panel != null) panel.live.foreground(!isInPictureInPictureMode());')
    change('MainActivity','resumed = false;', 'resumed = false;\n        if (panel != null) panel.live.foreground(false);')
    change('MainActivity','if (quickActions != null) quickActions.setActive(resumed && !small);','if (panel != null) panel.live.foreground(resumed && !small);\n        if (quickActions != null) quickActions.setActive(resumed && !small);')
    change('GuestFiles', '''if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) p.destroy();
            else if (p.exitValue() != 0) Log.w(TAG, "fwprep job failed (files/fwprep-job.log)");''',
           '''if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroy();
                Log.w("AIOSJobs", "Guest service preparation timed out");
            } else if (p.exitValue() != 0) {
                Log.w("AIOSJobs", "Guest service preparation failed");
            } else if (Device.current(c) == Device.PHONE) {
                File log = new File(root.getParentFile(), "fwprep-job.log");
                if (log.isFile() && log.equals(log.getCanonicalFile())) {
                    try (InputStream stream = new FileInputStream(log)) {
                        String report = JobReport.read(stream);
                        if (report != null) Log.i("AIOSJobs", report);
                        else Log.w("AIOSJobs", "No on-demand service counts available");
                    }
                }
            }''')
    change('Kernel','NetworkLink.start(c, home(c));','''NetworkLink.start(c, home(c));
        RadioLink.boot(c);''')
    change('Kernel','static synchronized void shutdown() {','''static synchronized void shutdown() {
        RadioLink.shutdown();''')
    change('MainActivity','super.onWindowFocusChanged(hasFocus);','''super.onWindowFocusChanged(hasFocus);
        RadioLink.focus(this);''')
    change('MainActivity','super.onResume();','''super.onResume();
        if (panel != null) {
            RadioLink.resume(this);
            GuestRequests.resume(this);
            LabPipes.linkOpen(this, true);
            MessagePreviews.resume(this);
            FolderSync.resume(this);
        }''')
    for hook in ('onPause','onDestroy'):
        change('MainActivity',f'protected void {hook}() {{',f'''protected void {hook}() {{
        GuestRequests.pause(this);
        LabPipes.linkOpen(this, false);
        RadioLink.pause(this);
        MessagePreviews.pause(this);
        SimCall.pause(this);
        AndroidLibrary.pause(this);
        FolderSync.pause(this);''')
    change('MainActivity','private void openCameraLink() {','''private void openCameraLink() {
        if (!getSharedPreferences("panel", MODE_PRIVATE).getBoolean(CameraLink.ENABLED, true)) {
            if (camera != null) { camera.close(); camera = null; }
            return;
        }''')
    for cls in ('GuestQuickActions','SettingsActivity'):
        change(cls,'prefs.getBoolean(QuickButton.ENABLED, false)','prefs.getBoolean(QuickButton.ENABLED, true)')
    change('MainActivity','private android.app.PictureInPictureParams pipParams() {','''void floatSession() {
        if (panel == null || !hasPip(this) || isFinishing() || isInPictureInPictureMode()) return;
        try {
            if (enterPictureInPictureMode(pipParams())) return;
        } catch (RuntimeException unavailable) {}
        android.widget.Toast.makeText(this, "Check picture-in-picture permission for AIOS.",
                android.widget.Toast.LENGTH_SHORT).show();
    }

    private android.app.PictureInPictureParams pipParams() {''')
    change('GuestQuickActions','LinearLayout navigation = row(box);','''SessionDock.add(activity, box, ui.textPrimary, this::close);
        LinearLayout shortcuts = null;
        int slot = 0;
        for (String item : new String[]{"Apps", "Files", "Mobile data", "Bluetooth", "Sync", "Device"}) {
            if (slot % 2 == 0) shortcuts = row(box);
            TextView action = new TextView(activity);
            action.setGravity(Gravity.CENTER);
            action.setText(item); action.setTextColor(ui.textPrimary); action.setTextSize(12);
            action.setCompoundDrawablesWithIntrinsicBounds(null,
                new Glyph(new int[]{5,4,8,9,1,12}[slot++], ui.textPrimary, dp(21)), null, null);
            action.setCompoundDrawablePadding(dp(3));
            action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4479b5ff),
                background(17, 0x338f99a8, 0x20293442), null));
            action.setOnClickListener(v -> { close(); ConsoleActivity.fromPanel(activity, item); });
            LinearLayout.LayoutParams tile = cell();
            tile.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            action.setMinHeight(dp(56)); action.setFocusable(true);
            shortcuts.addView(action, tile);
        }
        LinearLayout navigation = row(box);''')
    change('GuestQuickActions',"() -> guest('W')", "() -> Connections.wifi(activity)")
    change('MainActivity','super.onRequestPermissionsResult(request, permissions, results);',
           '''super.onRequestPermissionsResult(request, permissions, results);
        BluetoothAccessory.permission(this, request, results);
        SimCall.permission(this, request, results);''')
    for hook in ('onStop','onDestroy'):
        change('MainActivity',f'super.{hook}();',f'BluetoothAccessory.stop(this);\n        SimCall.stop(this);\n        super.{hook}();')
    change('BatteryLink','int percent = Math.max(0, Math.min(100, level * 100 / scale));',
           '''int percent = Math.max(0, Math.min(100, level * 100 / scale));
        Integer labBattery = dev.aios.mobile.hal.LabOverride.read(
                new java.io.File(app.getFilesDir(), "aios-lab.txt").toPath()).batteryPercent();
        if (labBattery != null) percent = labBattery;''')
    change('BatteryLink','int plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);',
           '''int plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        String labCharge = dev.aios.mobile.hal.LabOverride.read(
                new java.io.File(app.getFilesDir(), "aios-lab.txt").toPath()).charge();
        if ("charging".equals(labCharge)) {
            status = BatteryManager.BATTERY_STATUS_CHARGING;
            plugged = BatteryManager.BATTERY_PLUGGED_AC;
        } else if ("unplugged".equals(labCharge)) {
            status = BatteryManager.BATTERY_STATUS_DISCHARGING;
            plugged = 0;
        } else if ("full".equals(labCharge)) {
            status = BatteryManager.BATTERY_STATUS_FULL;
            plugged = BatteryManager.BATTERY_PLUGGED_AC;
        }''')
    change('BatteryLink','''    static synchronized void start(Context c) {
        if (instance == null) instance = new BatteryLink(c.getApplicationContext());
        instance.begin();
    }''',
           '''    static synchronized void start(Context c) {
        if (instance == null) instance = new BatteryLink(c.getApplicationContext());
        instance.begin();
    }

    /** Re-send the last battery report so a lab percent reaches iOS without waiting for a new broadcast. */
    static synchronized void refreshLab() {
        if (instance != null && instance.lastIntent != null) instance.publish(instance.lastIntent);
    }

    static synchronized boolean running() {
        return instance != null && instance.started;
    }''')
    change('MainActivity','new AudioLink();','new AudioLink(getApplicationContext());')
    change('AudioLink','private volatile boolean running = true;', '''private final android.content.Context app;
    AudioLink(android.content.Context app) { this.app = app; }
    private volatile boolean running = true;''')
    change('AudioLink','int bufFrames = Math.max(1, track.getBufferSizeInFrames());',
           '''GuestAudio.attach(app, track);
                int bufFrames = Math.max(1, track.getBufferSizeInFrames());''')
    change('AudioLink','if (track != null) track.release();','if (track != null) { GuestAudio.detach(track); track.release(); }')
    change('HomeReady','if (ready) share.start();','''if (ready) {
            share.start();
            Installer.ensureLink(panel.getContext());
            panel.post(GuestRequests::homeReady);
        }''')
    # The only bundled guest client is AIOS Link. Never install a second assistant.
    installer = (java/'Installer.java').read_text(encoding='utf-8')
    legacy = installer[installer.index('    static void manageHelper('):installer.index('    static void shared(')]
    if 'assets/share/' not in legacy: raise ValueError('Installer structure changed')
    change('Installer', legacy, '''    static void installLink(Context context) { stageLink(context, false); }

    static void ensureLink(Context context) {
        if (Device.current(context) == Device.PHONE) stageLink(context, true);
    }

    private static void stageLink(Context context, boolean automatic) {
        Context c = context.getApplicationContext();
        worker.execute(() -> {
            if (Kernel.ended() || !Kernel.hasFirmware(c) || !HomeReady.isSince(c, 0)) {
                if (!automatic) toast(c, "Wait for the iOS Home Screen, then retry.");
                return;
            }
            try {
                File entry = LinkPackage.queue(c, automatic);
                if (entry == null) return;
                boolean awake = signal(new File(entry.getParentFile(), ".wake"), (byte)'\\n');
                if (!automatic) toast(c, awake ? "AIOS Link queued. Check the iOS Home Screen."
                        : "AIOS Link queued. Waiting for the iOS installer.");
            } catch (IOException | RuntimeException e) {
                toast(c, "Could not queue AIOS Link. Retry from Apps.");
            }
        });
    }

''')
    from network import network_overlay
    network_overlay(change, java)
    shutil.copytree('src', java, dirs_exist_ok=True)
    shutil.copytree('res', app/'res', dirs_exist_ok=True)
    from side_button import apply as apply_side_button
    apply_side_button(app)
