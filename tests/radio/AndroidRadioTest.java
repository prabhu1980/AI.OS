// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

/** Synthetic probes only. This test never queries device radio state. */
public final class AndroidRadioTest {
    private static class Sample implements AndroidRadio.Probe {
        int first = 5, chosen = 5, after = 5, last = 5;
        int state = TelephonyManager.DATA_CONNECTED, nextState = state;
        int type = TelephonyManager.NETWORK_TYPE_LTE, nextType = type;
        boolean allowed = true, bound, pinned = true;
        int states, types;

        public boolean available() { return allowed; }
        public int preferred() { return bound ? last : first; }
        public int active() { return bound ? after : chosen; }
        public boolean bind(int sub) {
            if (bound || !allowed || first != chosen || first != sub) throw new AssertionError();
            bound = pinned;
            return bound;
        }
        public int dataState() {
            if (!bound) throw new AssertionError();
            return states++ == 0 ? state : nextState;
        }
        public int networkType() {
            if (!bound || states == 0 || state != TelephonyManager.DATA_CONNECTED)
                throw new AssertionError();
            return types++ == 0 ? type : nextType;
        }
    }

    private static void unknown(Sample s) {
        if (AndroidRadio.sample(s) != QmiNas.State.UNKNOWN) throw new AssertionError();
    }

    private static void serving(QmiNas.Rat rat, int... types) {
        for (int type : types) {
            Sample s = new Sample();
            s.type = s.nextType = type;
            QmiNas.State snapshot = AndroidRadio.sample(s);
            if (snapshot.registration != QmiNas.Registration.IN_SERVICE
                    || snapshot.voice != QmiNas.Attach.UNKNOWN || snapshot.packet != QmiNas.Attach.ATTACHED
                    || snapshot.rat != rat || s.states != 2 || s.types != 2) throw new AssertionError();
        }
    }

    public static void main(String[] args) {
        serving(QmiNas.Rat.CDMA_1X, TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_CDMA);
        serving(QmiNas.Rat.EVDO, TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A,
                TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD);
        serving(QmiNas.Rat.GSM, TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_GPRS,
                TelephonyManager.NETWORK_TYPE_EDGE);
        serving(QmiNas.Rat.UMTS, TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP);
        serving(QmiNas.Rat.TD_SCDMA, TelephonyManager.NETWORK_TYPE_TD_SCDMA);
        serving(QmiNas.Rat.LTE, TelephonyManager.NETWORK_TYPE_LTE);
        serving(QmiNas.Rat.NR5G, TelephonyManager.NETWORK_TYPE_NR);
        for (int type : new int[]{TelephonyManager.NETWORK_TYPE_UNKNOWN, TelephonyManager.NETWORK_TYPE_IWLAN,
                TelephonyManager.NETWORK_TYPE_IDEN, -1, 255}) {
            Sample s = new Sample();
            s.type = s.nextType = type;
            unknown(s);
        }
        for (int state : new int[]{TelephonyManager.DATA_UNKNOWN, TelephonyManager.DATA_CONNECTING,
                TelephonyManager.DATA_DISCONNECTED, TelephonyManager.DATA_DISCONNECTING,
                TelephonyManager.DATA_SUSPENDED, TelephonyManager.DATA_HANDOVER_IN_PROGRESS}) {
            Sample s = new Sample();
            s.state = state;
            unknown(s);
            s = new Sample();
            s.nextState = state;
            unknown(s);
        }
        for (int id : new int[]{SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                SubscriptionManager.DEFAULT_SUBSCRIPTION_ID}) {
            Sample s = new Sample();
            s.first = s.chosen = s.after = s.last = id;
            unknown(s);
            if (s.bound) throw new AssertionError();
        }
        Sample s = new Sample();
        s.chosen = 6;
        unknown(s);
        s = new Sample();
        s.after = 6;
        unknown(s);
        s = new Sample();
        s.last = 6;
        unknown(s);
        s = new Sample();
        s.nextType = TelephonyManager.NETWORK_TYPE_IWLAN;
        unknown(s);
        s = new Sample();
        s.nextType = TelephonyManager.NETWORK_TYPE_NR;
        unknown(s);
        s = new Sample();
        s.pinned = false;
        unknown(s);
        s = new Sample();
        s.allowed = false;
        unknown(s);
        unknown(new Sample() { public int networkType() { throw new SecurityException(); } });
        unknown(new Sample() { public int dataState() { throw new UnsupportedOperationException(); } });
        if (AndroidRadio.read(null) != QmiNas.State.UNKNOWN) throw new AssertionError();
        System.out.println("AndroidRadioTest passed");
    }
}
