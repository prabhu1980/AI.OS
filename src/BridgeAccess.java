// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

/** A single tap opens the bridge. No accessibility events or window contents are requested. */
public final class BridgeAccess extends AccessibilityService {
    private AccessibilityButtonController controller;
    private final AccessibilityButtonController.AccessibilityButtonCallback button =
            new AccessibilityButtonController.AccessibilityButtonCallback() {
                @Override public void onClicked(AccessibilityButtonController source) {
                    try {
                        ConsoleActivity.openBridge(BridgeAccess.this, null);
                    } catch (ActivityNotFoundException | SecurityException unavailable) {
                        Toast.makeText(BridgeAccess.this, R.string.bridge_access_failed, Toast.LENGTH_LONG).show();
                    }
                }
            };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        detach();
        controller = getAccessibilityButtonController();
        if (controller != null) controller.registerAccessibilityButtonCallback(button);
    }

    private void detach() {
        if (controller != null) controller.unregisterAccessibilityButtonCallback(button);
        controller = null;
    }

    @Override public void onDestroy() {
        detach();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent ignored) {}
    @Override public void onInterrupt() {}
}
