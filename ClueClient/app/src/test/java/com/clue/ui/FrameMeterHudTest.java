package com.clue.ui;

import static org.junit.Assert.assertEquals;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;

public class FrameMeterHudTest {

    @Test
    public void levelsCycleCompactFullOff() {
        assertEquals(FrameMeterHud.COMPACT, FrameMeterHud.next(FrameMeterHud.OFF));
        assertEquals(FrameMeterHud.FULL, FrameMeterHud.next(FrameMeterHud.COMPACT));
        assertEquals(FrameMeterHud.OFF, FrameMeterHud.next(FrameMeterHud.FULL));
    }

    @Test
    public void levelsMatchTheMeterStyles() {
        assertEquals(FrameMeterView.COMPACT, FrameMeterHud.COMPACT);
        assertEquals(FrameMeterView.FULL, FrameMeterHud.FULL);
    }

    @Test
    public void codecLabels() {
        assertEquals("H.264", FrameMeterHud.codecLabel(MoonBridge.VIDEO_FORMAT_H264));
        assertEquals("HEVC", FrameMeterHud.codecLabel(MoonBridge.VIDEO_FORMAT_H265));
        assertEquals("HEVC 10", FrameMeterHud.codecLabel(MoonBridge.VIDEO_FORMAT_H265_MAIN10));
        assertEquals("AV1", FrameMeterHud.codecLabel(MoonBridge.VIDEO_FORMAT_AV1_MAIN8));
        assertEquals("AV1 10", FrameMeterHud.codecLabel(MoonBridge.VIDEO_FORMAT_AV1_MAIN10));
        assertEquals("VBC2", FrameMeterHud.codecLabel(com.limelight.binding.video.PerfOverlayListener.FORMAT_VBC2));
        assertEquals("—", FrameMeterHud.codecLabel(0));
    }
}
