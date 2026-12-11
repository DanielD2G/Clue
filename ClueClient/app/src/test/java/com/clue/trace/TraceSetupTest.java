package com.clue.trace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

public class TraceSetupTest {
    @Test
    public void metaListsTheStreamSettingsInOrder() {
        Map<String, String> meta = TraceSetup.meta("TB323FU", 3040, 1904, 165, 230000, 4,
                "ready-margin", "1.2.3", 0);
        assertEquals(Arrays.asList("device", "resolution", "fps", "bitrateKbps", "framePacing",
                "present", "appVersion"), new ArrayList<>(meta.keySet()));
        assertEquals("TB323FU", meta.get("device"));
        assertEquals("3040x1904", meta.get("resolution"));
        assertEquals("165", meta.get("fps"));
        assertEquals("230000", meta.get("bitrateKbps"));
        assertEquals("4", meta.get("framePacing"));
        assertEquals("ready-margin", meta.get("present"));
        assertEquals("1.2.3", meta.get("appVersion"));
    }

    @Test
    public void inputDropEveryIsListedLastWhileTheKnobIsOn() {
        Map<String, String> meta = TraceSetup.meta("TB323FU", 3040, 1904, 165, 230000, 4,
                "ready-margin", "1.2.3", 50);
        assertEquals(8, meta.size());
        assertEquals("inputDropEvery", new ArrayList<>(meta.keySet()).get(7));
        assertEquals("50", meta.get("inputDropEvery"));
    }

    @Test
    public void inputDropEveryIsLeftOutWhileTheKnobIsOff() {
        assertFalse(TraceSetup.meta("TB323FU", 3040, 1904, 165, 230000, 4,
                "ready-margin", "1.2.3", 0).containsKey("inputDropEvery"));
    }
}
