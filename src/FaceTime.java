// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Browser handoff only. Never put the invitation fragment in a view or saved state. */
final class FaceTime {
    private static final String CHROME = "com.android.chrome", EDGE = "com.microsoft.emmx";
    private static final String HELP = "https://support.apple.com/en-us/109364";
    private final Activity a;
    private final int ink, dim, surface, accent, tint;
    private String invite;
    private TextView status;
    private Button chrome, edge, paste, clear;

    FaceTime(Activity activity, boolean dark, String shared) {
        a = activity;
        invite = FaceTimeInvite.find(shared);
        ink = dark ? 0xfff5f7ff : 0xff10182c;
        dim = dark ? 0xffb4bfd5 : 0xff4e5c74;
        surface = dark ? 0xff151a23 : Color.WHITE;
        accent = dark ? 0xffa7c5ff : 0xff2856d6;
        tint = dark ? 0xff202f4b : 0xffe6edff;
    }

    View view() {
        LinearLayout panel = new LinearLayout(a) {
            private boolean shown;
            @Override protected void onDetachedFromWindow() {
                invite = null;
                super.onDetachedFromWindow();
            }
            @Override protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                if (visibility == VISIBLE) shown = true;
                else if (shown && invite != null) show(null, null);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(surface, 20));
        panel.setPadding(dp(16), dp(16), dp(16), dp(16));
        label(panel, "Join a FaceTime call", true);
        status = label(panel, "", false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        chrome = button(panel, "Join in Chrome", 19, true, v -> join(CHROME));
        edge = button(panel, "Join in Edge", 19, false, v -> join(EDGE));
        paste = button(panel, "Paste invitation", 16, false, v -> paste());
        clear = button(panel, "Clear invitation", 18, false, v -> show(null, null));
        label(panel, "In your browser", true);
        label(panel, "Use the latest Chrome or Edge. Enter your name and tap Continue. Allow camera and microphone access if prompted.", false);
        label(panel, "Tap Join and wait for the host to let you in. Tap Leave to end the call.", false);
        button(panel, "Apple’s FaceTime guide", 7, false, v -> {
            if (!foreground()) return;
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(HELP)).addCategory(Intent.CATEGORY_BROWSABLE));
            } catch (ActivityNotFoundException | SecurityException error) {
                status.setText("Open support.apple.com/en-us/109364 in a browser.");
            }
        });
        show(invite, null);
        return panel;
    }

    private void show(String link, String message) {
        invite = link;
        boolean ready = invite != null;
        status.setText(message != null ? message : ready
                ? "Invitation ready · facetime.apple.com\nOnly join if you trust the sender."
                : "Ask the host for a FaceTime link. Paste it here or share the invitation to AIOS from another app.");
        chrome.setVisibility(ready ? View.VISIBLE : View.GONE);
        edge.setVisibility(ready ? View.VISIBLE : View.GONE);
        clear.setVisibility(ready ? View.VISIBLE : View.GONE);
        paste.setText(ready ? "Paste a different link" : "Paste invitation");
        style(paste, 16, !ready);
    }

    private boolean foreground() {
        KeyguardManager lock = a.getSystemService(KeyguardManager.class);
        return !a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus()
                && lock != null && !lock.isKeyguardLocked();
    }

    private void paste() {
        if (!foreground()) return;
        try {
            ClipboardManager manager = a.getSystemService(ClipboardManager.class);
            ClipData clip = manager == null ? null : manager.getPrimaryClip();
            if (clip != null && clip.getItemCount() == 1) {
                ClipData.Item item = clip.getItemAt(0);
                // Never dereference a content URI or ask a provider to coerce an item.
                CharSequence raw = item.getText();
                if (raw == null && item.getUri() != null) raw = item.getUri().toString();
                if (raw != null && raw.length() <= FaceTimeInvite.MAX_TEXT) {
                    String link = FaceTimeInvite.find(raw.toString());
                    if (link != null) { show(link, null); return; }
                }
            }
        } catch (RuntimeException unavailable) {
            show(null, "Clipboard unavailable. Share the invitation to AIOS instead.");
            return;
        }
        show(null, "Copy one complete facetime.apple.com invitation and try again.");
    }

    private void join(String browser) {
        if (!foreground()) return;
        String link = FaceTimeInvite.find(invite);
        if (link == null) { show(null, null); return; }
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link))
                    .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(browser));
            show(null, "Invitation cleared. Paste it again to rejoin.");
        } catch (ActivityNotFoundException | SecurityException blocked) {
            status.setText(CHROME.equals(browser)
                    ? "Chrome unavailable. Try Edge or install the latest Chrome."
                    : "Edge unavailable. Try Chrome or install the latest Edge.");
        }
    }

    private TextView label(LinearLayout panel, String value, boolean title) {
        TextView label = new TextView(a);
        label.setText(value);
        label.setTextSize(title ? 18 : 15);
        label.setTextColor(title ? ink : dim);
        label.setLineSpacing(dp(2), 1);
        if (title) label.setTypeface(Typeface.DEFAULT_BOLD);
        add(panel, label, panel.getChildCount() == 0 ? 0 : title ? 20 : 8);
        return label;
    }

    private Button button(LinearLayout panel, String value, int icon, boolean primary, View.OnClickListener listener) {
        Button b = new Button(a);
        b.setText(value);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackgroundTintList(null);
        b.setStateListAnimator(null);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setCompoundDrawablePadding(dp(8));
        b.setOnClickListener(listener);
        b.setFilterTouchesWhenObscured(true);
        style(b, icon, primary);
        add(panel, b, 10);
        return b;
    }

    private void style(Button b, int icon, boolean primary) {
        int color = primary ? Color.WHITE : accent;
        b.setTextColor(color);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x3fffffff : 0x222856d6),
                round(primary ? 0xff2856d6 : tint, 15), null));
        b.setPadding(dp(12), dp(9), dp(12), dp(9));
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(icon, color, dp(20)), null, null, null);
    }

    private void add(LinearLayout parent, View child, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(gap);
        parent.addView(child, lp);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private int dp(int n) { return Math.round(n * a.getResources().getDisplayMetrics().density); }
}
