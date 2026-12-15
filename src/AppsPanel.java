// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Explicit iOS installs and a local Android launcher. Only user-selected pins survive the view. */
final class AppsPanel {
    private static final int LIMIT = 8;
    private static final int BLUE = 0xff2856d6;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final int surface, ink, muted, accent, tint;
    private final LinearLayout panel, results;
    private final TextView guestStatus, status;
    private final Button link, helper, install, retry, edit;
    private final EditText search;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable render = this::showResults;
    private final SharedPreferences prefs;
    private final Set<String> pins;
    private final ArrayList<Entry> entries = new ArrayList<>();
    private volatile int generation, page;
    private boolean loaded, editing;

    private static final class Entry {
        final ComponentName component;
        final String id, name, key;

        Entry(ActivityInfo info, CharSequence title) {
            component = new ComponentName(info.packageName, info.name);
            id = component.flattenToString();
            String clean = title == null ? "" : title.toString()
                    .replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202a-\\u202e\\u2066-\\u2069]+", " ").trim();
            name = clean.isEmpty() || clean.length() > 96 ? info.packageName : clean;
            key = (name + " " + info.packageName).toLowerCase(Locale.ROOT);
        }
    }

    AppsPanel(Activity a, boolean dark) {
        activity = a;
        ink = dark ? 0xfff6f8ff : 0xff161e30;
        muted = dark ? 0xffb9c4d9 : 0xff495772;
        accent = dark ? 0xffa7c5ff : BLUE;
        surface = dark ? 0xff171c28 : Color.WHITE;
        tint = dark ? 0xff23304a : 0xffedf2ff;
        prefs = a.getSharedPreferences("launcher", Context.MODE_PRIVATE);
        pins = new HashSet<>(prefs.getStringSet("pins", Collections.emptySet()));
        panel = column();
        LinearLayout androidApps = section("Android apps");
        LinearLayout tools = new LinearLayout(a);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        search = new EditText(a);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        search.setSaveEnabled(false);
        search.setHint("Search apps");
        glyph(search, 15, muted);
        search.setTextSize(16);
        search.setTextColor(ink);
        search.setHintTextColor(muted);
        search.setMinHeight(dp(48));
        search.setBackgroundTintList(ColorStateList.valueOf(accent));
        tools.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        retry = button("", false, v -> load());
        retry.setContentDescription("Refresh Android apps");
        retry.setTooltipText("Refresh Android apps");
        retry.setMinWidth(dp(48));
        retry.setMinimumWidth(dp(48));
        retry.setPadding(dp(14), 0, dp(14), 0);
        retry.setCompoundDrawablesWithIntrinsicBounds(new Glyph(1, accent, dp(20)), null, null, null);
        LinearLayout.LayoutParams retryLayout = new LinearLayout.LayoutParams(dp(48), dp(48));
        retryLayout.setMarginStart(dp(8));
        tools.addView(retry, retryLayout);
        add(androidApps, tools, 6);
        LinearLayout summary = new LinearLayout(a);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        status = new TextView(a);
        status.setTextSize(14);
        status.setTextColor(muted);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        summary.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        edit = button("Edit pins", false, v -> {
            editing = !editing;
            ((Button) v).setText(editing ? "Done" : "Edit pins");
            showResults();
        });
        summary.addView(edit, new LinearLayout.LayoutParams(-2, -2));
        add(androidApps, summary, 6);
        results = column();
        add(androidApps, results, 0);

        LinearLayout guest = section("iOS apps");
        guestStatus = line(guest, "", false);
        guestStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        link = button("Install or update AIOS Link", true, v -> install(0));
        helper = button("Manage clipboard helper", false, v -> install(1));
        install = button("Install an iOS app", false, v -> install(2));
        add(guest, link, 10);
        add(guest, helper, 6);
        add(guest, install, 6);
        line(guest, "Use a trusted, unencrypted IPA or TIPA you have permission to run.", false);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                ui.removeCallbacks(render);
                ui.postDelayed(render, 120);
            }
        });
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                updateGuest();
                v.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
                load();
            }

            @Override public void onViewDetachedFromWindow(View v) {
                v.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
                ui.removeCallbacks(render);
                ++generation;
                ++page;
                loaded = false;
                results.removeAllViews();
                entries.clear();
            }
        });
    }

    private final android.view.ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> {
        if (focused) updateGuest();
    };

    View view() { return panel; }

    private void updateGuest() {
        boolean firmware = Device.current(activity) == Device.PHONE && Kernel.hasFirmware(activity)
                && !Setup.needed(activity);
        boolean ready = firmware && !Kernel.ended() && HomeReady.isSince(activity, 0);
        link.setEnabled(ready);
        helper.setEnabled(ready);
        install.setEnabled(firmware);
        glyph(link, 1, ready ? Color.WHITE : muted);
        glyph(helper, 16, ready ? accent : muted);
        glyph(install, 14, firmware ? accent : muted);
        guestStatus.setText(!firmware ? "Finish iPhone setup to install apps."
                : !ready ? "Reach the iOS Home Screen to install or update helpers."
                : "AIOS Link is included at startup. Reinstall it here if it’s missing.");
    }

    private void install(int action) {
        updateGuest();
        try {
            if (action == 0 && link.isEnabled()) Installer.installLink(activity);
            if (action == 1 && helper.isEnabled()) Installer.manageHelper(activity, Device.PHONE);
            if (action == 2 && install.isEnabled()) InstallActivity.pick(activity);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            guestStatus.setText("Could not open the installer. Check Android file access and retry.");
        }
    }

    @SuppressWarnings("deprecation")
    private void load() {
        int request = ++generation;
        ++page;
        loaded = false;
        edit.setEnabled(false);
        retry.setEnabled(false);
        entries.clear();
        results.removeAllViews();
        status.setText("Loading launcher apps…");
        PackageManager pm = activity.getPackageManager();
        String ownPackage = activity.getPackageName();
        WORKER.execute(() -> {
            ArrayList<Entry> found = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            try {
                Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for (ResolveInfo item : pm.queryIntentActivities(query, 0)) {
                    if (request != generation) return;
                    ActivityInfo info = item.activityInfo;
                    if (info == null || !info.enabled || !info.exported || ownPackage.equals(info.packageName)) continue;
                    CharSequence title;
                    try { title = item.loadLabel(pm); }
                    catch (RuntimeException removed) { continue; }
                    Entry app = new Entry(info, title);
                    if (ids.add(app.id)) found.add(app);
                }
                Collator collator = Collator.getInstance();
                found.sort((left, right) -> collator.compare(left.name, right.name));
            } catch (RuntimeException unavailable) {
                ui.post(() -> {
                    if (request != generation) return;
                    retry.setEnabled(true);
                    status.setText("Could not load Android apps. Try refreshing.");
                });
                return;
            }
            ui.post(() -> {
                if (request != generation) return;
                entries.addAll(found);
                loaded = true;
                edit.setEnabled(!entries.isEmpty());
                retry.setEnabled(true);
                if (!ids.isEmpty() && pins.retainAll(ids)) savePins();
                showResults();
            });
        });
    }

    private void showResults() {
        if (!loaded) return;
        int snapshot = ++page;
        String term = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        results.removeAllViews();
        int count = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (Entry entry : entries) {
                boolean pinned = pins.contains(entry.id);
                if (pinned != (pass == 0) || !entry.key.contains(term)) continue;
                if (++count <= LIMIT) addRow(entry, pinned, snapshot);
            }
        }
        String summary = entries.isEmpty() ? "No launcher apps visible."
                : count == 0 ? "No matches. Try another name."
                : count > LIMIT ? "Showing " + LIMIT + " of " + count
                : count + (count == 1 ? " app" : " apps");
        status.setText(editing ? "Tap to pin or unpin · " + pins.size() + "/" + LIMIT
                : summary + " · " + pins.size() + " pinned");
    }

    private void addRow(Entry entry, boolean pinned, int snapshot) {
        int available = Math.min(630, activity.getResources().getConfiguration().screenWidthDp) - 72;
        int cols = Math.max(1, Math.min(4, available / Math.round(70 * activity.getResources().getConfiguration().fontScale)));
        int rows = results.getChildCount();
        LinearLayout row = rows == 0 ? null : (LinearLayout) results.getChildAt(rows - 1);
        if (row == null || row.getChildCount() >= cols) {
            row = new LinearLayout(activity);
            row.setWeightSum(cols);
            add(results, row, 6);
        }
        String label = (pinned ? "★ " : "") + entry.name;
        Button open = button(label, false, v -> {
            if (!editing) { launch(entry); return; }
            if (!pins.remove(entry.id)) {
                if (pins.size() >= LIMIT) {
                    status.setText("All eight pins are in use. Unpin an app first.");
                    return;
                }
                pins.add(entry.id);
            }
            savePins();
            showResults();
        });
        String pkg = entry.component.getPackageName();
        String action = !editing ? "Open " : pinned ? "Unpin " : "Pin ";
        open.setContentDescription(action + entry.name + ", " + pkg);
        open.setTooltipText(entry.name + "\n" + pkg);
        open.setGravity(Gravity.CENTER);
        open.setTextSize(13);
        open.setTextColor(pinned ? accent : ink);
        open.setMinLines(2);
        open.setMaxLines(2);
        open.setEllipsize(TextUtils.TruncateAt.END);
        open.setPadding(dp(2), dp(6), dp(2), dp(6));
        open.setCompoundDrawablePadding(dp(5));
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(null, new Glyph(5, muted, dp(36)), null, null);
        if (!pinned && !editing) {
            open.setBackground(new RippleDrawable(ColorStateList.valueOf(0x222856d6), round(surface, 12), null));
        }
        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(0, -2, 1);
        spacing.setMarginStart(dp(2));
        spacing.setMarginEnd(dp(2));
        row.addView(open, spacing);

        PackageManager pm = activity.getPackageManager();
        int size = dp(36);
        WORKER.execute(() -> {
            if (snapshot != page) return;
            try {
                Drawable icon = pm.getActivityIcon(entry.component);
                ui.post(() -> {
                    if (snapshot != page || icon == null) return;
                    icon.setBounds(0, 0, size, size);
                    open.setCompoundDrawablesRelative(null, icon, null, null);
                });
            } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                // Keep the labelled action if an icon is unavailable.
            }
        });
    }

    private void savePins() {
        prefs.edit().putStringSet("pins", new HashSet<>(pins)).apply();
    }

    private void launch(Entry entry) {
        try {
            activity.startActivity(Intent.makeMainActivity(entry.component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            status.setText("This app is unavailable. Refresh the list and try again.");
        }
    }

    private int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }

    private void glyph(TextView text, int kind, int color) {
        text.setCompoundDrawablePadding(dp(8));
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(kind, color, dp(20)), null, null, null);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        parent.addView(child, lp);
    }

    private LinearLayout section(String title) {
        LinearLayout box = column();
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(round(surface, 20));
        line(box, title, true);
        add(panel, box, panel.getChildCount() == 0 ? 0 : 12);
        return box;
    }

    private TextView line(LinearLayout parent, String value, boolean heading) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextSize(heading ? 18 : 14);
        text.setTextColor(heading ? ink : muted);
        if (heading) text.setTypeface(Typeface.DEFAULT_BOLD);
        add(parent, text, heading ? 0 : 8);
        return text;
    }

    private GradientDrawable round(int fill, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radius));
        bg.setColor(fill);
        return bg;
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button b = new Button(activity);
        b.setText(label);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(dp(64));
        b.setMinimumWidth(dp(64));
        b.setTextSize(15);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        b.setTextColor(new ColorStateList(states, new int[]{muted, primary ? Color.WHITE : accent}));
        b.setStateListAnimator(null);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable fill = round(tint, 12);
        fill.setColor(new ColorStateList(states, new int[]{tint, primary ? BLUE : tint}));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x24000000 : 0x222856d6), fill, null));
        b.setOnClickListener(listener);
        return b;
    }
}
