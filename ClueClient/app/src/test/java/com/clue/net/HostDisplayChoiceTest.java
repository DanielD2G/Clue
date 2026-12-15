package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HostDisplayChoiceTest {
    @Test
    public void advertisedNeedsAVirtualDisplayAndDisplayScaleVersion() {
        // Rubylight 3.0 and later, with its virtual display on
        assertTrue(HostDisplayChoice.advertised("true", "true", "1"));
        assertTrue(HostDisplayChoice.advertised("true", null, "2"));
        assertTrue(HostDisplayChoice.advertised("1", "1", "1"));
        // ClueHost (Vibepollo): VirtualDisplayCapable without DisplayScaleVersion
        assertFalse(HostDisplayChoice.advertised("true", null, null));
        // Rubylight with its virtual display turned off, or its driver not ready
        assertFalse(HostDisplayChoice.advertised("false", "true", "1"));
        assertFalse(HostDisplayChoice.advertised("true", "false", "1"));
        // Sunshine and GFE: none of the fields
        assertFalse(HostDisplayChoice.advertised(null, null, null));
        assertFalse(HostDisplayChoice.advertised("true", "true", "0"));
        assertFalse(HostDisplayChoice.advertised("true", "true", "x"));
    }

    @Test
    public void nothingIsSentToAHostThatDidNotAdvertise() {
        assertEquals("", HostDisplayChoice.launchParameters(false, HostDisplayChoice.EXCLUSIVE, 200));
    }

    @Test
    public void nothingIsSentWhenTheHostDecides() {
        assertEquals("", HostDisplayChoice.launchParameters(true, HostDisplayChoice.HOST, 0));
    }

    @Test
    public void arrangementAndScaleUseTheDocumentedNames() {
        assertEquals("&hostDisplay=exclusive&rlDisplayScale=150",
                HostDisplayChoice.launchParameters(true, HostDisplayChoice.EXCLUSIVE, 150));
        assertEquals("&hostDisplay=extended_primary",
                HostDisplayChoice.launchParameters(true, HostDisplayChoice.EXTENDED_PRIMARY, 0));
        assertEquals("&hostDisplay=extended",
                HostDisplayChoice.launchParameters(true, HostDisplayChoice.EXTENDED, 0));
        assertEquals("&rlDisplayScale=200", HostDisplayChoice.launchParameters(true, HostDisplayChoice.HOST, 200));
    }

    @Test
    public void thePhysicalMonitorIsNeverRescaled() {
        assertEquals("&hostDisplay=physical", HostDisplayChoice.launchParameters(true, HostDisplayChoice.PHYSICAL, 200));
    }

    @Test
    public void aScaleTheHostWouldRefuseIsNeverSent() {
        // The host refuses the launch for a scale Windows does not offer
        assertEquals("", HostDisplayChoice.launchParameters(true, HostDisplayChoice.HOST, 110));
        assertEquals("", HostDisplayChoice.launchParameters(true, HostDisplayChoice.HOST, -100));
        assertEquals(0, HostDisplayChoice.scale(600));
        assertEquals(500, HostDisplayChoice.scale(500));
    }

    @Test
    public void anUnknownStoredArrangementLeavesItToTheHost() {
        assertNull(HostDisplayChoice.arrangement("default"));
        assertNull(HostDisplayChoice.arrangement("extended-primary"));
        assertNull(HostDisplayChoice.arrangement(""));
        assertEquals("", HostDisplayChoice.launchParameters(true, "&evil=1", 0));
        assertEquals(HostDisplayChoice.EXTENDED, HostDisplayChoice.arrangement("extended"));
    }
}
