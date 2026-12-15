package com.clue.hdr;

import static org.junit.Assert.assertEquals;

import com.limelight.R;

import org.junit.Test;

public class HdrSettingsTest {
    @Test
    public void dolbyVisionSaysWhyItIsOff() {
        int dv = HdrFormats.DISPLAY_DOLBY_VISION;
        assertEquals(0, HdrSettings.dolbyVisionUnavailable(dv, true, true));
        assertEquals(R.string.clue_settings_dolby_vision_no_display,
                HdrSettings.dolbyVisionUnavailable(HdrFormats.DISPLAY_HDR10, true, true));
        assertEquals(R.string.clue_settings_dolby_vision_no_decoder, HdrSettings.dolbyVisionUnavailable(dv, false, true));
        assertEquals(R.string.clue_settings_hdr_no_main10, HdrSettings.dolbyVisionUnavailable(dv, true, false));
    }

    @Test
    public void hlgSaysWhyItIsOff() {
        assertEquals(0, HdrSettings.hlgUnavailable(HdrFormats.DISPLAY_HLG, true));
        assertEquals(R.string.clue_settings_hlg_no_display, HdrSettings.hlgUnavailable(HdrFormats.DISPLAY_DOLBY_VISION, true));
        assertEquals(R.string.clue_settings_hdr_no_main10, HdrSettings.hlgUnavailable(HdrFormats.DISPLAY_HLG, false));
    }
}
