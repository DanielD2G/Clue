package com.clue.chroma;

import com.limelight.R;

/**
 * Full chroma (native 4:4:4) streams, an explicit setting that is off by default.
 *
 * Only HEVC RExt 8-bit 4:4:4 is asked for. moonlight-common-c negotiates it against the host's
 * ServerCodecModeSupport bit (SCM_HEVC_REXT8_444), so a host that does not advertise it streams
 * 4:2:0 as before. H.264 High 4:4:4 is never asked for: the H.264 SPS rewrite in the renderer
 * parses with jcodec 0.2.5, which does not read the High 4:4:4 Predictive SPS. HDR wins over
 * 4:4:4, because common-c prefers HEVC Main10 over RExt 8-bit 4:4:4.
 *
 * A 4:4:4 stream uses direct output, never the front buffer, and never a software decoder: the
 * format is only offered when the device has a hardware HEVC 4:4:4 decoder.
 */
public final class FullChroma {
    // The same values as Limelight.h in moonlight-common-c
    public static final int VIDEO_FORMAT_H265_REXT8_444 = 0x0400;
    public static final int VIDEO_FORMAT_MASK_YUV444 = 0xCC04;

    private FullChroma() {
    }

    /** The video format bits to add to the ones the client offers; 0 when the setting is off. */
    public static int videoFormats(boolean setting, boolean hevc444Decoder) {
        return setting && hevc444Decoder ? VIDEO_FORMAT_H265_REXT8_444 : 0;
    }

    /** True when the negotiated format is a 4:4:4 one, which needs direct output. */
    public static boolean negotiated(int format) {
        return (format & VIDEO_FORMAT_MASK_YUV444) != 0;
    }

    /** Why the setting is unavailable on this device, as a string id, or 0 when it is available. */
    public static int unavailableReason(boolean hevc444Decoder) {
        return hevc444Decoder ? 0 : R.string.clue_settings_yuv444_no_decoder;
    }
}
