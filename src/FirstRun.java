// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Host preflight only. Account setup belongs to the guest operating system. */
final class FirstRun {
    private static final int BLUE = 0xff2856d6;
    private final Activity a;
    private final Runnable launch;
    private final int ink, dim, surface, accent, tint;
    private TextView network, firmware;
    private Button proceed;

    FirstRun(Activity activity, boolean dark, Runnable launch) {
        a = activity;
        this.launch = launch;
        ink = dark ? 0xfff5f7ff : 0xff10182c;
        dim = dark ? 0xffb4bfd5 : 0xff4e5c74;
        surface = dark ? 0xff151a23 : Color.WHITE;
        accent = dark ? 0xffa7c5ff : BLUE;
        tint = dark ? 0xff23304a : 0xffedf2ff;
    }

    View view() {
        LinearLayout root = column();
        LinearLayout connection = section(root, "Internet on Android", 0);
        network = detail(connection, "");
        pair(connection, action("Wi-Fi", 8, false, v -> Connections.wifi(a)),
                action("Mobile data", 3, false, v -> Connections.mobile(a)));

        LinearLayout setup = section(root, Device.PHONE.name + "  ·  iOS " + Device.PHONE.version, 12);
        firmware = detail(setup, "");
        proceed = action("", 19, true, v -> launch.run());
        add(setup, proceed, 12);
        add(setup, action("Setup guide", 7, false, v -> guide()), 8);

        refresh();
        return root;
    }

    void refresh() {
        if (network == null) return;
        update(network, Connections.summary(a));
        boolean installing = DownloadService.installing() || DownloadService.localRunning();
        boolean busy = installing || DownloadService.running();
        boolean installed = Kernel.hasFirmware(a);
        update(firmware, installing ? "Installing firmware. Keep your phone connected to power."
                : busy ? "Downloading firmware. Return to setup to see progress."
                : installed ? (Setup.needed(a) ? "Firmware installed. Finish the device checks to open iOS."
                        : "Installed on this phone. Your existing iOS session and apps will be used.")
                : spaceSummary());
        update(proceed, busy ? "Return to setup" : installed ? "Continue to iOS" : "Set up iOS");
        // The console already provides a return button above this panel for a live session.
        proceed.setVisibility(Kernel.started() && !Kernel.ended() ? View.GONE : View.VISIBLE);
    }

    private String spaceSummary() {
        long total = Setup.storageNeededWhole(a);
        long local = Setup.storageNeededLocal(a);
        try {
            long free = Setup.freeStorage(a);
            long needed = Setup.storageNeeded(a);
            String info = Setup.bytes(free) + " free on this phone. ";
            if (free < local) return info + "Free up at least " + Setup.bytes(local - free)
                    + " more to install from a local IPSW file.";
            if (free < needed) return info + "Choose a local IPSW file or free up "
                    + Setup.bytes(needed - free) + " more for the download.";
            return info + (needed < total ? "Continue the saved download or choose a local IPSW file."
                    : "Download over Wi-Fi or choose a local IPSW file.");
        } catch (IllegalArgumentException | SecurityException unavailable) {
            return "Allow " + Setup.bytes(total) + " for setup or " + Setup.bytes(local)
                    + " for a local IPSW file.";
        }
    }

    private static void update(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    private void guide() {
        new AlertDialog.Builder(a).setTitle("Setup guide")
                .setMessage("1. Use Android to connect to Wi-Fi. iOS shares the active connection.\n\n"
                        + "2. Start setup and follow the processor, graphics and background checks. Some phones need a computer for the background setting.\n\n"
                        + "3. Download the firmware or choose a matching " + Device.PHONE.name
                        + " IPSW for build " + Device.PHONE.build + ". If interrupted, reopen setup to continue.\n\n"
                        + "4. The first boot opens the iOS Home Screen. Apple Account sign-in is unavailable. Leave Apple credential fields blank.")
                .setPositiveButton("Close", null).show();
    }

    private LinearLayout section(LinearLayout root, String title, int gap) {
        LinearLayout card = column();
        card.setBackground(round(surface, 20));
        card.setPadding(dp(16), dp(15), dp(16), dp(16));
        TextView heading = new TextView(a);
        heading.setText(title);
        heading.setTextSize(18);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(ink);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        add(card, heading, 0);
        add(root, card, gap);
        return card;
    }

    private TextView detail(LinearLayout card, String text) {
        TextView label = new TextView(a);
        label.setText(text);
        label.setTextColor(dim);
        label.setTextSize(14);
        label.setLineSpacing(dp(2), 1);
        add(card, label, 6);
        return label;
    }

    private Button action(String title, int icon, boolean primary, View.OnClickListener listener) {
        Button button = new Button(a);
        int color = primary ? Color.WHITE : accent;
        button.setText(title);
        button.setTextColor(color);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x3fffffff : 0x222856d6),
                round(primary ? BLUE : tint, 15), null));
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(9), dp(12), dp(9));
        button.setMinHeight(dp(48));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(new Glyph(icon, color, dp(20)), null, null, null);
        button.setCompoundDrawablePadding(dp(6));
        button.setOnClickListener(listener);
        return button;
    }

    private void pair(LinearLayout section, Button left, Button right) {
        Configuration config = a.getResources().getConfiguration();
        if (config.screenWidthDp < 370 || config.fontScale > 1.1f) {
            add(section, left, 12);
            add(section, right, 8);
            return;
        }
        LinearLayout row = new LinearLayout(a);
        row.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMarginStart(dp(8));
        row.addView(right, lp);
        add(section, row, 12);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(a);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View view, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(gap);
        parent.addView(view, lp);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
