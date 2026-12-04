package com.clue.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StepOutPlacementTest {
    private static final float HOST_W = 1100, HOST_H = 700, PULL = 6, MARGIN = 16, W = 300;

    @Test
    public void hangsBelowWhenItFits() {
        // A top-bar chip: plenty of room under it, the panel grows left from its right edge
        StepOutPlacement p = StepOutPlacement.place(800, 20, 900, 64, W, 200, HOST_W, HOST_H, PULL, MARGIN, true);
        assertFalse(p.side);
        assertTrue(p.extendLeft);
        assertEquals(600, p.left, 0.01);
        assertEquals(70, p.top, 0.01);
    }

    @Test
    public void belowKeepsTheOldRuleEvenWithoutMargin() {
        // Ends exactly at the bottom edge: still below, as before (the margin only applies beside)
        StepOutPlacement p = StepOutPlacement.place(800, 20, 900, 64, W, 630, HOST_W, HOST_H, PULL, MARGIN, true);
        assertFalse(p.side);
    }

    @Test
    public void stepsOutBesideATallTileNearTheBottom() {
        // First tile of the row: no room left of it, so the panel opens to its right, lifted to fit
        StepOutPlacement p = StepOutPlacement.place(108, 280, 324, 528, W, 210, HOST_W, HOST_H, PULL, MARGIN, false);
        assertTrue(p.side);
        assertFalse(p.extendLeft);
        assertEquals(324, p.left, 0.01);
        assertEquals(HOST_H - MARGIN - 210, p.top, 0.01);
    }

    @Test
    public void besideGrowsLeftWhenPreferredAndThereIsRoom() {
        StepOutPlacement p = StepOutPlacement.place(700, 280, 916, 528, W, 210, HOST_W, HOST_H, PULL, MARGIN, true);
        assertTrue(p.side);
        assertTrue(p.extendLeft);
        assertEquals(400, p.left, 0.01);
    }

    @Test
    public void besideFallsBackToTheOtherSide() {
        // Prefers left but sits at the left edge: goes right
        StepOutPlacement p = StepOutPlacement.place(108, 280, 324, 528, W, 210, HOST_W, HOST_H, PULL, MARGIN, true);
        assertTrue(p.side);
        assertFalse(p.extendLeft);
        assertEquals(324, p.left, 0.01);
    }

    @Test
    public void aPanelTallerThanTheScreenStartsAtTheTopMargin() {
        StepOutPlacement p = StepOutPlacement.place(108, 280, 324, 528, W, 800, HOST_W, HOST_H, PULL, MARGIN, false);
        assertTrue(p.side);
        assertEquals(MARGIN, p.top, 0.01);
    }

    @Test
    public void staysBelowWhenNeitherSideHasRoom() {
        // An anchor as wide as the screen: nothing beside it, so the old placement is kept
        StepOutPlacement p = StepOutPlacement.place(0, 280, 1100, 528, W, 210, HOST_W, HOST_H, PULL, MARGIN, true);
        assertFalse(p.side);
        assertEquals(534, p.top, 0.01);
    }
}
