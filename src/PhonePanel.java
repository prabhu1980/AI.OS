// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** All calls and messages finish in an Android app, under the user's control. */
final class PhonePanel {
    private static final int PICK = 0x4149;
    private static final int BLUE = 0xff2856d6;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private final Activity activity;
    private final boolean dark;
    private final int ink, muted, accent, surface;
    private final LinearLayout panel;
    private final EditText recipient, message;
    private final Button pick, contact;
    private final TextView status;
    private String selectedName, selectedPhone;

    PhonePanel(Activity a, boolean dark) {
        activity = a;
        this.dark = dark;
        ink = dark ? 0xfff6f8ff : 0xff161e30;
        muted = dark ? 0xffb9c4d9 : 0xff495772;
        accent = dark ? 0xffa7c5ff : BLUE;
        surface = dark ? 0xff171c28 : Color.WHITE;
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(14), dp(14), dp(14));
        panel.setBackground(round(surface, 20));
        recipient = field("Phone number", "Enter a number", true);
        pick = button("Contacts", 13, false, v -> choose());
        pair(pick, button("Open dialer", 2, false, v -> compose(false)));
        contact = button("Review contact for iOS", 17, false, v -> reviewContact());
        contact.setVisibility(View.GONE);
        add(contact, 8);
        status = text("", false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        add(status, 8);
        recipient.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int s, int c, int n) {}
            @Override public void onTextChanged(CharSequence t, int s, int b, int c) {}
            @Override public void afterTextChanged(Editable text) {
                selectedName = selectedPhone = null;
                contact.setVisibility(View.GONE);
                status.setVisibility(View.GONE);
            }
        });
        message = field("Message", "Write a draft", false);
        pair(button("Tidy text", 16, false, v -> previewTidy()),
                button("Messages", 11, true, v -> compose(true)));
        add(text("Confirm calls and texts in Android. Carrier charges may apply.", false), 10);
    }

    private void pair(Button first, Button second) {
        if (activity.getResources().getConfiguration().fontScale > 1.1f
                || activity.getResources().getConfiguration().screenWidthDp < 350) {
            add(first, 8);
            add(second, 8);
            return;
        }
        LinearLayout row = new LinearLayout(activity);
        row.addView(first, new LinearLayout.LayoutParams(0, MATCH, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, MATCH, 1.1f);
        right.setMarginStart(dp(8));
        row.addView(second, right);
        add(row, 8);
    }

    View view() { return panel; }
    String number() { return recipient.getText().toString(); }
    String body() { return message.getText().toString(); }

    void fill(String number, String body) {
        recipient.setText(number == null ? "" : number);
        message.setText(body == null ? "" : body);
    }

    private void compose(boolean sms) {
        String phone = SmartActions.phone(number());
        if (phone.isEmpty()) {
            recipient.setError("Enter 7 to 15 digits with an optional country code.");
            recipient.requestFocus();
            return;
        }
        if (sms && body().length() > 16384) {
            message.setError("Shorten this draft to 16,384 characters or fewer.");
            message.requestFocus();
            return;
        }
        openGuest(activity, sms ? "sms" : "dial", phone, sms ? body() : "");
    }

    /** Hand a foreground user action to Android. Android owns the final call/send confirmation. */
    static void openGuest(Activity a, String action, String target, String body) {
        if (a == null || Looper.myLooper() != Looper.getMainLooper()
                || a.isFinishing() || a.isDestroyed() || !a.hasWindowFocus()
                || a.isInPictureInPictureMode()) return;
        KeyguardManager lock = a.getSystemService(KeyguardManager.class);
        PowerManager power = a.getSystemService(PowerManager.class);
        if (lock == null || lock.isKeyguardLocked() || power == null || !power.isInteractive()) return;
        SmartActions.Suggestion request = SmartActions.guestPhone(action, target, body);
        if (request == null) {
            Toast.makeText(a, "Check the number and keep the message under 16 KiB.", Toast.LENGTH_LONG).show();
            return;
        }
        boolean sms = "sms".equals(request.kind);
        Intent intent = sms
                ? new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + request.target))
                        .putExtra("sms_body", request.body)
                : new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + request.target));
        try {
            TelecomManager telecom = a.getSystemService(TelecomManager.class);
            String handler = sms ? Telephony.Sms.getDefaultSmsPackage(a)
                    : telecom == null ? null : telecom.getDefaultDialerPackage();
            if (handler != null && !handler.isEmpty()) intent.setPackage(handler);
        } catch (SecurityException unavailable) {
            // Restricted Android profiles may hide the default. Android resolves the safe intent.
        }
        open(a, intent);
    }

    static void dispatch(Activity a, SmartActions.Suggestion suggestion) {
        if (a == null || a.isFinishing() || a.isDestroyed() || suggestion == null) return;
        String target = suggestion.target, body = suggestion.body;
        if (body.length() > 16384) {
            Toast.makeText(a, "Shorten the text before sharing it.", Toast.LENGTH_LONG).show();
            return;
        }
        Intent intent;
        switch (suggestion.kind) {
            case "dial":
            case "sms":
                openGuest(a, suggestion.kind, target, body);
                return;
            case "email":
                if (!"email".equals(SmartActions.suggest(target).kind)) return;
                String mailto = "mailto:" + Uri.encode(target, "@") + "?body=" + Uri.encode(body);
                intent = new Intent(Intent.ACTION_SENDTO, Uri.parse(mailto)).putExtra(Intent.EXTRA_TEXT, body);
                break;
            case "web":
                if (!"web".equals(SmartActions.suggest(target).kind)) return;
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target)).addCategory(Intent.CATEGORY_BROWSABLE);
                break;
            case "share":
                if (body.trim().isEmpty()) {
                    Toast.makeText(a, "Enter some text to share.", Toast.LENGTH_SHORT).show();
                    return;
                }
                intent = Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, body), "Share text");
                break;
            default: return;
        }
        open(a, intent);
    }

    private static void open(Activity a, Intent intent) {
        try {
            a.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            new AlertDialog.Builder(a).setTitle("No available app")
                    .setMessage("Enable an Android app for this action and try again. Your draft is unchanged.")
                    .setPositiveButton("Close", null).show();
        }
    }

    private void choose() {
        try {
            activity.startActivityForResult(new Intent(Intent.ACTION_PICK).setType(Phone.CONTENT_TYPE), PICK);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            notice("Contact picker unavailable. Enter the number above.");
        }
    }

    boolean picked(int request, int result, Intent data) {
        if (request != PICK) return false;
        if (result != Activity.RESULT_OK) return true;
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !"content".equals(uri.getScheme())
                || !ContactsContract.AUTHORITY.equals(uri.getAuthority())
                || uri.getLastPathSegment() == null || !uri.getLastPathSegment().matches("[0-9]+")) {
            notice("No readable contact selected. Enter a number instead.");
            return true;
        }
        String before = number();
        pick.setEnabled(false);
        notice("Reading selected number…");
        new Thread(() -> {
            String[] choice = readContact(uri);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                pick.setEnabled(true);
                if (!before.equals(number())) return;
                if (choice == null) {
                    notice("Could not read this number. Enter it above or pick another contact.");
                    return;
                }
                recipient.setText(choice[1]);
                selectedName = choice[0];
                selectedPhone = choice[1];
                notice(selectedName);
                contact.setVisibility(View.VISIBLE);
            });
        }, "AIOS-selected-contact").start();
        return true;
    }

    private String[] readContact(Uri uri) {
        String[] fields = {Phone.DISPLAY_NAME, Phone.NUMBER};
        try (Cursor cursor = activity.getContentResolver().query(uri, fields, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            String phone = SmartActions.phone(cursor.getString(1));
            if (phone.isEmpty()) return null;
            String name = cursor.getString(0);
            if (cursor.moveToNext()) return null;
            if (name == null || name.length() > 256) name = "";
            name = name.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202a-\\u202e\\u2066-\\u2069]+", " ").trim();
            return new String[]{name.isEmpty() ? phone : name, phone};
        } catch (RuntimeException unavailable) {
            return null; // The picker can revoke its single-contact grant.
        }
    }

    private void reviewContact() {
        String name = selectedName, phone = selectedPhone;
        if (name == null || phone == null || !phone.equals(number())) return;
        dialog().setTitle("Copy this contact to iOS?")
                .setMessage(name + "\n" + phone + "\n\nOnly this name and number will be saved as a vCard in Files → On My iPhone → AIOS.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Copy to iOS", (d, w) -> writeCard(name, phone)).show();
    }

    private void writeCard(String name, String phone) {
        contact.setEnabled(false);
        notice("Copying contact…");
        new Thread(() -> {
            String result;
            try {
                // Resolve Android's app-private directory alias only. GuestFolder must inspect
                // the guest's root and each descendant without following symbolic links.
                File home = Device.PHONE.home(activity).getCanonicalFile();
                File folder = GuestFolder.locate(new File(home, "root"));
                String fileName = "Contact-" + System.currentTimeMillis() + ".vcf";
                try (ByteArrayInputStream in = new ByteArrayInputStream(vCard(name, phone))) {
                    File file = GuestFolder.put(folder, fileName, in);
                    result = "Open " + file.getName() + " in Files → On My iPhone → AIOS to import it.";
                }
            } catch (IOException | RuntimeException error) {
                result = "Could not save the contact. Open Files in iOS, create a folder under On My iPhone and check free space.";
            }
            String finalResult = result;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                contact.setEnabled(true);
                notice(finalResult);
            });
        }, "AIOS-contact-export").start();
    }

    // vCard 3.0 text escaping and 75-octet folding, preserving each Unicode code point.
    static byte[] vCard(String name, String phone) {
        if (phone == null || phone.isEmpty() || !phone.equals(SmartActions.phone(phone))) {
            throw new IllegalArgumentException("Invalid vCard phone number");
        }
        String escaped = name.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r", "").replace("\n", "\\n");
        StringBuilder out = new StringBuilder("BEGIN:VCARD\r\nVERSION:3.0\r\n");
        for (String line : new String[]{"N:" + escaped + ";;;;", "FN:" + escaped, "TEL;TYPE=VOICE:" + phone}) {
            int length = 0;
            for (int i = 0; i < line.length();) {
                int cp = line.codePointAt(i);
                int bytes = cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
                if (length + bytes > 75) {
                    out.append("\r\n ");
                    length = 1;
                }
                out.appendCodePoint(cp);
                i += Character.charCount(cp);
                length += bytes;
            }
            out.append("\r\n");
        }
        return out.append("END:VCARD\r\n").toString().getBytes(StandardCharsets.UTF_8);
    }

    private void previewTidy() {
        String original = body();
        String tidy = original.trim().replace("\r\n", "\n").replaceAll("[ \\t]+", " ")
                .replaceAll(" *\\n *", "\n").replaceAll("\\n{3,}", "\n\n");
        if (tidy.isEmpty()) {
            message.setError("Write a draft first.");
            message.requestFocus();
            return;
        }
        if (tidy.equals(original)) {
            Toast.makeText(activity, "Spacing is already tidy.", Toast.LENGTH_SHORT).show();
            return;
        }
        dialog().setTitle("Preview spacing").setMessage(tidy)
                .setNegativeButton("Keep original", null)
                .setPositiveButton("Use draft", (d, w) -> message.setText(tidy)).show();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(activity, dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private void notice(String text) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    private int dp(int units) {
        return Math.round(units * activity.getResources().getDisplayMetrics().density);
    }

    private void add(View view, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(top);
        panel.addView(view, p);
    }

    private GradientDrawable round(int fill, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private TextView text(String value, boolean heading) {
        TextView label = new TextView(activity);
        label.setText(value);
        label.setTextSize(heading ? 16 : 14);
        label.setTextColor(heading ? ink : muted);
        if (heading) label.setTypeface(Typeface.DEFAULT_BOLD);
        return label;
    }

    private EditText field(String name, String hint, boolean phone) {
        EditText field = new EditText(activity);
        field.setId(View.generateViewId());
        TextView label = text(name, true);
        label.setLabelFor(field.getId());
        add(label, phone ? 0 : 14);
        field.setTextSize(16);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setHint(hint);
        field.setPadding(dp(12), dp(12), dp(12), dp(12));
        field.setMinHeight(dp(50));
        if (phone) {
            // Request the phone keypad without silently stripping unsafe characters from pasted text.
            field.setSingleLine(true);
            field.setRawInputType(InputType.TYPE_CLASS_PHONE);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
        } else {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            field.setMinLines(2);
            field.setMaxLines(8);
            field.setGravity(Gravity.TOP | Gravity.START);
        }
        GradientDrawable rest = round(surface, 12);
        rest.setStroke(dp(1), dark ? 0xff8490ac : 0xff76849c);
        GradientDrawable focus = round(surface, 12);
        focus.setStroke(dp(2), accent);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focus);
        states.addState(new int[]{}, rest);
        field.setBackground(states);
        add(field, 8);
        return field;
    }

    private Button button(String title, int icon, boolean primary, View.OnClickListener listener) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.WHITE : accent);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(
                new Glyph(icon, primary ? Color.WHITE : accent, dp(20)), null, null, null);
        b.setCompoundDrawablePadding(dp(6));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setStateListAnimator(null);
        int fill = primary ? BLUE : dark ? 0xff23304a : 0xffedf2ff;
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x24000000 : 0x222856d6),
                round(fill, 12), null));
        b.setOnClickListener(listener);
        return b;
    }
}
