package com.clue.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClueToastTest {
    @Test
    public void shortTextsStayTheUsualTime() {
        assertEquals(1800, ClueToast.holdMs(0));
        assertEquals(1800, ClueToast.holdMs(12));
        assertEquals(1800, ClueToast.holdMs(40));
    }

    @Test
    public void longerTextsStayLongerForEachCharacter() {
        assertEquals(1840, ClueToast.holdMs(41));
        assertEquals(2800, ClueToast.holdMs(65));
    }

    @Test
    public void theLongestStayIsCapped() {
        assertEquals(4000, ClueToast.holdMs(95));
        assertEquals(4000, ClueToast.holdMs(400));
    }
}
