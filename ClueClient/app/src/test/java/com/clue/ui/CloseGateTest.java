package com.clue.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CloseGateTest {
    private final StringBuilder ran = new StringBuilder();

    private Runnable note(final String s) {
        return () -> ran.append(s);
    }

    private void finish(CloseGate g) {
        Runnable r = g.finished();
        if (r != null) {
            r.run();
        }
    }

    @Test
    public void aDoubleCloseRunsTheFirstActionOnce() {
        CloseGate g = new CloseGate();
        assertTrue(g.close(note("keyboard")));
        assertFalse(g.close(note("keyboard again")));
        finish(g);
        assertEquals("keyboard", ran.toString());
    }

    @Test
    public void aCloseWithoutActionTakesTheNextOne() {
        CloseGate g = new CloseGate();
        assertTrue(g.close(null)); // B, or a tap on the dim
        assertFalse(g.close(note("clipboard")));
        finish(g);
        assertEquals("clipboard", ran.toString());
    }

    @Test
    public void aConfirmedActionRunsWhileTheCardGoesOut() {
        CloseGate g = new CloseGate();
        assertTrue(g.close(null));
        assertFalse(g.closeThenRun(note("quit")));
        finish(g);
        assertEquals("quit", ran.toString());
    }

    @Test
    public void aConfirmedActionRunsAfterTheRunningOne() {
        CloseGate g = new CloseGate();
        assertTrue(g.close(note("keyboard")));
        assertFalse(g.closeThenRun(note("+quit")));
        finish(g);
        assertEquals("keyboard+quit", ran.toString());
    }

    @Test
    public void aConfirmedActionStartsTheCloseItself() {
        CloseGate g = new CloseGate();
        assertTrue(g.closeThenRun(note("disconnect")));
        assertFalse(g.close(note("ignored")));
        finish(g);
        assertEquals("disconnect", ran.toString());
    }

    @Test
    public void dropForgetsThePendingAction() {
        CloseGate g = new CloseGate();
        g.close(note("send"));
        g.closeThenRun(note("quit"));
        g.drop();
        assertNull(g.finished());
        assertEquals("", ran.toString());
    }

    @Test
    public void theNextCloseStartsAfresh() {
        CloseGate g = new CloseGate();
        g.close(note("a"));
        finish(g);
        assertFalse(g.closing());
        assertTrue(g.close(note("b")));
        finish(g);
        assertEquals("ab", ran.toString());
    }
}
