package com.clue.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class AppNamesTest {
    @Test
    public void stripsTheSpacesRubylightSortsBy() {
        // Another device's running game and the session controls, as Rubylight lists them
        assertEquals("Desktop", AppNames.display("     Desktop"));
        assertEquals("Resume", AppNames.display("  Resume"));
        assertEquals("Terminate", AppNames.display(" Terminate"));
        assertEquals("Remote Monitor", AppNames.display("    Remote Monitor"));
    }

    @Test
    public void stripsZeroWidthPrefixes() {
        // Rubylight's ordered_title() prefixes titles with U+200B / U+200C bits
        assertEquals("Mirror", AppNames.display("​‌​Mirror"));
        assertEquals("Mirror", AppNames.display("﻿⁠ Mirror‍"));
    }

    @Test
    public void keepsInnerSpacingAndPlainTitles() {
        String plain = "The Witcher 3: Wild Hunt — Remastered";
        assertSame(plain, AppNames.display(plain));
        assertEquals("Dragon's  Dogma 2", AppNames.display(" Dragon's  Dogma 2 "));
    }

    @Test
    public void fallsBackToTheRawTitleWhenOnlyPaddingIsLeft() {
        assertEquals("   ", AppNames.display("   "));
        assertEquals("​‌", AppNames.display("​‌"));
        assertEquals("", AppNames.display(""));
        assertNull(AppNames.display(null));
    }
}
