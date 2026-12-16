package com.clue.hdr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.Display;

import org.junit.Test;

public class HdrFormatsTest {
    // What a Rubylight host with hlg and dolby_vision on and HEVC and AV1 Main10 offers:
    // PQ|HLG|DV81|DV84|DV101 and the DV 8.1 full-range offer flag
    private static final int RUBYLIGHT_ALL = 95;
    // The POCO Pad's screen: HDR as Dolby Vision only
    private static final int POCO = HdrFormats.DISPLAY_DOLBY_VISION;
    private static final int EVERY_TYPE = HdrFormats.DISPLAY_HDR10 | HdrFormats.DISPLAY_HLG | HdrFormats.DISPLAY_DOLBY_VISION;

    @Test
    public void settingsOffWantNothingWhateverTheDevice() {
        // The acceptance test for "off by default": with both settings off the wanted mask is 0,
        // so StreamConfiguration, NvConnection and the ANNOUNCE stay as they are
        for (int display = 0; display <= EVERY_TYPE; display++) {
            for (int d = 0; d < 4; d++) {
                assertEquals(0, HdrFormats.wanted(false, false, display, (d & 1) != 0, (d & 2) != 0));
            }
        }
        assertEquals(0, HdrFormats.pick(0, RUBYLIGHT_ALL));
        assertEquals(0, HdrFormats.pick(0, 255));
    }

    @Test
    public void dolbyVisionNeedsTheScreenTheDecoderAndMain10() {
        assertEquals(HdrFormats.DV_81, HdrFormats.wanted(true, false, POCO, true, true));
        assertEquals(0, HdrFormats.wanted(true, false, HdrFormats.DISPLAY_HDR10, true, true));
        assertEquals(0, HdrFormats.wanted(true, false, POCO, false, true));
        assertEquals(0, HdrFormats.wanted(true, false, POCO, true, false));
    }

    @Test
    public void hlgNeedsTheScreenAndMain10() {
        assertEquals(HdrFormats.HLG, HdrFormats.wanted(false, true, HdrFormats.DISPLAY_HLG, false, true));
        assertEquals(0, HdrFormats.wanted(false, true, POCO, true, true));
        assertEquals(0, HdrFormats.wanted(false, true, HdrFormats.DISPLAY_HLG, false, false));
        assertEquals(HdrFormats.DV_81 | HdrFormats.HLG, HdrFormats.wanted(true, true, EVERY_TYPE, true, true));
    }

    @Test
    public void pickTakesDolbyVisionFirstAndOnlyWhatTheHostLists() {
        int both = HdrFormats.DV_81 | HdrFormats.HLG;
        assertEquals(HdrFormats.DV_81, HdrFormats.pick(both, RUBYLIGHT_ALL));
        // A host with HLG on and Dolby Vision off
        assertEquals(HdrFormats.HLG, HdrFormats.pick(both, HdrFormats.PQ | HdrFormats.HLG));
        // ClueHost, Sunshine and older Rubylight hosts list no HdrFormats
        assertEquals(0, HdrFormats.pick(both, 0));
        // Offer flags alone are never a format
        assertEquals(0, HdrFormats.pick(both, 0xC0));
    }

    @Test
    public void hdrOnlyThroughAFormatOnAScreenWithoutHdr10() {
        assertTrue(HdrFormats.hdrOnlyThroughFormat(false, HdrFormats.DV_81));
        assertFalse(HdrFormats.hdrOnlyThroughFormat(true, HdrFormats.DV_81));
        assertFalse(HdrFormats.hdrOnlyThroughFormat(false, 0));
    }

    @Test
    public void dolbyVisionFormatsGoToTheDolbyVisionDecoder() {
        assertTrue(HdrFormats.dolbyVision(HdrFormats.DV_81));
        assertTrue(HdrFormats.dolbyVision(HdrFormats.DV_84));
        assertFalse(HdrFormats.dolbyVision(HdrFormats.HLG));
        assertFalse(HdrFormats.dolbyVision(0));
        assertFalse(HdrFormats.dolbyVision(HdrFormats.DV_101));
    }

    @Test
    public void readsTheDisplayTypes() {
        assertEquals(0, HdrFormats.displayMask(null));
        assertEquals(POCO, HdrFormats.displayMask(new int[]{Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION}));
        assertEquals(EVERY_TYPE, HdrFormats.displayMask(new int[]{
                Display.HdrCapabilities.HDR_TYPE_HDR10, Display.HdrCapabilities.HDR_TYPE_HLG,
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION, Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS}));
    }

    @Test
    public void parsesTheServerinfoField() {
        assertEquals(95, HdrFormats.parseHostFormats("95"));
        assertEquals(223, HdrFormats.parseHostFormats(" 223 "));
        assertEquals(0, HdrFormats.parseHostFormats(null));
        assertEquals(0, HdrFormats.parseHostFormats("x"));
        assertEquals(0, HdrFormats.parseHostFormats("256"));
        assertEquals(0, HdrFormats.parseHostFormats("-1"));
    }
}
