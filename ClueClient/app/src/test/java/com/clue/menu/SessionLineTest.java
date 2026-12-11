package com.clue.menu;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SessionLineTest {

    @Test
    public void fullLine() {
        assertEquals("DanielsPC · 1904p · 165 FPS · AV1 · 1:24:07",
                SessionLine.format("DanielsPC", 1904, 165, "AV1", (1 * 3600 + 24 * 60 + 7) * 1000L + 999));
    }

    @Test
    public void leavesOutWhatIsUnknown() {
        assertEquals("1080p · 60 FPS", SessionLine.format(null, 1080, 60, null, -1));
        assertEquals("PC · 1080p · 60 FPS · HEVC", SessionLine.format("PC", 1080, 60, "HEVC", -1));
    }

    @Test
    public void clockStartsAtZeroAndPadsMinutesAndSeconds() {
        assertEquals("1080p · 60 FPS · 0:00:00", SessionLine.format(null, 1080, 60, null, 0));
        assertEquals("1080p · 60 FPS · 0:05:09", SessionLine.format(null, 1080, 60, null, 309_000));
        assertEquals("1080p · 60 FPS · 27:46:40", SessionLine.format(null, 1080, 60, null, 100_000_000));
    }
}
