package com.clue.defaults;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class FrameRateChoicesTest {
    private static String describe(List<FrameRateChoices.Hidden> hidden) {
        StringBuilder b = new StringBuilder();
        for (FrameRateChoices.Hidden h : hidden) {
            if (b.length() > 0) {
                b.append(' ');
            }
            b.append(h.value).append('>').append(h.fallback);
        }
        return b.toString();
    }

    @Test
    public void aPanelAt165HidesNothing() {
        assertTrue(FrameRateChoices.hidden(165).isEmpty());
    }

    @Test
    public void aRateRoundedDownStillCounts() {
        assertTrue(FrameRateChoices.hidden(164.9f).isEmpty());
        assertTrue(FrameRateChoices.hidden(163).isEmpty());
        assertEquals("165>144", describe(FrameRateChoices.hidden(162.9f)));
    }

    @Test
    public void aPanelAt144HidesOnly165() {
        assertEquals("165>144", describe(FrameRateChoices.hidden(144)));
    }

    @Test
    public void aPanelAt120Hides165And144() {
        assertEquals("165>120 144>120", describe(FrameRateChoices.hidden(120)));
    }

    @Test
    public void aPanelAt90HidesFrom120Up() {
        assertEquals("165>120 144>120 120>90", describe(FrameRateChoices.hidden(90)));
    }

    @Test
    public void aPanelAt60KeepsOnly30And60() {
        assertEquals("165>120 144>120 120>90 90>60", describe(FrameRateChoices.hidden(60)));
    }
}
