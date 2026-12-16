package com.clue.menu;

import static org.junit.Assert.assertEquals;

import com.limelight.nvstream.input.ControllerPacket;

import org.junit.Test;

public class PadMenuKeysTest {
    @Test
    public void buttonsMapToTheirKeys() {
        assertEquals(PadMenuKeys.UP | PadMenuKeys.A,
                PadMenuKeys.of(ControllerPacket.UP_FLAG | ControllerPacket.A_FLAG, 0, 0));
        assertEquals(PadMenuKeys.B | PadMenuKeys.START | PadMenuKeys.LB | PadMenuKeys.RB,
                PadMenuKeys.of(ControllerPacket.B_FLAG | ControllerPacket.PLAY_FLAG
                        | ControllerPacket.LB_FLAG | ControllerPacket.RB_FLAG, 0, 0));
        // X, Y, Back and the triggers mean nothing in the menu
        assertEquals(0, PadMenuKeys.of(ControllerPacket.X_FLAG | ControllerPacket.Y_FLAG
                | ControllerPacket.BACK_FLAG, 0, 0));
    }

    @Test
    public void leftStickPastHalfIsADirection() {
        assertEquals(0, PadMenuKeys.of(0, 0.49f, -0.49f));
        assertEquals(PadMenuKeys.RIGHT | PadMenuKeys.UP, PadMenuKeys.of(0, 0.5f, -0.5f));
        assertEquals(PadMenuKeys.LEFT | PadMenuKeys.DOWN, PadMenuKeys.of(0, -0.9f, 0.9f));
        // The D-pad and the stick share a direction
        assertEquals(PadMenuKeys.DOWN, PadMenuKeys.of(ControllerPacket.DOWN_FLAG, 0, 1f));
    }

    @Test
    public void aHeldKeyPressesOnce() {
        PadMenuKeys.Edges e = new PadMenuKeys.Edges();
        e.begin(0);
        int edges = e.update(PadMenuKeys.A);
        assertEquals(PadMenuKeys.A, PadMenuKeys.pressed(edges));
        assertEquals(0, PadMenuKeys.released(edges));
        assertEquals(0, e.update(PadMenuKeys.A)); // held: nothing new
        assertEquals(0, e.update(PadMenuKeys.A));
        edges = e.update(0);
        assertEquals(0, PadMenuKeys.pressed(edges));
        assertEquals(PadMenuKeys.A, PadMenuKeys.released(edges));
    }

    @Test
    public void aKeyHeldWhenTheMenuOpenedIsNotPressedInIt() {
        PadMenuKeys.Edges e = new PadMenuKeys.Edges();
        e.begin(PadMenuKeys.A | PadMenuKeys.DOWN);
        // Its release sends nothing
        assertEquals(0, e.update(PadMenuKeys.DOWN));
        // A new press counts
        int edges = e.update(PadMenuKeys.DOWN | PadMenuKeys.A);
        assertEquals(PadMenuKeys.A, PadMenuKeys.pressed(edges));
        edges = e.update(PadMenuKeys.A);
        assertEquals(0, edges); // DOWN's release: it was held from before
        edges = e.update(0);
        assertEquals(PadMenuKeys.A, PadMenuKeys.released(edges));
    }

    @Test
    public void rollingBetweenDirections() {
        PadMenuKeys.Edges e = new PadMenuKeys.Edges();
        e.begin(0);
        e.update(PadMenuKeys.LEFT);
        int edges = e.update(PadMenuKeys.UP);
        assertEquals(PadMenuKeys.UP, PadMenuKeys.pressed(edges));
        assertEquals(PadMenuKeys.LEFT, PadMenuKeys.released(edges));
    }

    @Test
    public void activeFromBeginToEnd() {
        PadMenuKeys.Edges e = new PadMenuKeys.Edges();
        assertEquals(false, e.active());
        e.begin(0);
        assertEquals(true, e.active());
        e.update(PadMenuKeys.B);
        e.end();
        assertEquals(false, e.active());
        // A new menu starts clean: B was never pressed in it
        e.begin(PadMenuKeys.B);
        assertEquals(0, e.update(0));
    }
}
