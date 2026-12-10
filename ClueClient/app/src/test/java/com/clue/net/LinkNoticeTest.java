package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Locale;

import org.junit.Test;

public class LinkNoticeTest {

    private static byte[] notice(int version, int state, int reason, long ceiling, long current) {
        byte[] b = new byte[12];
        b[0] = (byte) version;
        b[1] = (byte) state;
        b[2] = (byte) reason;
        for (int i = 0; i < 4; i++) {
            b[4 + i] = (byte) (ceiling >>> (8 * i));
            b[8 + i] = (byte) (current >>> (8 * i));
        }
        return b;
    }

    @Test
    public void requestMatchesRubylightWireForm() {
        assertArrayEquals(new byte[] {1, 1, 0, 0}, LinkNotice.encodeRequest(true));
        assertArrayEquals(new byte[] {1, 0, 0, 0}, LinkNotice.encodeRequest(false));
    }

    @Test
    public void decodesLimitedAndFloorLittleEndian() {
        LinkNotice n = LinkNotice.decode(notice(1, 1, 1, 150_000, 0x01020304L));
        assertNotNull(n);
        assertEquals(LinkNotice.STATE_LIMITED, n.state);
        assertEquals(LinkNotice.REASON_NETWORK, n.reason);
        assertEquals(150_000, n.ceilingKbps);
        assertEquals(0x01020304L, n.currentKbps);
        assertTrue(n.limited());

        LinkNotice floor = LinkNotice.decode(notice(1, 2, 1, 150_000, 4_000));
        assertNotNull(floor);
        assertEquals(LinkNotice.STATE_FLOOR, floor.state);
    }

    @Test
    public void decodesFullAndBitratesAboveSignedRange() {
        LinkNotice n = LinkNotice.decode(notice(1, 0, 0, 0xFFFFFFFFL, 0x80000000L));
        assertNotNull(n);
        assertFalse(n.limited());
        assertEquals(0xFFFFFFFFL, n.ceilingKbps);
        assertEquals(0x80000000L, n.currentKbps);
    }

    @Test
    public void rejectsWhatRubylightRejects() {
        assertNull(LinkNotice.decode(null));
        assertNull(LinkNotice.decode(new byte[11]));
        assertNull(LinkNotice.decode(new byte[257]));
        assertNull("version", LinkNotice.decode(notice(2, 1, 1, 100, 50)));
        assertNull("state", LinkNotice.decode(notice(1, 3, 1, 100, 50)));
        assertNull("reason", LinkNotice.decode(notice(1, 1, 2, 100, 50)));
        assertNull("zero ceiling", LinkNotice.decode(notice(1, 1, 1, 0, 50)));
        assertNull("zero current", LinkNotice.decode(notice(1, 1, 1, 100, 0)));
        assertNull("limited without reason", LinkNotice.decode(notice(1, 1, 0, 100, 50)));
        assertNull("floor without reason", LinkNotice.decode(notice(1, 2, 0, 100, 50)));
        assertNull("full with reason", LinkNotice.decode(notice(1, 0, 1, 100, 100)));
    }

    @Test
    public void ignoresBytesPastTheTwelve() {
        byte[] longer = new byte[256];
        System.arraycopy(notice(1, 1, 1, 100_000, 20_000), 0, longer, 0, 12);
        longer[12] = 0x7F;
        LinkNotice n = LinkNotice.decode(longer);
        assertNotNull(n);
        assertEquals(20_000, n.currentKbps);
    }

    @Test
    public void mbpsTextUsesOneDecimalBelowTen() {
        assertEquals("15", LinkNotice.decode(notice(1, 1, 1, 100_000, 15_400)).currentMbps(Locale.US));
        assertEquals("4.5", LinkNotice.decode(notice(1, 1, 1, 100_000, 4_500)).currentMbps(Locale.US));
        assertEquals("10", LinkNotice.decode(notice(1, 1, 1, 100_000, 10_000)).currentMbps(Locale.US));
    }

    @Test
    public void trackerShowsLimitedAndClearsOnFull() {
        LinkNotice.Tracker t = new LinkNotice.Tracker();
        assertNull(t.shown());

        assertTrue(t.onPayload(notice(1, 1, 1, 100_000, 30_000)));
        assertEquals(30_000, t.shown().currentKbps);

        assertFalse("same notice again", t.onPayload(notice(1, 1, 1, 100_000, 30_000)));
        assertTrue("new rate", t.onPayload(notice(1, 1, 1, 100_000, 20_000)));
        assertTrue("floor", t.onPayload(notice(1, 2, 1, 100_000, 20_000)));
        assertEquals(LinkNotice.STATE_FLOOR, t.shown().state);

        assertTrue(t.onPayload(notice(1, 0, 0, 100_000, 100_000)));
        assertNull(t.shown());
    }

    @Test
    public void trackerIgnoresInvalidAndLeadingFull() {
        LinkNotice.Tracker t = new LinkNotice.Tracker();
        assertFalse("full first is a no-op", t.onPayload(notice(1, 0, 0, 100_000, 100_000)));
        assertNull(t.shown());

        assertTrue(t.onPayload(notice(1, 1, 1, 100_000, 30_000)));
        assertFalse("invalid keeps the notice", t.onPayload(notice(1, 1, 0, 100_000, 10_000)));
        assertEquals(30_000, t.shown().currentKbps);

        t.reset();
        assertNull(t.shown());
    }
}
