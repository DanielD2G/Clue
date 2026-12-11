package com.clue.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RowTextTest {

    @Test
    public void indexOfFindsTheValue() {
        String[] values = {"auto", "forceh265", "forceav1"};
        assertEquals(0, RowText.indexOf(values, "auto"));
        assertEquals(2, RowText.indexOf(values, "forceav1"));
    }

    @Test
    public void indexOfIsMinusOneWhenMissing() {
        assertEquals(-1, RowText.indexOf(new String[]{"auto"}, "neverh265"));
        assertEquals(-1, RowText.indexOf(new String[]{"auto"}, null));
        assertEquals(-1, RowText.indexOf(new String[0], "auto"));
    }
}
