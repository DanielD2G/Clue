package com.clue.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import com.limelight.nvstream.input.ControllerPacket;

import org.junit.Test;

public class ShortcutTest {
    @Test
    public void encodesAndDecodes() {
        Shortcut s = new Shortcut(ControllerPacket.PLAY_FLAG | Shortcut.LT, Shortcut.HOLD, 1250);
        assertEquals("1000010:1:1250", s.encode());
        assertEquals(s, Shortcut.decode(s.encode()));
        assertEquals("10:2:750", Shortcuts.DEFAULT_MENU.encode());
        assertEquals("330:0:0", Shortcuts.DEFAULT_QUIT.encode());
        assertEquals(Shortcuts.DEFAULT_QUIT, Shortcut.decode("330:0:0"));
    }

    @Test
    public void togetherKeepsNoTime() {
        assertEquals(0, new Shortcut(ControllerPacket.A_FLAG | ControllerPacket.B_FLAG, Shortcut.TOGETHER, 900).holdMs);
    }

    @Test
    public void rejectsWhatCannotBeSaved() {
        assertNull(Shortcut.decode(null));
        assertNull(Shortcut.decode(""));
        assertNull(Shortcut.decode("10:2"));
        assertNull(Shortcut.decode("zz:1:1000"));
        assertNull(Shortcut.decode("10:7:1000"));           // no such gesture
        assertNull(Shortcut.decode("10:0:0"));              // Together needs two buttons
        assertNull(Shortcut.decode("10:1:400"));            // under 0.5 s
        assertNull(Shortcut.decode("10:1:5250"));           // over 5 s
        assertNull(Shortcut.decode("10:1:1100"));           // off the 0.25 s steps
        assertNull(Shortcut.decode("0:1:1000"));            // no buttons
        assertNull(Shortcut.decode("800:1:1000"));          // a bit no button uses
        assertTrue(new Shortcut(ControllerPacket.A_FLAG, Shortcut.HOLD, 500).isValid());
        assertTrue(new Shortcut(ControllerPacket.A_FLAG, Shortcut.TAP_HOLD, 5000).isValid());
    }

    @Test
    public void clashIsWhatKeepsAShortcutFromFiring() {
        Shortcut hold1 = new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.HOLD, 1000);
        Shortcut hold2 = new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.HOLD, 2000);
        Shortcut tap = new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.TAP_HOLD, 750);
        assertTrue(hold1.clashesWith(hold2));
        // A hold longer than the tap-then-hold: the tap's second press ends first, a plain hold later
        assertFalse(hold1.clashesWith(tap));
        assertFalse(tap.clashesWith(hold1));
        // A hold as short as the tap-then-hold's would end first on its second press
        Shortcut hold05 = new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.HOLD, 500);
        assertTrue(hold05.clashesWith(tap));
        assertTrue(tap.clashesWith(new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.HOLD, 750)));
        // Together fires at once: no hold on the same buttons ever would
        int ab = ControllerPacket.A_FLAG | ControllerPacket.B_FLAG;
        Shortcut together = new Shortcut(ab, Shortcut.TOGETHER, 0);
        assertTrue(together.clashesWith(new Shortcut(ab, Shortcut.HOLD, 2000)));
        assertTrue(new Shortcut(ab, Shortcut.TAP_HOLD, 1000).clashesWith(together));
        assertFalse(together.clashesWith(new Shortcut(ControllerPacket.A_FLAG, Shortcut.HOLD, 2000)));
        Shortcut[] all = {Shortcuts.DEFAULT_MENU, null, Shortcuts.DEFAULT_QUIT};
        assertEquals(Shortcuts.MENU, Shortcuts.clash(all, Shortcuts.MOUSE,
                new Shortcut(ControllerPacket.PLAY_FLAG, Shortcut.TAP_HOLD, 2000)));
        assertEquals(-1, Shortcuts.clash(all, Shortcuts.MENU, Shortcuts.DEFAULT_MENU)); // its own
        assertEquals(-1, Shortcuts.clash(all, Shortcuts.MOUSE, hold1));
        assertEquals(-1, Shortcuts.clash(all, Shortcuts.MOUSE, null));
    }

    @Test
    public void storedValues() {
        assertEquals(Shortcuts.DEFAULT_MENU, Shortcuts.fromStored(Shortcuts.MENU, null));
        assertNull(Shortcuts.fromStored(Shortcuts.MOUSE, null));            // mouse: unassigned by default
        assertEquals(Shortcuts.DEFAULT_QUIT, Shortcuts.fromStored(Shortcuts.QUIT, null));
        assertNull(Shortcuts.fromStored(Shortcuts.MENU, ""));               // removed
        assertEquals(Shortcuts.DEFAULT_QUIT, Shortcuts.fromStored(Shortcuts.QUIT, "garbage"));
        Shortcut s = new Shortcut(ControllerPacket.BACK_FLAG, Shortcut.HOLD, 1000);
        assertEquals(s, Shortcuts.fromStored(Shortcuts.MOUSE, Shortcuts.toStored(s)));
        assertEquals("", Shortcuts.toStored(null));
    }

    @Test
    public void keysMapAsTheStreamMapsThem() {
        assertEquals(ControllerPacket.A_FLAG, Shortcut.fromKey(KeyEvent.KEYCODE_BUTTON_A, 0));
        assertEquals(ControllerPacket.PLAY_FLAG, Shortcut.fromKey(KeyEvent.KEYCODE_MENU, 0));
        assertEquals(ControllerPacket.BACK_FLAG, Shortcut.fromKey(KeyEvent.KEYCODE_BACK, 0));
        assertEquals(Shortcut.LT, Shortcut.fromKey(KeyEvent.KEYCODE_BUTTON_L2, 0));
        assertEquals(ControllerPacket.UP_FLAG | ControllerPacket.LEFT_FLAG,
                Shortcut.fromKey(KeyEvent.KEYCODE_DPAD_UP_LEFT, 0));
        assertEquals(ControllerPacket.PADDLE3_FLAG, Shortcut.fromKey(KeyEvent.KEYCODE_UNKNOWN, 0x2c6));
        assertEquals(0, Shortcut.fromKey(KeyEvent.KEYCODE_UNKNOWN, 0x100));
        assertEquals(0, Shortcut.fromKey(KeyEvent.KEYCODE_VOLUME_UP, 0));
    }

    @Test
    public void triggerThreshold() {
        assertEquals(0, Shortcut.triggers(0.49f, 0f));
        assertEquals(Shortcut.LT, Shortcut.triggers(0.5f, 0.1f));
        assertEquals(Shortcut.LT | Shortcut.RT, Shortcut.triggerBytes((byte) 0xFF, (byte) 0x80));
        assertEquals(0, Shortcut.triggerBytes((byte) 0x7F, (byte) 0));
    }

    @Test
    public void namesAndHoldSteps() {
        assertEquals("Start + Select + LB + RB", Shortcut.names(Shortcuts.DEFAULT_QUIT.buttons));
        assertEquals("0.75", Shortcut.seconds(750).replace(',', '.'));
        assertEquals("1.5", Shortcut.seconds(1500).replace(',', '.'));
        assertEquals("2", Shortcut.seconds(2000));
        assertEquals("Start", Shortcut.name(ControllerPacket.PLAY_FLAG));
        assertEquals(500, Shortcut.clampHold(100));
        assertEquals(1250, Shortcut.clampHold(1200));
        assertEquals(5000, Shortcut.clampHold(9000));
    }
}
