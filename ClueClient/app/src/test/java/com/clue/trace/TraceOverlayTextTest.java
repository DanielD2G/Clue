package com.clue.trace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class TraceOverlayTextTest {
    @Test
    public void appendsNothingWithoutATraceSession() {
        StringBuilder sb = new StringBuilder("Decode time 3.0 ms");
        assertFalse(new TraceOverlayText().append(sb, 165));
        assertEquals("Decode time 3.0 ms", sb.toString());
    }
}
