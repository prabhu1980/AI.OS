// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.Arrays;
import java.util.BitSet;
import java.util.function.Consumer;

/**
 * One QMUX connection. Only a VOICE review request and live WMS delivery are
 * implemented. No network registration, subscriber identity or carrier call state.
 *
 * Wire references from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-ctl.json#L59-L109
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L26-L39
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L422-L453
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-wms.h#L385-L433
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-errors.h
 */
final class QmiSession {
    private static final int CTL = 0, WMS = 5, VOICE = 9;
    private static final int ALLOCATE = 0x22, RELEASE = 0x23;
    private static final int DIAL = 0x20, SET_REPORT = 0x01, SET_ROUTES = 0x32;
    private static final int CTL_HEADER = 12, SERVICE_HEADER = 13;
    private static final int MALFORMED = 1, EXHAUSTED = 5, INVALID_CLIENT = 7, CALL_FAILED = 14;
    private static final int INVALID_TRANSACTION = 22, INVALID_SERVICE = 31, INVALID_COMMAND = 71;
    private static final int NOT_SUPPORTED = 94;
    private static final int CLASS_ONE = 1, NO_CLASS = 4;

    // Never reuse a client ID on this connection. An old queued packet cannot
    // address a replacement client. A new connection gets an independent session.
    private int nextClient = 1;
    private int voice, wms, routes;
    private boolean reports, closed;
    private Consumer<String> review;
    // At most 8 KiB per active service. No phone numbers or message data retained.
    private final BitSet voiceSeen = new BitSet();
    private final BitSet wmsSeen = new BitSet();

    /** The sink must only enqueue a foreground review, never wait for a decision. */
    QmiSession(Consumer<String> review) {
        this.review = review;
    }

    private static int le16(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8);
    }

    /** Receives one entire request. Drop invalid envelopes without guessing the destination. */
    synchronized byte[] receive(byte[] frame) {
        if (closed || frame == null || frame.length < CTL_HEADER || frame.length > 65536) return null;
        byte[] data = frame.clone();
        try {
            int service = data[4] & 255, client = data[5] & 255;
            boolean control = service == CTL;
            int head = control ? CTL_HEADER : SERVICE_HEADER;
            if (data.length < head || data[0] != 1 || le16(data, 1) != data.length - 1
                    || data[3] != 0 || data[6] != 0 || le16(data, head - 2) != data.length - head
                    || (control ? client != 0 : client == 0 || client == 255)) return null;
            int transaction = control ? data[7] & 255 : le16(data, 7);
            if (transaction == 0) return null;
            int command = le16(data, head - 4);
            if (control) return control(data, command);
            if (service == VOICE && command == DIAL) {
                // Even a valid request gets a definitive guest failure. A separate
                // Android confirmation cannot establish an iOS carrier call.
                byte[] failure = QmiVoice.reject(data, CALL_FAILED);
                if (client == voice && !voiceSeen.get(transaction) && failure != null) {
                    voiceSeen.set(transaction);
                    String number = QmiVoice.number(data);
                    if (number != null && review != null) {
                        try { review.accept(number); }
                        catch (RuntimeException unavailable) { /* Never retry a review. */ }
                    }
                }
                return failure;
            }
            if (service != WMS && service != VOICE) return result(data, INVALID_SERVICE);
            if (client != (service == WMS ? wms : voice)) return result(data, INVALID_CLIENT);
            if (service != WMS || (command != SET_REPORT && command != SET_ROUTES))
                return result(data, INVALID_COMMAND);
            // Replaying an earlier opt-in must not undo a later opt-out.
            if (wmsSeen.get(transaction)) return result(data, INVALID_TRANSACTION);
            wmsSeen.set(transaction);
            if (command == SET_REPORT) {
                reports = false;
                if (!only(data, head, 0x10, 1) || (data[16] & 255) > 1) return result(data, MALFORMED);
                reports = data[16] == 1;
                return result(data, 0);
            }
            routes = parseRoutes(data);
            return result(data, routes == 0 ? NOT_SUPPORTED : 0);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private static boolean only(byte[] data, int head, int type, int length) {
        return data.length == head + 3 + length && (data[head] & 255) == type
                && le16(data, head + 1) == length;
    }

    private byte[] control(byte[] data, int command) {
        if (command != ALLOCATE && command != RELEASE) return result(data, INVALID_COMMAND);
        if (!only(data, CTL_HEADER, 1, command == ALLOCATE ? 1 : 2)) return result(data, MALFORMED);
        int service = data[15] & 255;
        if (service != WMS && service != VOICE) return result(data, INVALID_SERVICE);
        int client = service == WMS ? wms : voice;
        if (command == ALLOCATE) {
            if (client != 0 || nextClient >= 255) return result(data, EXHAUSTED);
            client = nextClient++;
            if (service == WMS) wms = client;
            else voice = client;
        } else {
            if (client == 0 || (data[16] & 255) != client) return result(data, INVALID_CLIENT);
            clear(service);
        }
        // Both allocation and release return the affected (service, client) pair.
        return response(data, 0, service, client);
    }

    private static int parseRoutes(byte[] data) {
        if (data.length < 18) return 0;
        int count = le16(data, 16);
        if (count < 1 || count > 2 || !only(data, SERVICE_HEADER, 1, 2 + 4 * count)) return 0;
        int mask = 0;
        for (int i = 18; i < data.length; i += 4) {
            int kind = data[i + 1] & 255;
            // Point-to-point, no modem storage, TRANSFER_AND_ACK. Android handles
            // the network ACK. TRANSFER_ONLY (2) would require a guest ACK.
            if (data[i] != 0 || (kind != CLASS_ONE && kind != NO_CLASS)
                    || (data[i + 2] & 255) != 255 || data[i + 3] != 3) return 0;
            int bit = 1 << kind;
            if ((mask & bit) != 0) return 0;
            mask |= bit;
        }
        return mask;
    }

    private static byte[] result(byte[] data, int error) {
        return response(data, error, 0, 0);
    }

    private static byte[] response(byte[] data, int error, int service, int client) {
        int head = data[4] == CTL ? CTL_HEADER : SERVICE_HEADER;
        int length = client == 0 ? 7 : 12;
        byte[] out = new byte[head + length];
        System.arraycopy(data, 0, out, 0, head);
        out[1] = (byte) (out.length - 1);
        out[2] = 0;
        out[3] = (byte) 0x80;
        out[6] = (byte) (data[4] == CTL ? 1 : 2);
        out[head - 2] = (byte) length;
        out[head - 1] = 0;
        out[head] = 2; // Operation Result TLV, two little-endian uint16 values
        out[head + 1] = 4;
        out[head + 3] = (byte) (error == 0 ? 0 : 1);
        out[head + 5] = (byte) error;
        out[head + 6] = (byte) (error >>> 8);
        if (client != 0) {
            out[head + 7] = 1;
            out[head + 8] = 2;
            out[head + 10] = (byte) service;
            out[head + 11] = (byte) client;
        }
        return out;
    }

    synchronized boolean smsReady() {
        return !closed && wms != 0 && reports && routes != 0;
    }

    synchronized byte[] incoming(byte[] smsPdu) {
        if (!smsReady()) return null;
        byte[] event = QmiSms.event(wms, smsPdu);
        if (event == null) return null;
        // Inspect the validated PDU copy in the WMS transfer record. Its TP-DCS
        // follows the SMSC, first octet, originator (length, type, value) and TP-PID.
        int tpdu = 24 + 1 + (event[24] & 255);
        int addressBytes = ((event[tpdu + 1] & 255) + 1) / 2;
        int coding = event[tpdu + 4 + addressBytes] & 255;
        int kind = (coding == 0 || coding == 8) ? NO_CLASS : CLASS_ONE;
        if ((routes & (1 << kind)) != 0) return event;
        Arrays.fill(event, (byte) 0);
        return null;
    }

    private void clear(int service) {
        if (service == WMS) {
            reports = false;
            wms = routes = 0;
            wmsSeen.clear();
        } else {
            voice = 0;
            voiceSeen.clear();
        }
    }

    synchronized void close() {
        closed = true;
        review = null;
        clear(VOICE);
        clear(WMS);
    }
}
