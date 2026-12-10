package com.clue.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhaseLockReporterTest {
    private static final long PERIOD = 6_060_606L; // 165 Hz
    private static final long D0 = 1_000_000_000L;
    private static final long SAFETY = 500_000L;

    private static final class FakeSender implements PhaseLockReporter.Sender {
        int calls, type = -1;
        boolean reliable = true;
        byte[] last;
        int result;

        @Override
        public int send(int messageType, byte[] payload, boolean reliable) {
            calls++;
            type = messageType;
            this.reliable = reliable;
            last = payload.clone();
            return result;
        }
    }

    private static PresentPolicy policyWithVsync() {
        PresentPolicy p = new PresentPolicy(SAFETY, 500_000L);
        p.onVsync(D0, D0 + PERIOD, PERIOD);
        return p;
    }

    @Test
    public void slackIsTheWaitToTheFirstReachableDeadline() {
        long[] out = new long[2];
        assertFalse("no vsync yet", new PresentPolicy(SAFETY, 500_000L).latchSlack(D0, out));
        PresentPolicy p = policyWithVsync();
        // Ready 2 ms before a deadline: 1.5 ms to spare after the safety margin
        assertTrue(p.latchSlack(D0 + PERIOD - 2_000_000L, out));
        assertEquals(1_500_000L, out[0]);
        assertEquals(PERIOD, out[1]);
        // Ready 0.2 ms before it: too late for the safety margin, so the next one counts
        assertTrue(p.latchSlack(D0 + PERIOD - 200_000L, out));
        assertEquals(PERIOD - 300_000L, out[0]);
    }

    @Test
    public void latchSlackLeavesTheTargetAlone() {
        PresentPolicy a = policyWithVsync(), b = policyWithVsync();
        long[] out = new long[2];
        long host = 5_000_000L;
        for (int i = 0; i < 100; i++) {
            long now = D0 + 3_000_000L + i * PERIOD;
            b.latchSlack(now, out);
            assertEquals(a.targetFor(now, host + i * PERIOD), b.targetFor(now, host + i * PERIOD));
        }
    }

    @Test
    public void encodesTheWireForm() {
        SlackWindow w = new SlackWindow();
        w.frames = 82;
        w.reportPeriodNs = PERIOD;
        w.leadNs = -1_200_000L;
        w.spreadNs = 900_000L;
        byte[] out = new byte[SlackWindow.REPORT_BYTES];
        w.encode(out);
        assertArrayEquals(new byte[]{
                1, 0, 82, 0,
                (byte) 0x3E, (byte) 0x7A, (byte) 0x5C, 0x00,   // 6060606
                (byte) 0x80, (byte) 0xB0, (byte) 0xED, (byte) 0xFF, // -1200000
                (byte) 0xA0, (byte) 0xBB, 0x0D, 0x00,          // 900000
        }, out);
        assertEquals(0x5530, SlackWindow.MESSAGE_TYPE);
    }

    @Test
    public void sendsNothingUntilTurnedOn() {
        FakeSender s = new FakeSender();
        PhaseLockReporter r = new PhaseLockReporter(s);
        PresentPolicy p = policyWithVsync();
        for (int i = 0; i < 400; i++) {
            r.onFrame(p, D0 + i * PERIOD + 2_000_000L, 1000 + i * 6L);
        }
        assertEquals(0, s.calls);
        assertEquals(0, r.reportsSent());
    }

    @Test
    public void reportsEveryHalfSecondUnreliably() {
        FakeSender s = new FakeSender();
        PhaseLockReporter r = new PhaseLockReporter(s);
        r.setEnabled(true);
        PresentPolicy p = policyWithVsync();
        // 2 s at 165 fps, each frame ready 2 ms before its deadline
        for (int i = 0; i < 330; i++) {
            r.onFrame(p, D0 + (i + 1) * PERIOD - 2_000_000L, 1000 + i * 1000L / 165);
        }
        assertTrue(String.valueOf(s.calls), s.calls >= 3 && s.calls <= 4);
        assertEquals(SlackWindow.MESSAGE_TYPE, s.type);
        assertFalse(s.reliable);
        assertEquals(s.calls, r.reportsSent());
        assertEquals(1, s.last[0]);
        // Every frame had 1.5 ms to spare: one refresh per frame, so the lead is lowered by a
        // quarter of a zero spread, which is no change
        assertEquals(1_500_000L, r.lastLeadNs());
        assertEquals(0, r.lastSpreadNs());
    }

    @Test
    public void countsFailedSendsAndRestartsWhenTurnedOff() {
        FakeSender s = new FakeSender();
        s.result = -2;
        PhaseLockReporter r = new PhaseLockReporter(s);
        r.setEnabled(true);
        PresentPolicy p = policyWithVsync();
        for (int i = 0; i < 100; i++) {
            r.onFrame(p, D0 + (i + 1) * PERIOD - 2_000_000L, 1000 + i * 6L);
        }
        assertEquals(1, s.calls);
        assertEquals(0, r.reportsSent());
        assertEquals(1, r.sendFailures());

        r.setEnabled(false);
        r.onFrame(p, D0, 5000);
        assertEquals(1, s.calls);
        assertFalse(r.enabled());
    }
}
