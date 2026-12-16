package com.clue.hdr;

import com.limelight.R;

/**
 * Whether the Dolby Vision and HLG settings can do anything on this device, and if not, why: the
 * Settings screen keeps the row, turned off, with the reason in place of its description.
 * Whether the PC offers the format is only known when a stream starts.
 */
public final class HdrSettings {
    private HdrSettings() {
    }

    /** The reason the Dolby Vision setting is unavailable (a string id), or 0 when it is available. */
    public static int dolbyVisionUnavailable(int displayMask, boolean dolbyVisionDecoder, boolean hevcMain10) {
        if ((displayMask & HdrFormats.DISPLAY_DOLBY_VISION) == 0) {
            return R.string.clue_settings_dolby_vision_no_display;
        }
        if (!dolbyVisionDecoder) {
            return R.string.clue_settings_dolby_vision_no_decoder;
        }
        if (!hevcMain10) {
            return R.string.clue_settings_hdr_no_main10;
        }
        return 0;
    }

    /** The reason the HLG setting is unavailable (a string id), or 0 when it is available. */
    public static int hlgUnavailable(int displayMask, boolean hevcMain10) {
        if ((displayMask & HdrFormats.DISPLAY_HLG) == 0) {
            return R.string.clue_settings_hlg_no_display;
        }
        if (!hevcMain10) {
            return R.string.clue_settings_hdr_no_main10;
        }
        return 0;
    }
}
