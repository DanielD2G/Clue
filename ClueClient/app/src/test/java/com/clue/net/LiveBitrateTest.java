package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class LiveBitrateTest {
    private static final String RUBYLIGHT = "<root status_code=\"200\"><hostname>PC</hostname>"
            + "<RustHostVersion>9.1.0</RustHostVersion><RustHostEncoderBitrateKbps>0</RustHostEncoderBitrateKbps>"
            + "<RustHostInitialEncoderBitrateKbps>0</RustHostInitialEncoderBitrateKbps></root>";
    // ClueHost and other Vibepollo/Sunshine hosts send neither field
    private static final String CLUEHOST = "<root status_code=\"200\"><hostname>PC</hostname>"
            + "<FrameLimiterSupported>1</FrameLimiterSupported></root>";

    private static HostUpdateFollower.Answer xml(int http, String body) {
        return new HostUpdateFollower.Answer(http, body);
    }

    @Test
    public void gatedOnBothEncoderBitrateFields() {
        assertTrue(LiveBitrate.supported(RUBYLIGHT));
        assertFalse(LiveBitrate.supported(CLUEHOST));
        assertFalse(LiveBitrate.supported(null));
        assertFalse(LiveBitrate.supported(RUBYLIGHT.replace(
                "<RustHostInitialEncoderBitrateKbps>0</RustHostInitialEncoderBitrateKbps>", "")));
    }

    @Test
    public void choicesAddTheCurrentRateInOrder() {
        assertArrayEquals(LiveBitrate.STEPS_KBPS, LiveBitrate.choices(80_000));
        int[] c = LiveBitrate.choices(65_000);
        assertEquals(LiveBitrate.STEPS_KBPS.length + 1, c.length);
        assertEquals(65_000, c[4]);
        assertEquals(4, LiveBitrate.indexOf(c, 65_000));
        // Outside the host's runtime cap, or none: the steps only
        assertArrayEquals(LiveBitrate.STEPS_KBPS, LiveBitrate.choices(600_000));
        assertArrayEquals(LiveBitrate.STEPS_KBPS, LiveBitrate.choices(0));
        assertEquals(-1, LiveBitrate.indexOf(LiveBitrate.STEPS_KBPS, 65_000));
    }

    @Test
    public void labels() {
        assertEquals("80 Mbps", LiveBitrate.label(80_000));
        assertEquals("12.5 Mbps", LiveBitrate.label(12_500));
    }

    @Test
    public void readsTheAppliedRate() {
        LiveBitrate.Result r = LiveBitrate.parse(xml(200,
                "<?xml version=\"1.0\" encoding=\"utf-8\"?><root status_code=\"200\"><bitrate>150000</bitrate><updated>1</updated></root>"));
        assertTrue(r.ok());
        assertEquals(150_000, r.appliedKbps);
    }

    @Test
    public void aRefusalIsNotApplied() {
        // The host answers HTTP 200 with its own status and bitrate 0
        LiveBitrate.Result noSession = LiveBitrate.parse(xml(200,
                "<root status_code=\"404\" status_message=\"No active session for this client\"><bitrate>0</bitrate></root>"));
        assertFalse(noSession.ok());
        assertEquals("No active session for this client", noSession.error);
        assertFalse(LiveBitrate.parse(xml(403, "")).ok());
        assertEquals("HTTP 403", LiveBitrate.parse(xml(403, null)).error);
        assertFalse(LiveBitrate.parse(xml(200, "<root status_code=\"200\"></root>")).ok());
        assertFalse(LiveBitrate.parse(null).ok());
    }

    @Test
    public void setAsksOnceAndRefusesOutOfRange() {
        List<Integer> asked = new ArrayList<>();
        LiveBitrate.Result r = LiveBitrate.set(kbps -> {
            asked.add(kbps);
            return xml(200, "<root status_code=\"200\"><bitrate>" + kbps + "</bitrate></root>");
        }, 50_000);
        assertEquals(50_000, r.appliedKbps);
        assertEquals(1, asked.size());

        assertFalse(LiveBitrate.set(kbps -> {
            asked.add(kbps);
            return null;
        }, LiveBitrate.MAX_KBPS + 1).ok());
        assertFalse(LiveBitrate.set(kbps -> {
            throw new java.io.IOException("timeout");
        }, 50_000).ok());
        assertEquals(1, asked.size());
    }
}
