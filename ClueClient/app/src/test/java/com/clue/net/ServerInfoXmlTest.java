package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ServerInfoXmlTest {
    private static final String INFO = "<?xml version=\"1.0\" encoding=\"utf-8\"?><root status_code=\"200\">"
            + "<HardwareMetricsVersion>1</HardwareMetricsVersion><hostname>GAMING-PC</hostname>"
            + "<RustHostEncoderBitrateKbps> 40000 </RustHostEncoderBitrateKbps><currentgameuuid></currentgameuuid>"
            + "<Empty/></root>";

    @Test
    public void readsAField() {
        assertEquals("GAMING-PC", ServerInfoXml.field(INFO, "hostname"));
        assertEquals("40000", ServerInfoXml.field(INFO, "RustHostEncoderBitrateKbps"));
        assertEquals("", ServerInfoXml.field(INFO, "currentgameuuid"));
    }

    @Test
    public void missingIsNull() {
        assertNull(ServerInfoXml.field(INFO, "NetworkPathVersion"));
        assertNull(ServerInfoXml.field(null, "hostname"));
        // A tag name that only prefixes another is not that tag
        assertNull(ServerInfoXml.field(INFO, "HardwareMetrics"));
    }

    @Test
    public void hasSeesEmptyAndSelfClosingTags() {
        assertTrue(ServerInfoXml.has(INFO, "currentgameuuid"));
        assertTrue(ServerInfoXml.has(INFO, "Empty"));
        assertFalse(ServerInfoXml.has(INFO, "RustHostInitialEncoderBitrateKbps"));
        assertFalse(ServerInfoXml.has(null, "hostname"));
    }

    @Test
    public void versionIsZeroWhenMissingOrNotANumber() {
        assertEquals(1, ServerInfoXml.version(INFO, "HardwareMetricsVersion"));
        assertEquals(0, ServerInfoXml.version(INFO, "NetworkPathVersion"));
        assertEquals(0, ServerInfoXml.version(INFO, "hostname"));
    }
}
