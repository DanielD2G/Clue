package com.clue.net;

import java.util.Arrays;
import java.util.Locale;

/**
 * What the host of the current stream says it can do, in one place. Every protocol extension Clue
 * speaks is gated here on what the host advertised, never on the host's name or family:
 *
 * <ul>
 *   <li><b>Rubylight control messages</b>: the ids listed in every {@code a=x-rl-control:} line of
 *   the RTSP DESCRIBE answer (moonlight-common-c parses them; docs/control-messages.md in
 *   RamazanKara/Rubylight). A message is sent only when its id is listed.</li>
 *   <li><b>Rubylight serverinfo fields</b> that a feature needs on top of its id, such as
 *   {@code FecControlVersion} for FEC reports.</li>
 *   <li><b>ClueHost/Vibepollo extras</b>: {@code x-ss-video.captureTiming}. The HTTP extras
 *   (power actions, Apollo server commands) stay where they are: each is found by asking its
 *   endpoint.</li>
 * </ul>
 *
 * ClueHost, Sunshine and GFE send no {@code a=x-rl-control} line and no Rubylight fields, so for
 * them every Rubylight feature here reads false and nothing changes. Immutable.
 */
public final class HostCapabilities {
    /** 0x5530: the client's display-latch slack, every 500 ms (phase lock). */
    public static final int PHASE_LOCK_REPORT = 0x5530;
    /** 0x5538: the host's notice that it lowered the bitrate for the network. */
    public static final int LINK_NOTICE = 0x5538;
    /** 0x5539: the client's once-a-second video FEC loss report. */
    public static final int FEC_REPORT = 0x5539;

    /** A host that advertised nothing. */
    public static final HostCapabilities NONE = new HostCapabilities(new int[0], 0, false);

    private final int[] controlMessages; // sorted
    private final int fecControlVersion;
    private final boolean captureTiming;

    private HostCapabilities(int[] controlMessages, int fecControlVersion, boolean captureTiming) {
        this.controlMessages = controlMessages;
        this.fecControlVersion = fecControlVersion;
        this.captureTiming = captureTiming;
    }

    /**
     * @param controlMessages   the a=x-rl-control ids, or null for none
     * @param fecControlVersion serverinfo FecControlVersion, 0 when absent
     * @param captureTiming     the host advertised x-ss-video.captureTiming
     */
    public static HostCapabilities of(int[] controlMessages, int fecControlVersion, boolean captureTiming) {
        int[] ids = controlMessages != null ? controlMessages.clone() : new int[0];
        Arrays.sort(ids);
        return new HostCapabilities(ids, Math.max(0, fecControlVersion), captureTiming);
    }

    /** A serverinfo version field: its number, or 0 when absent or not a number. */
    public static int parseVersion(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static boolean offersVbc2(int version, int serverCodecs) {
        return version == 3 && (serverCodecs & 0x10000) != 0;
    }

    /** Mirrors VibeCodec Profile::make, including padding, parity and burst reserve. */
    public static int vbc2MinimumKbps(int width, int height, int fps) {
        if (width < 320 || height < 180 || width > 4096 || height > 4096 ||
                ((width | height) & 1) != 0 || fps < 24 || fps > 240) return -1;
        int tiles = ((width + 31) / 32) * ((height + 31) / 32);
        if (tiles > 8192) return -1;
        int shards = (36 + 8 * tiles + 8 + 1383) / 1384;
        int wire = 1534 * (shards + Math.max(2, (shards + 4) / 5));
        return Math.max(10000, 1500 + (wire * (fps + 1) + 124) / 125);
    }

    public static boolean validVbc2Profile(int width, int height, int fps, int kbps) {
        int minimum = vbc2MinimumKbps(width, height, fps);
        return minimum > 0 && kbps >= minimum && kbps <= 300000;
    }

    public static boolean vibeCodec(int version, int serverCodecs, int width, int height,
                                    int fps, int kbps, boolean hdr) {
        return offersVbc2(version, serverCodecs) && !hdr && validVbc2Profile(width, height, fps, kbps);
    }

    public boolean hasControlMessage(int id) {
        return Arrays.binarySearch(controlMessages, id) >= 0;
    }

    /** The host tells us when it lowers the bitrate for the network (0x5538). */
    public boolean linkNotices() {
        return hasControlMessage(LINK_NOTICE);
    }

    /** The host takes FEC reports (0x5539): listed in DESCRIBE and announced in serverinfo. */
    public boolean fecReports() {
        return hasControlMessage(FEC_REPORT) && fecControlVersion >= 1;
    }

    /**
     * The launch and resume query parameter that hands the host's video FEC percentage to our
     * 0x5539 reports ("&rlFecPercentage=auto"), or "" to keep the host's own setting. Only the
     * serverinfo element is known before the launch; a host with it lists 0x5539 too.
     */
    public static String fecLaunchParameter(boolean automaticFec, int fecControlVersion) {
        return automaticFec && fecControlVersion >= 1 ? "&rlFecPercentage=auto" : "";
    }

    /** The host steers its capture to our display latch from phase lock reports (0x5530). */
    public boolean phaseLock() {
        return hasControlMessage(PHASE_LOCK_REPORT);
    }

    /** ClueHost/Vibepollo stamps frames with their capture time (x-ss-video.captureTiming). */
    public boolean captureTiming() {
        return captureTiming;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("control messages [");
        for (int i = 0; i < controlMessages.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "0x%04x", controlMessages[i]));
        }
        return sb.append("], FecControlVersion ").append(fecControlVersion)
                .append(", captureTiming ").append(captureTiming)
                .append("; link notices ").append(linkNotices())
                .append(", FEC reports ").append(fecReports())
                .append(", phase lock ").append(phaseLock())
                .toString();
    }
}
