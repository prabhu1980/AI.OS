// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One QMUX connection. DMS, UIM, NAS and VOICE describe a simulated line:
 * a null IMEI, a card with no secrets, test-network voice registration and
 * one call state machine. Nothing here places a carrier call or bridges audio.
 * The review callback is retained so older call sites still compile. Simulated
 * dial does not invoke it. A guest call must not open the Android dialer.
 *
 * Wire references from the libqmi contributors, release 1.36.0
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-ctl.json#L36-L149
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-device.h#L234
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-voice.json#L104-L117
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L113-L126
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/qmicli/qmicli-helpers.c#L698-L718
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L26-L39
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/data/qmi-service-wms.json#L422-L453
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-enums-wms.h#L385-L433
 * https://github.com/linux-mobile-broadband/libqmi/blob/1.36.0/src/libqmi-glib/qmi-errors.h
 */
final class QmiSession {
    private static final int CTL = 0, DMS = QmiDms.SERVICE, WMS = 5, VOICE = 9, UIM = QmiUim.SERVICE;
    private static final int VERSION = 0x21, ALLOCATE = 0x22, RELEASE = 0x23, SYNC = 0x27;
    private static final int SUPPORTED = 0x1e;
    private static final int DIAL = 0x20, SET_REPORT = 0x01, SET_ROUTES = 0x32;
    private static final int CTL_HEADER = 12, SERVICE_HEADER = 13;
    private static final int MALFORMED = 1, EXHAUSTED = 5, INVALID_CLIENT = 7, CALL_FAILED = 14;
    private static final int INVALID_TRANSACTION = 22, INVALID_SERVICE = 31, INVALID_COMMAND = 71;
    private static final int NOT_SUPPORTED = 94;
    private static final int CLASS_ONE = 1, NO_CLASS = 4;
    // Revision 0.1 identifies our partial implementations, not a hardware modem
    // or the version of the libqmi library. Never infer service from the SIM.
    private static final int NAS = QmiNas.SERVICE;
    private static final byte[] VERSIONS = versionList(CTL, DMS, NAS, WMS, VOICE, UIM);
    private static final byte[] WMS_MESSAGES = supported(SET_REPORT, SET_ROUTES);
    private static final byte[] VOICE_MESSAGES = supported(
            QmiVoice.REGISTER, DIAL, QmiVoice.END, QmiVoice.ANSWER, QmiVoice.GET_ALL);

    // Never reuse a client ID on this connection. An old queued packet cannot
    // address a replacement client. A new connection gets an independent session.
    private int nextClient = 1;
    private int voice, wms, nas, dms, uim, routes;
    private int callId, callTx, callState, callHash;
    private int waitId, waitTx, waitHash;
    private final List<byte[]> indications = new ArrayList<>();
    private long subscriptionRevision;
    private Supplier<QmiNas.State> network;
    private boolean reports, closed;
    private Consumer<String> review;
    // At most 8 KiB per active service. No phone numbers or message data retained.
    private final BitSet voiceSeen = new BitSet();
    private final BitSet wmsSeen = new BitSet();

    /** The sink must only enqueue a foreground review, never wait for a decision. */
    QmiSession(Consumer<String> review) {
        this(review, () -> QmiNas.State.UNKNOWN);
    }

    QmiSession(Consumer<String> review, Supplier<QmiNas.State> network) {
        this.review = review;
        this.network = network;
    }

    private static int le16(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8);
    }

    private static void put16(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
    }

    private static byte[] versionList(int... services) {
        byte[] list = new byte[1 + 5 * services.length];
        list[0] = (byte) services.length;
        for (int i = 0; i < services.length; i++) {
            int pos = 1 + 5 * i;
            list[pos] = (byte) services[i];
            put16(list, pos + 1, 0);
            put16(list, pos + 3, 1);
        }
        return list;
    }

    private static byte[] supported(int... commands) {
        BitSet bits = new BitSet();
        bits.set(SUPPORTED);
        for (int command : commands) bits.set(command);
        byte[] mask = bits.toByteArray(); // Bit N is message N, low bit first.
        byte[] value = new byte[2 + mask.length];
        put16(value, 0, mask.length);
        System.arraycopy(mask, 0, value, 2, mask.length);
        return value;
    }

    /** Receives one entire request. Drop invalid envelopes without guessing the destination. */
    byte[] receive(byte[] frame) {
        if (frame == null || frame.length < CTL_HEADER || frame.length > 65536) return null;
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
        if (service == NAS) return networkReply(data, client, command);
        if (service == DMS || service == UIM) return identity(data, service, client);
        return dispatch(data, service, client, transaction, command, head);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private byte[] networkReply(byte[] data, int client, int command) {
        Supplier<QmiNas.State> probe;
        synchronized (this) {
            if (closed) return null;
            if (client != nas) return result(data, INVALID_CLIENT);
            probe = network;
        }
        // Telephony Binder calls must not block foreground or disconnect checks.
        QmiNas.State state = QmiNas.State.UNKNOWN;
        boolean serving = command == QmiNas.GET_SERVING_SYSTEM && data.length == SERVICE_HEADER;
        boolean signal = command == QmiNas.GET_SIGNAL && (data.length == SERVICE_HEADER
                || (data.length == SERVICE_HEADER + 5 && data[SERVICE_HEADER] == 0x10
                && (data[SERVICE_HEADER + 1] & 255) == 2 && data[SERVICE_HEADER + 2] == 0));
        if ((serving || signal) && probe != null) {
            try { state = probe.get(); }
            catch (RuntimeException unavailable) { /* A SIM or access may have changed. */ }
        }
        synchronized (this) {
            if (closed) return null;
            if (client != nas) return result(data, INVALID_CLIENT);
            return QmiNas.handle(data, state);
        }
    }

    private synchronized byte[] identity(byte[] data, int service, int client) {
        if (closed) return null;
        int owner = service == DMS ? dms : uim;
        if (owner == 0 || client != owner) return result(data, INVALID_CLIENT);
        return service == DMS ? QmiDms.handle(data) : QmiUim.handle(data);
    }

    private synchronized byte[] dispatch(byte[] data, int service, int client, int transaction,
                                         int command, int head) {
        if (closed) return null;
        if (service == CTL) return control(data, command);
        if (service == VOICE) return voice(data, client, transaction, command, head);
        if (service != WMS) return result(data, INVALID_SERVICE);
        if (client != (service == WMS ? wms : voice)) return result(data, INVALID_CLIENT);
        if (command == SUPPORTED) {
            if (data.length != head) return result(data, MALFORMED);
            return response(data, 0, 0x10, service == WMS ? WMS_MESSAGES : VOICE_MESSAGES);
        }
        if (service != WMS || (command != SET_REPORT && command != SET_ROUTES))
            return result(data, INVALID_COMMAND);
        // Replaying an earlier opt-in must not undo a later opt-out.
        if (wmsSeen.get(transaction)) return result(data, INVALID_TRANSACTION);
        wmsSeen.set(transaction);
        subscriptionRevision++;
        if (command == SET_REPORT) {
            reports = false;
            if (!only(data, head, 0x10, 1) || (data[16] & 255) > 1) return result(data, MALFORMED);
            reports = data[16] == 1;
            return result(data, 0);
        }
        routes = parseRoutes(data);
        return result(data, routes == 0 ? NOT_SUPPORTED : 0);
    }

    private static boolean only(byte[] data, int head, int type, int length) {
        return data.length == head + 3 + length && (data[head] & 255) == type
                && le16(data, head + 1) == length;
    }

    private byte[] control(byte[] data, int command) {
        if (command == VERSION || command == SYNC) {
            if (data.length != CTL_HEADER) return result(data, MALFORMED);
            if (command == VERSION) return response(data, 0, 1, VERSIONS);
            // Sync releases all allocations on this channel. A retry is harmless
            // before reallocation. Never rewind nextClient or reopen a closed session.
            clearClients();
            return result(data, 0);
        }
        if (command != ALLOCATE && command != RELEASE) return result(data, INVALID_COMMAND);
        if (!only(data, CTL_HEADER, 1, command == ALLOCATE ? 1 : 2)) return result(data, MALFORMED);
        int service = data[15] & 255;
        if (service != WMS && service != VOICE && service != NAS && service != DMS && service != UIM)
            return result(data, INVALID_SERVICE);
        int client = service == NAS ? nas : service == WMS ? wms : service == VOICE ? voice
                : service == DMS ? dms : uim;
        if (command == ALLOCATE) {
            if (client != 0 || nextClient >= 255) return result(data, EXHAUSTED);
            client = nextClient++;
            if (service == NAS) nas = client;
            else if (service == WMS) wms = client;
            else if (service == VOICE) voice = client;
            else if (service == DMS) dms = client;
            else uim = client;
        } else {
            if (client == 0 || (data[16] & 255) != client) return result(data, INVALID_CLIENT);
            clear(service);
        }
        // Both allocation and release return the affected (service, client) pair.
        return response(data, 0, 1, new byte[] {(byte)service, (byte)client});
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
        return response(data, error, 0, null);
    }

    private static byte[] response(byte[] data, int error, int type, byte[] value) {
        int head = data[4] == CTL ? CTL_HEADER : SERVICE_HEADER;
        int length = 7 + (value == null ? 0 : 3 + value.length);
        byte[] out = new byte[head + length];
        System.arraycopy(data, 0, out, 0, head);
        put16(out, 1, out.length - 1);
        out[3] = (byte) 0x80;
        out[6] = (byte) (data[4] == CTL ? 1 : 2);
        put16(out, head - 2, length);
        out[head] = 2; // Operation Result TLV, two little-endian uint16 values
        out[head + 1] = 4;
        out[head + 3] = (byte) (error == 0 ? 0 : 1);
        put16(out, head + 5, error);
        if (value != null) {
            out[head + 7] = (byte) type;
            put16(out, head + 8, value.length);
            System.arraycopy(value, 0, out, head + 10, value.length);
        }
        return out;
    }

    // Once released, a CID cannot become current again on this connection.
    synchronized int voiceClient() { return voice; }
    synchronized int smsClient() { return wms; }

    // A client can stop and restart reports without changing its client ID.
    synchronized long smsSubscription() { return smsReady() ? subscriptionRevision : 0; }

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

    /** Indications queued by the last request. The caller sends them after the response. */
    synchronized byte[][] takeIndications() {
        if (indications.isEmpty()) return new byte[0][];
        byte[][] out = indications.toArray(new byte[0][]);
        indications.clear();
        return out;
    }

    private void queue(byte[] frame) {
        if (frame != null) indications.add(frame);
    }

    /**
     * One simulated mobile-originated call. Invalid numbers fail. A second call
     * fails while the first is up. Replaying the transaction that created the
     * call returns the same call id and does not emit another indication.
     * Android is not asked to dial.
     */
    private byte[] voice(byte[] data, int client, int transaction, int command, int head) {
        if (client != voice) {
            if (command == DIAL) return QmiVoice.reject(data, CALL_FAILED);
            return result(data, INVALID_CLIENT);
        }
        if (command == SUPPORTED) {
            if (data.length != head) return result(data, MALFORMED);
            return response(data, 0, 0x10, VOICE_MESSAGES);
        }
        if (command == QmiVoice.REGISTER) return result(data, 0);
        if (command == DIAL) return dial(data, transaction);
        if (command == QmiVoice.GET_ALL) {
            if (data.length != head) return result(data, MALFORMED);
            return response(data, 0, 0x10, QmiVoice.describe(callId, callState, waitId, QmiVoice.WAITING));
        }
        if (command == QmiVoice.END || command == QmiVoice.ANSWER) return callControl(data, command);
        return result(data, INVALID_COMMAND);
    }

    /** An id that is not already the active or waiting call. Zero when none remain. */
    private int freshCallId() {
        for (int id = 1; id < 255; id++) {
            if (id != callId && id != waitId) return id;
        }
        return 0;
    }

    private byte[] dial(byte[] data, int transaction) {
        byte[] failure = QmiVoice.reject(data, CALL_FAILED);
        if (failure == null) return null;
        if (voiceSeen.get(transaction)) {
            int hash = Arrays.hashCode(data);
            if (callId != 0 && transaction == callTx && hash == callHash)
                return QmiVoice.started(data, callId);
            if (waitId != 0 && transaction == waitTx && hash == waitHash)
                return QmiVoice.started(data, waitId);
            return failure;
        }
        voiceSeen.set(transaction);
        // One active call and one waiting call. A third dial fails. No audio either way.
        if (QmiVoice.number(data) == null || (callId != 0 && waitId != 0)) return failure;
        int hash = Arrays.hashCode(data);
        if (callId == 0) {
            callId = freshCallId();
            if (callId == 0) return failure;
            callTx = transaction;
            callHash = hash;
            callState = QmiVoice.CONVERSATION;
            queue(QmiVoice.indication(voice, callId, QmiVoice.ORIGINATING));
            queue(QmiVoice.indication(voice, callId, QmiVoice.ALERTING));
            queue(QmiVoice.indication(voice, callId, QmiVoice.CONVERSATION));
            return QmiVoice.started(data, callId);
        }
        waitId = freshCallId();
        if (waitId == 0) return failure;
        waitTx = transaction;
        waitHash = hash;
        queue(QmiVoice.indication(voice, callId, callState, waitId, QmiVoice.WAITING));
        return QmiVoice.started(data, waitId);
    }

    private byte[] callControl(byte[] data, int command) {
        int id = QmiVoice.callId(data, command);
        if (id < 0) return result(data, MALFORMED);
        if (id != callId && id != waitId) return result(data, CALL_FAILED);
        if (command == QmiVoice.ANSWER && callState != QmiVoice.INCOMING)
            return result(data, CALL_FAILED);
        if (command == QmiVoice.END) {
            if (id == waitId) {
                int ended = waitId;
                waitId = 0;
                waitTx = 0;
                waitHash = 0;
                queue(QmiVoice.indication(voice, ended, QmiVoice.FINISHED));
                return response(data, 0, 0x10, new byte[] {(byte) ended});
            }
            int ended = callId;
            queue(QmiVoice.indication(voice, ended, QmiVoice.FINISHED));
            if (waitId != 0) {
                callId = waitId;
                callTx = waitTx;
                callHash = waitHash;
                callState = QmiVoice.CONVERSATION;
                waitId = 0;
                waitTx = 0;
                waitHash = 0;
                queue(QmiVoice.indication(voice, callId, callState));
            } else {
                callId = 0;
                callState = 0;
                callTx = 0;
                callHash = 0;
            }
            return response(data, 0, 0x10, new byte[] {(byte) ended});
        }
        return response(data, 0, 0x10, new byte[] {(byte) id});
    }

    private void clear(int service) {
        if (service == NAS) nas = 0;
        else if (service == DMS) dms = 0;
        else if (service == UIM) uim = 0;
        else if (service == WMS) {
            subscriptionRevision++;
            reports = false;
            wms = routes = 0;
            wmsSeen.clear();
        } else {
            voice = 0;
            voiceSeen.clear();
            callId = 0;
            callState = 0;
            callTx = 0;
            callHash = 0;
            waitId = 0;
            waitTx = 0;
            waitHash = 0;
            indications.clear();
        }
    }

    private void clearClients() {
        clear(NAS);
        clear(DMS);
        clear(UIM);
        clear(VOICE);
        clear(WMS);
    }

    synchronized void close() {
        closed = true;
        network = null;
        review = null;
        clearClients();
    }
}
