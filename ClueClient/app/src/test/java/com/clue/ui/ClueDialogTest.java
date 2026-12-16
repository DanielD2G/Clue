package com.clue.ui;

import static org.junit.Assert.assertArrayEquals;

import android.content.DialogInterface;

import org.junit.Test;

public class ClueDialogTest {
    @Test
    public void noLabelsNoButtonsFromTheList() {
        assertArrayEquals(new int[0], ClueDialog.buttonsFor(0));
    }

    @Test
    public void theLastLabelIsAlwaysThePositiveButton() {
        assertArrayEquals(new int[]{DialogInterface.BUTTON_POSITIVE}, ClueDialog.buttonsFor(1));
        assertArrayEquals(new int[]{DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE},
                ClueDialog.buttonsFor(2));
        assertArrayEquals(new int[]{DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE,
                DialogInterface.BUTTON_POSITIVE}, ClueDialog.buttonsFor(3));
    }

    @Test(expected = IllegalArgumentException.class)
    public void moreThanThreeButtonsIsAMistake() {
        ClueDialog.buttonsFor(4);
    }
}
