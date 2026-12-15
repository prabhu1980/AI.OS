// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

/** A single read of the user's default cellular data connection. No listeners or cache. */
final class AndroidRadio {
    private AndroidRadio() {}

    static QmiNas.State read(Context c) {
        if (c == null || Build.VERSION.SDK_INT < 33) return QmiNas.State.UNKNOWN;
        return sample(new Api33(c));
    }

    // Package-private so tests can model a SIM change between binder calls.
    interface Probe {
        boolean available();
        int preferred();
        int active();
        boolean bind(int subscription);
        int dataState();
        int networkType();
    }

    static QmiNas.State sample(Probe probe) {
        try {
            if (!probe.available()) return QmiNas.State.UNKNOWN;
            // Active may differ from default on opportunistic plans and during calls.
            // Keep the local subscription handle inside this read. Never export it.
            int sub = probe.preferred();
            if (sub < 0 || sub == SubscriptionManager.DEFAULT_SUBSCRIPTION_ID
                    || sub != probe.active() || !probe.bind(sub)
                    || probe.dataState() != TelephonyManager.DATA_CONNECTED)
                return QmiNas.State.UNKNOWN;
            int type = probe.networkType();
            QmiNas.Rat rat = technology(type);
            if (rat == QmiNas.Rat.UNKNOWN || probe.dataState() != TelephonyManager.DATA_CONNECTED
                    || probe.networkType() != type || probe.active() != sub || probe.preferred() != sub)
                return QmiNas.State.UNKNOWN;
            // Cellular data registration alone says nothing about CS voice, IMS,
            // Wi-Fi calling, Internet validation or the Android default route.
            return new QmiNas.State(QmiNas.Registration.IN_SERVICE, QmiNas.Attach.UNKNOWN,
                    QmiNas.Attach.ATTACHED, rat);
        } catch (RuntimeException unavailable) {
            // Permission denied, telephony restarting, or a removed subscription.
            return QmiNas.State.UNKNOWN;
        }
    }

    private static QmiNas.Rat technology(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT: return QmiNas.Rat.CDMA_1X;
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_EHRPD: return QmiNas.Rat.EVDO;
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GSM: return QmiNas.Rat.GSM;
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSPAP: return QmiNas.Rat.UMTS;
            case TelephonyManager.NETWORK_TYPE_LTE: return QmiNas.Rat.LTE;
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA: return QmiNas.Rat.TD_SCDMA;
            case TelephonyManager.NETWORK_TYPE_NR: return QmiNas.Rat.NR5G;
            default: return QmiNas.Rat.UNKNOWN; // Includes IWLAN, iDEN and future types.
        }
    }

    // https://developer.android.com/reference/android/telephony/SubscriptionManager#getActiveDataSubscriptionId()
    // https://developer.android.com/reference/android/telephony/TelephonyManager#getDataState()
    // https://developer.android.com/reference/android/telephony/TelephonyManager#getDataNetworkType()
    private static final class Api33 implements Probe {
        private final Context context;
        private TelephonyManager scoped;

        Api33(Context context) { this.context = context; }

        public boolean available() {
            return context.checkSelfPermission(Manifest.permission.READ_BASIC_PHONE_STATE)
                    == PackageManager.PERMISSION_GRANTED
                    && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY_DATA);
        }

        public int preferred() { return SubscriptionManager.getDefaultDataSubscriptionId(); }
        public int active() { return SubscriptionManager.getActiveDataSubscriptionId(); }

        public boolean bind(int subscription) {
            TelephonyManager manager = context.getSystemService(TelephonyManager.class);
            if (manager == null) return false;
            scoped = manager.createForSubscriptionId(subscription);
            return scoped != null && scoped.getSubscriptionId() == subscription;
        }

        public int dataState() { return scoped.getDataState(); }
        public int networkType() { return scoped.getDataNetworkType(); }
    }
}
