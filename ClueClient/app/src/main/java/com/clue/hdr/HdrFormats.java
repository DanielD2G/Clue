package com.clue.hdr;

import android.view.Display;

/**
 * The HDR formats beyond stock HDR10 that Clue can ask a Rubylight host for: Dolby Vision profile
 * 8.1 and HLG (docs/control-messages.md, "Stream negotiation", in RamazanKara/Rubylight). Each is
 * an explicit setting, off by default; with both off {@link #wanted} is 0 and nothing about the
 * stream changes.
 *
 * <p>The choice is made in three steps, each a pure function here so it can be tested with
 * made-up capabilities:
 * <ol>
 *   <li>{@link #wanted}: what this device can show, from the settings, the screen's HDR types and
 *   the decoders. Decided in {@code Game} before the connection.</li>
 *   <li>{@link #pick}: the one format to ask this host for, from the host's serverinfo
 *   {@code HdrFormats}. Decided in {@code NvConnection}.</li>
 *   <li>moonlight-common-c puts it in the ANNOUNCE only when the stream's DESCRIBE offers it and
 *   the negotiated codec carries it ({@code RlChooseHdrFormat}); the renderer reads the result
 *   back with {@code MoonBridge.getAnnouncedHdrFormat()}.</li>
 * </ol>
 *
 * A host that lists no {@code HdrFormats} (ClueHost, Sunshine, GFE) gets 0 from {@link #pick}, so
 * nothing new is sent to it. Dolby Vision 10.1 (AV1) is not asked for: neither reference tablet
 * has an AV1 Dolby Vision decoder, and keeping RPU-less frames from one needs AV1 OBU parsing.
 */
public final class HdrFormats {
    /** rubylight_protocol::hdr bits. */
    public static final int PQ = 1;
    public static final int HLG = 2;
    public static final int DV_81 = 4;
    public static final int DV_84 = 8;
    public static final int DV_101 = 16;
    public static final int ALL = PQ | HLG | DV_81 | DV_84 | DV_101;
    /** Dolby Vision profile 8: HEVC Main10 with RPU NAL units, decoded as video/dolby-vision. */
    public static final int DOLBY_VISION_HEVC = DV_81 | DV_84;

    /** The decoder MIME type of a Dolby Vision stream. */
    public static final String MIME_DOLBY_VISION = "video/dolby-vision";

    /** {@link #displayMask} bits. */
    public static final int DISPLAY_HDR10 = 1;
    public static final int DISPLAY_HLG = 2;
    public static final int DISPLAY_DOLBY_VISION = 4;

    private HdrFormats() {
    }

    /** The screen's HDR types (Display.HdrCapabilities.getSupportedHdrTypes()), null for none. */
    public static int displayMask(int[] types) {
        int mask = 0;
        if (types == null) {
            return 0;
        }
        for (int type : types) {
            if (type == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                mask |= DISPLAY_HDR10;
            } else if (type == Display.HdrCapabilities.HDR_TYPE_HLG) {
                mask |= DISPLAY_HLG;
            } else if (type == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) {
                mask |= DISPLAY_DOLBY_VISION;
            }
        }
        return mask;
    }

    /**
     * What this device could show from a host that offers it: Dolby Vision 8.1 when its setting is
     * on, the screen reports Dolby Vision and a hardware decoder takes profile 8; HLG when its
     * setting is on and the screen reports HLG. Both need an HEVC Main10 decoder, which is also
     * what a Dolby Vision stream falls back to. 0 with both settings off.
     *
     * @param hevcMain10 a hardware HEVC decoder lists HEVCProfileMain10HDR10
     */
    public static int wanted(boolean dolbyVisionSetting, boolean hlgSetting, int displayMask,
                             boolean dolbyVisionDecoder, boolean hevcMain10) {
        if (!hevcMain10) {
            return 0;
        }
        int wanted = 0;
        if (dolbyVisionSetting && dolbyVisionDecoder && (displayMask & DISPLAY_DOLBY_VISION) != 0) {
            wanted |= DV_81;
        }
        if (hlgSetting && (displayMask & DISPLAY_HLG) != 0) {
            wanted |= HLG;
        }
        return wanted;
    }

    /**
     * The one format to ask this host for, or 0: Dolby Vision 8.1 first, then HLG, each only when
     * the host's serverinfo lists it. Offer flags in {@code hostFormats} are never picked.
     */
    public static int pick(int wanted, int hostFormats) {
        int both = wanted & hostFormats & ALL;
        if ((both & DV_81) != 0) {
            return DV_81;
        }
        if ((both & HLG) != 0) {
            return HLG;
        }
        return 0;
    }

    /**
     * HDR is streamed only through one of these formats: the screen reports no HDR10, so a stock
     * HDR10 stream is not what the user turned the format on for. When the host then offers none
     * of {@code wanted}, the stream stays SDR.
     */
    public static boolean hdrOnlyThroughFormat(boolean hdr10Possible, int wanted) {
        return !hdr10Possible && wanted != 0;
    }

    /** The format goes through a video/dolby-vision decoder. */
    public static boolean dolbyVision(int format) {
        return (format & DOLBY_VISION_HEVC) != 0;
    }

    /** serverinfo HdrFormats: its bits and offer flags, 0 when absent or not a number 0-255. */
    public static int parseHostFormats(String value) {
        if (value == null) {
            return 0;
        }
        try {
            int v = Integer.parseInt(value.trim());
            return v >= 0 && v <= 255 ? v : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A log and overlay name for the format; "HDR10" for stock. */
    public static String name(int format) {
        switch (format) {
            case HLG:
                return "HLG";
            case DV_81:
                return "Dolby Vision 8.1";
            case DV_84:
                return "Dolby Vision 8.4";
            case DV_101:
                return "Dolby Vision 10.1";
            default:
                return "HDR10";
        }
    }
}
