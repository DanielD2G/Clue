package com.clue.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

public class ControllerTypeTest {
    @Test
    public void automaticKeepsMoonlightsRule() {
        // A Switch Pro Controller with motion sensors goes as unknown: the host makes a DualShock 4
        assertEquals(MoonBridge.LI_CTYPE_UNKNOWN, ControllerType.reported(ControllerType.AUTO, MoonBridge.LI_CTYPE_NINTENDO, true));
        assertEquals(MoonBridge.LI_CTYPE_NINTENDO, ControllerType.reported(ControllerType.AUTO, MoonBridge.LI_CTYPE_NINTENDO, false));
        assertEquals(MoonBridge.LI_CTYPE_PS, ControllerType.reported(ControllerType.AUTO, MoonBridge.LI_CTYPE_PS, true));
        assertEquals(MoonBridge.LI_CTYPE_XBOX, ControllerType.reported(null, MoonBridge.LI_CTYPE_XBOX, false));
        assertEquals(MoonBridge.LI_CTYPE_XBOX, ControllerType.reported("unknown value", MoonBridge.LI_CTYPE_XBOX, false));
    }

    @Test
    public void aChoiceWinsWhateverThePad() {
        assertEquals(MoonBridge.LI_CTYPE_XBOX, ControllerType.reported(ControllerType.XBOX, MoonBridge.LI_CTYPE_NINTENDO, true));
        assertEquals(MoonBridge.LI_CTYPE_PS, ControllerType.reported(ControllerType.PLAYSTATION, MoonBridge.LI_CTYPE_XBOX, false));
        assertEquals(MoonBridge.LI_CTYPE_NINTENDO, ControllerType.reported(ControllerType.NINTENDO, MoonBridge.LI_CTYPE_XBOX, true));
    }

    @Test
    public void xboxTellsThePcNoMotionOrTouchpad() {
        short all = (short) (MoonBridge.LI_CCAP_ACCEL | MoonBridge.LI_CCAP_GYRO | MoonBridge.LI_CCAP_TOUCHPAD
                | MoonBridge.LI_CCAP_BATTERY_STATE | MoonBridge.LI_CCAP_RUMBLE);
        assertEquals((short) (MoonBridge.LI_CCAP_BATTERY_STATE | MoonBridge.LI_CCAP_RUMBLE),
                ControllerType.capabilities(ControllerType.XBOX, all));
        assertEquals(all, ControllerType.capabilities(ControllerType.AUTO, all));
        assertEquals(all, ControllerType.capabilities(ControllerType.PLAYSTATION, all));
    }

    @Test
    public void clickpadOnlyWhenThePcMakesAPlayStationPadFromAnother() {
        assertTrue(ControllerType.emulatesClickpad(MoonBridge.LI_CTYPE_UNKNOWN, MoonBridge.LI_CTYPE_NINTENDO, true));
        // A generic pad without motion: the PC makes an Xbox pad, which has no touchpad to click
        assertFalse(ControllerType.emulatesClickpad(MoonBridge.LI_CTYPE_UNKNOWN, MoonBridge.LI_CTYPE_UNKNOWN, false));
        assertTrue(ControllerType.emulatesClickpad(MoonBridge.LI_CTYPE_PS, MoonBridge.LI_CTYPE_XBOX, false));
        assertFalse(ControllerType.emulatesClickpad(MoonBridge.LI_CTYPE_XBOX, MoonBridge.LI_CTYPE_NINTENDO, true));
        assertFalse(ControllerType.emulatesClickpad(MoonBridge.LI_CTYPE_PS, MoonBridge.LI_CTYPE_PS, true));
    }
}
