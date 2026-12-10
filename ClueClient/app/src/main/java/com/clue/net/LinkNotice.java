package com.clue.net;

import java.util.Locale;

/**
 * Rubylight's link notice, control message 0x5538.
 *
 * <p>The client asks for notices once the stream starts with a 4-byte request
 * (version 1, flags bit 0 = enabled, 2 reserved bytes), sent reliably. The host then sends a
 * 12-byte notice whenever it moves the video bitrate to follow the network, at most once a
 * second: version 1, state (0 full, 1 limited, 2 floor), reason (0 none, 1 network), one
 * reserved byte, then the requested ("ceiling") and current encoder bitrates as little-endian
 * u32 kbps. Bytes past the 12 are ignored.
 *
 * <p>Reimplemented from the documented wire format; validation follows Rubylight's
 * {@code LinkNotice::decode}: an unknown version, state or reason, a zero bitrate, a limited
 * state without a reason, or a full state with one rejects the notice.
 */
public final class LinkNotice {
    public static final int VERSION = 1;
    public static final int REQUEST_BYTES = 4;
    public static final int NOTICE_BYTES = 12;
    /** Rubylight's client drops longer messages for this id. */
    public static final int MAX_BYTES = 256;

    public static final int STATE_FULL = 0;
    public static final int STATE_LIMITED = 1;
    public static final int STATE_FLOOR = 2;

    public static final int REASON_NONE = 0;
    public static final int REASON_NETWORK = 1;

    public final int state;
    public final int reason;
    public final long ceilingKbps;
    public final long currentKbps;

    private LinkNotice(int state, int reason, long ceilingKbps, long currentKbps) {
        this.state = state;
        this.reason = reason;
        this.ceilingKbps = ceilingKbps;
        this.currentKbps = currentKbps;
    }

    /** The request that turns notices on (or off). */
    public static byte[] encodeRequest(boolean enabled) {
        return new byte[] {VERSION, (byte) (enabled ? 1 : 0), 0, 0};
    }

    /** The notice in {@code payload}, or null when it is not a valid one. */
    public static LinkNotice decode(byte[] payload) {
        if (payload == null || payload.length < NOTICE_BYTES || payload.length > MAX_BYTES) {
            return null;
        }
        if ((payload[0] & 0xFF) != VERSION) {
            return null;
        }
        int state = payload[1] & 0xFF;
        int reason = payload[2] & 0xFF;
        if (state > STATE_FLOOR || reason > REASON_NETWORK) {
            return null;
        }
        long ceiling = u32(payload, 4);
        long current = u32(payload, 8);
        if (ceiling == 0 || current == 0) {
            return null;
        }
        if ((state == STATE_FULL) != (reason == REASON_NONE)) {
            return null;
        }
        return new LinkNotice(state, reason, ceiling, current);
    }

    /** Whether the host holds the bitrate below the one the client asked for. */
    public boolean limited() {
        return state != STATE_FULL;
    }

    /** "15" or "4.5": whole Mbps from 10 up, one decimal below. */
    public String currentMbps(Locale locale) {
        double mbps = currentKbps / 1000.0;
        return mbps >= 10 ? String.format(locale, "%.0f", mbps) : String.format(locale, "%.1f", mbps);
    }

    @Override
    public String toString() {
        return "LinkNotice{state=" + state + ", reason=" + reason
                + ", ceiling=" + ceilingKbps + " kbps, current=" + currentKbps + " kbps}";
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL) | (b[off + 1] & 0xFFL) << 8 | (b[off + 2] & 0xFFL) << 16 | (b[off + 3] & 0xFFL) << 24;
    }

    /**
     * What the stream shows for the notices received so far. A full-rate notice clears the
     * shown notice; Rubylight never sends one first, so a full notice with nothing shown is a
     * no-op. Not thread-safe: feed it from one thread.
     */
    public static final class Tracker {
        private LinkNotice shown;

        /** Applies a received payload; returns true when what is shown changed. */
        public boolean onPayload(byte[] payload) {
            LinkNotice notice = decode(payload);
            if (notice == null) {
                return false;
            }
            if (!notice.limited()) {
                boolean changed = shown != null;
                shown = null;
                return changed;
            }
            boolean changed = shown == null || shown.state != notice.state || shown.currentKbps != notice.currentKbps;
            shown = notice;
            return changed;
        }

        /** The notice to show, or null when the host is at the requested bitrate. */
        public LinkNotice shown() {
            return shown;
        }

        /** Forgets the notice, as when a stream (re)starts. */
        public void reset() {
            shown = null;
        }
    }
}
