package com.clue.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class HostExtensionsTest {

    /** Records what the extensions asked for. UI tasks wait until {@link #runUi()}. */
    private static final class FakeHost implements HostExtensions.Host {
        final List<Integer> sentTypes = new ArrayList<>();
        final List<byte[]> sentPayloads = new ArrayList<>();
        final List<Runnable> uiTasks = new ArrayList<>();
        Boolean fecReports;
        Boolean phaseLockReports;
        String summary;
        int summaryReads;
        int noticeChanges;

        @Override
        public int sendControlMessage(int messageType, byte[] payload) {
            sentTypes.add(messageType);
            sentPayloads.add(payload);
            return 0;
        }

        @Override
        public void setFecReports(boolean enabled) {
            fecReports = enabled;
        }

        @Override
        public void setPhaseLockReports(boolean enabled) {
            phaseLockReports = enabled;
        }

        @Override
        public String phaseLockSummary() {
            summaryReads++;
            return summary;
        }

        @Override
        public void runOnUiThread(Runnable task) {
            uiTasks.add(task);
        }

        @Override
        public void onNoticeChanged() {
            noticeChanges++;
        }

        byte[] luminance; // null: the stream asked for no Dolby Vision or HLG format
        int luminanceReads;

        @Override
        public byte[] displayLuminanceReport() {
            luminanceReads++;
            return luminance;
        }

        void runUi() {
            List<Runnable> tasks = new ArrayList<>(uiTasks);
            uiTasks.clear();
            for (Runnable task : tasks) {
                task.run();
            }
        }
    }

    private static HostCapabilities caps(int fecControlVersion, int... ids) {
        return HostCapabilities.of(ids, fecControlVersion, false);
    }

    private static byte[] notice(int state, int reason, long ceiling, long current) {
        byte[] b = new byte[LinkNotice.NOTICE_BYTES];
        b[0] = (byte) LinkNotice.VERSION;
        b[1] = (byte) state;
        b[2] = (byte) reason;
        for (int i = 0; i < 4; i++) {
            b[4 + i] = (byte) (ceiling >>> (8 * i));
            b[8 + i] = (byte) (current >>> (8 * i));
        }
        return b;
    }

    private static byte[] limited(long currentKbps) {
        return notice(LinkNotice.STATE_LIMITED, LinkNotice.REASON_NETWORK, 150_000, currentKbps);
    }

    @Test
    public void hostWithoutExtensionsGetsNothing() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        assertSame(HostCapabilities.NONE, ext.capabilities());

        ext.onStreamStarted(HostCapabilities.NONE, true);
        host.runUi();

        assertTrue(host.sentTypes.isEmpty());
        assertEquals(Boolean.FALSE, host.fecReports);
        assertEquals(Boolean.FALSE, host.phaseLockReports);
        assertEquals("the notification line is redrawn once", 1, host.noticeChanges);
        assertNull(ext.shownNotice());
    }

    @Test
    public void displayLuminanceGoesOnlyWithTheIdAndAFormat() {
        byte[] report = com.clue.hdr.DisplayLuminance.encode(false, 500f, 300f, 0.05f);

        // Listed, but the stream asked for no format (the settings are off): nothing is sent
        FakeHost host = new FakeHost();
        new HostExtensions(host).onStreamStarted(caps(0, HostCapabilities.DISPLAY_LUMINANCE), false);
        assertTrue(host.sentTypes.isEmpty());

        // A format, but the host does not list 0x5531: not even asked
        host = new FakeHost();
        host.luminance = report;
        new HostExtensions(host).onStreamStarted(caps(0, HostCapabilities.LINK_NOTICE), false);
        assertEquals(0, host.luminanceReads);
        assertFalse(host.sentTypes.contains(HostCapabilities.DISPLAY_LUMINANCE));

        // Both: sent once
        host = new FakeHost();
        host.luminance = report;
        new HostExtensions(host).onStreamStarted(caps(0, HostCapabilities.DISPLAY_LUMINANCE), false);
        assertEquals(1, host.sentTypes.size());
        assertEquals(HostCapabilities.DISPLAY_LUMINANCE, (int) host.sentTypes.get(0));
        assertArrayEquals(report, host.sentPayloads.get(0));
    }

    @Test
    public void linkNoticesAreRequestedWhenListed() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        HostCapabilities listed = caps(0, HostCapabilities.LINK_NOTICE);

        ext.onStreamStarted(listed, false);

        assertSame(listed, ext.capabilities());
        assertEquals(1, host.sentTypes.size());
        assertEquals(HostCapabilities.LINK_NOTICE, (int) host.sentTypes.get(0));
        assertArrayEquals(LinkNotice.encodeRequest(true), host.sentPayloads.get(0));
    }

    @Test
    public void fecReportsNeedTheIdAndTheServerinfoVersion() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);

        ext.onStreamStarted(caps(1, HostCapabilities.FEC_REPORT), false);
        assertEquals(Boolean.TRUE, host.fecReports);

        ext.onStreamStarted(caps(0, HostCapabilities.FEC_REPORT), false);
        assertEquals(Boolean.FALSE, host.fecReports);
    }

    @Test
    public void phaseLockNeedsTheHostAndTheUser() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);

        ext.onStreamStarted(caps(0, HostCapabilities.PHASE_LOCK_REPORT), true);
        assertEquals(Boolean.TRUE, host.phaseLockReports);

        ext.onStreamStarted(caps(0, HostCapabilities.PHASE_LOCK_REPORT), false);
        assertEquals("the user turned it off", Boolean.FALSE, host.phaseLockReports);

        ext.onStreamStarted(HostCapabilities.NONE, true);
        assertEquals("the host does not list it", Boolean.FALSE, host.phaseLockReports);
    }

    @Test
    public void linkNoticeIsKeptAndRedrawn() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(caps(0, HostCapabilities.LINK_NOTICE), false);
        host.runUi();
        int before = host.noticeChanges;

        byte[] payload = limited(40_000);
        ext.onControlMessage(HostCapabilities.LINK_NOTICE, payload);
        payload[1] = 0;  // the native buffer may be reused before the UI task runs
        host.runUi();

        LinkNotice shown = ext.shownNotice();
        assertNotNull(shown);
        assertEquals(LinkNotice.STATE_LIMITED, shown.state);
        assertEquals(40_000, shown.currentKbps);
        assertEquals(before + 1, host.noticeChanges);

        ext.onControlMessage(HostCapabilities.LINK_NOTICE, limited(40_000));
        host.runUi();
        assertEquals("the same notice does not redraw", before + 1, host.noticeChanges);
    }

    @Test
    public void controlMessagesNotNegotiatedAreIgnored() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(HostCapabilities.NONE, false);
        host.runUi();

        ext.onControlMessage(HostCapabilities.LINK_NOTICE, limited(40_000));
        ext.onControlMessage(HostCapabilities.FEC_REPORT, limited(40_000));
        assertTrue(host.uiTasks.isEmpty());
        assertNull(ext.shownNotice());
    }

    @Test
    public void restartForgetsTheLastNotice() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        HostCapabilities listed = caps(0, HostCapabilities.LINK_NOTICE);
        ext.onStreamStarted(listed, false);
        ext.onControlMessage(HostCapabilities.LINK_NOTICE, limited(40_000));
        host.runUi();
        assertNotNull(ext.shownNotice());

        ext.onStreamStarted(listed, false);
        host.runUi();
        assertNull(ext.shownNotice());
    }

    @Test
    public void stopReadsTheSummaryAndTurnsPhaseLockOff() {
        FakeHost host = new FakeHost();
        HostExtensions ext = new HostExtensions(host);
        ext.onStreamStarted(caps(0, HostCapabilities.PHASE_LOCK_REPORT), true);

        host.summary = "Phase lock: 120 reports";
        ext.onStreamStopped();
        assertEquals(1, host.summaryReads);
        assertEquals(Boolean.FALSE, host.phaseLockReports);

        host.summary = null;
        ext.onStreamStopped();
        assertEquals(2, host.summaryReads);
        assertFalse(host.phaseLockReports);
    }
}
