package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HostCapabilitiesTest {
    // Rubylight 7.8.5 with default settings: both a=x-rl-control lines, FecControlVersion 1
    private static final int[] RUBYLIGHT_IDS = {
            0x5530, 0x5531, 0x5532, 0x5533, 0x5534, 0x5535, 0x5536, 0x5537, 0x5538,
            0x5539, 0x553b, 0x553d, 0x553e, 0x5543, 0x5544, 0x5545, 0x5546, 0x5549, 0x554a};

    @Test
    public void rubylightGetsEveryFeature() {
        HostCapabilities caps = HostCapabilities.of(RUBYLIGHT_IDS, 1, false);
        assertTrue(caps.linkNotices());
        assertTrue(caps.fecReports());
        assertTrue(caps.displayLuminance());
        assertTrue(caps.phaseLock());
        assertFalse(caps.captureTiming());
    }

    @Test
    public void clueHostKeepsItsExtrasAndGetsNoRubylightFeature() {
        // ClueHost advertises captureTiming and no a=x-rl-control line or Rubylight fields
        HostCapabilities caps = HostCapabilities.of(null, 0, true);
        assertTrue(caps.captureTiming());
        assertFalse(caps.linkNotices());
        assertFalse(caps.fecReports());
        assertFalse(caps.displayLuminance());
        assertFalse(caps.phaseLock());
    }

    @Test
    public void microphoneOnlyWhenTheHostTookTheStream() {
        assertTrue(HostCapabilities.of(RUBYLIGHT_IDS, 1, false, true).microphone());
        // The three-argument form (and every host that did not set the stream up) reads false
        assertFalse(HostCapabilities.of(RUBYLIGHT_IDS, 1, false).microphone());
        assertFalse(HostCapabilities.of(null, 0, true).microphone());
        assertFalse(HostCapabilities.NONE.microphone());
    }

    @Test
    public void theKeyboardLayoutVersionKeepsTheMicrophone() {
        // NvConnection.readHostCapabilities() adds the serverinfo version to the stream's answer
        HostCapabilities caps = HostCapabilities.of(RUBYLIGHT_IDS, 1, false, true).withKeyboardLayoutVersion(1);
        assertTrue(caps.microphone());
        assertTrue(caps.keyboardLayout());
        assertFalse(HostCapabilities.of(RUBYLIGHT_IDS, 1, false, false).withKeyboardLayoutVersion(1).microphone());
    }

    @Test
    public void eachServerinfoVersionKeepsTheOthers() {
        // NvConnection.readHostCapabilities() applies both copies; neither may drop a field
        HostCapabilities a = HostCapabilities.of(RUBYLIGHT_IDS, 1, false, true)
                .withKeyboardLayoutVersion(1).withTextInputVersion(2);
        HostCapabilities b = HostCapabilities.of(RUBYLIGHT_IDS, 1, false, true)
                .withTextInputVersion(2).withKeyboardLayoutVersion(1);
        for (HostCapabilities caps : new HostCapabilities[]{a, b}) {
            assertTrue(caps.microphone());
            assertTrue(caps.keyboardLayout());
            assertTrue(caps.textInput());
            assertTrue(caps.textInputElementIds());
            assertTrue(caps.fecReports());
        }
    }

    @Test
    public void aPlainSunshineHostGetsNothing() {
        HostCapabilities caps = HostCapabilities.of(new int[0], 0, false);
        assertFalse(caps.linkNotices());
        assertFalse(caps.fecReports());
        assertFalse(caps.phaseLock());
        assertFalse(caps.captureTiming());
        assertFalse(HostCapabilities.NONE.linkNotices());
        assertFalse(HostCapabilities.NONE.phaseLock());
    }

    @Test
    public void eachFeatureFollowsItsOwnId() {
        // phase_lock = false on the host drops 0x5530; bitrate_adaptation = off drops 0x5538
        HostCapabilities caps = HostCapabilities.of(new int[]{0x5531, 0x5536, 0x5537, 0x5539}, 1, false);
        assertFalse(caps.phaseLock());
        assertFalse(caps.linkNotices());
        assertTrue(caps.fecReports());
    }

    @Test
    public void fecReportsNeedBothTheIdAndTheServerinfoField() {
        assertFalse(HostCapabilities.of(new int[]{0x5539}, 0, false).fecReports());
        assertFalse(HostCapabilities.of(new int[]{0x5538}, 1, false).fecReports());
        assertTrue(HostCapabilities.of(new int[]{0x5539}, 2, false).fecReports());
    }

    @Test
    public void inputOrderDoesNotMatterAndIsCopied() {
        int[] ids = {0x5539, 0x5530, 0x5538};
        HostCapabilities caps = HostCapabilities.of(ids, 1, false);
        ids[0] = 0; // the caller's array is not kept
        assertTrue(caps.hasControlMessage(0x5539));
        assertTrue(caps.hasControlMessage(0x5530));
        assertFalse(caps.hasControlMessage(0x5531));
    }

    @Test
    public void serverinfoVersionsParseDefensively() {
        assertEquals(1, HostCapabilities.parseVersion("1"));
        assertEquals(2, HostCapabilities.parseVersion(" 2 "));
        assertEquals(0, HostCapabilities.parseVersion(null));
        assertEquals(0, HostCapabilities.parseVersion(""));
        assertEquals(0, HostCapabilities.parseVersion("x"));
        assertEquals(0, HostCapabilities.parseVersion("-3"));
    }

    @Test
    public void asksForAutomaticFecOnlyWhenChosenAndOffered() {
        assertEquals("&rlFecPercentage=auto", HostCapabilities.fecLaunchParameter(true, 1));
        assertEquals("&rlFecPercentage=auto", HostCapabilities.fecLaunchParameter(true, 2));
        assertEquals("host's own setting by default", "", HostCapabilities.fecLaunchParameter(false, 1));
        assertEquals("hosts without FecControlVersion", "", HostCapabilities.fecLaunchParameter(true, 0));
    }

    @Test
    public void describesItselfForTheLog() {
        String s = HostCapabilities.of(new int[]{0x5538, 0x5530}, 1, false).toString();
        assertTrue(s, s.contains("[0x5530,0x5538]"));
        assertTrue(s, s.contains("link notices true"));
        assertTrue(s, s.contains("FEC reports false"));
    }
}
