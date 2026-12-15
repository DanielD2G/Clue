package com.clue.input;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class KeyboardLayoutReportTest {

    @Test
    public void encodesABcp47TagAsTheHostReadsIt() {
        byte[] b = KeyboardLayoutReport.encode("de-DE");
        assertArrayEquals(new byte[]{1, 2, 5, 0, 0, 0, 0, 0, 'd', 'e', '-', 'D', 'E'}, b);
    }

    @Test
    public void unknownNamesNoLayout() {
        assertArrayEquals(new byte[]{1, 0, 0, 0, 0, 0, 0, 0}, KeyboardLayoutReport.encodeUnknown());
    }

    @Test
    public void normalizesLocaleStrings() {
        assertEquals("de-DE", KeyboardLayoutReport.normalize(" de_DE "));
        assertEquals("es-419", KeyboardLayoutReport.normalize("es-419"));
    }

    @Test
    public void refusesWhatIsNoLayout() {
        assertNull(KeyboardLayoutReport.normalize(null));
        assertNull(KeyboardLayoutReport.normalize(""));
        assertNull(KeyboardLayoutReport.normalize("und"));
        assertNull(KeyboardLayoutReport.normalize("UND-x-test"));
        assertNull("not ASCII", KeyboardLayoutReport.normalize("fr-ÇA"));
        assertNull("a space", KeyboardLayoutReport.normalize("de DE"));
        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 65; i++) tooLong.append('a');
        assertNull(KeyboardLayoutReport.normalize(tooLong.toString()));
        assertEquals(64, KeyboardLayoutReport.normalize(tooLong.substring(1)).length());
    }

    @Test
    public void picksTheFirstUsableCandidate() {
        assertEquals("fr-CA", KeyboardLayoutReport.pick(null, "und", "fr_CA", "de"));
        assertNull(KeyboardLayoutReport.pick(null, ""));
        assertNull(KeyboardLayoutReport.pick());
    }
}
