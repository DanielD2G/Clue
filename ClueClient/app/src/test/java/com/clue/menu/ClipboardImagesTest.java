package com.clue.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.clue.net.ClipboardImage;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

public class ClipboardImagesTest {
    @Test
    public void theProviderServesOnlyItsOwnNames() {
        assertTrue(ClipboardImages.isOurName("clip-1765800000000.png"));
        assertFalse(ClipboardImages.isOurName("../clip-1.png"));
        assertFalse(ClipboardImages.isOurName("clip-1.png/../../x"));
        assertFalse(ClipboardImages.isOurName("shared_prefs.xml"));
        assertFalse(ClipboardImages.isOurName(""));
        assertFalse(ClipboardImages.isOurName(null));
    }

    @Test
    public void copyStopsAtTheLimit() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(10, ClipboardImages.copyAtMost(new ByteArrayInputStream(new byte[10]), out, 10));
        assertEquals(-1, ClipboardImages.copyAtMost(new ByteArrayInputStream(new byte[11]), new ByteArrayOutputStream(), 10));
    }

    @Test
    public void onlyTheNewestImageIsKept() throws Exception {
        File dir = Files.createTempDirectory("clip").toFile();
        File old = new File(dir, "clip-1.png"), now = new File(dir, "clip-2.png");
        assertTrue(old.createNewFile());
        assertTrue(now.createNewFile());
        ClipboardImages.keepOnly(dir, now);
        assertFalse(old.exists());
        assertTrue(now.exists());
        assertTrue(now.delete());
        assertTrue(dir.delete());
    }

    @Test
    public void sendingAndGettingSayDifferentThingsWhereItMatters() {
        assertNotEquals(ClipboardImages.message(ClipboardImage.Result.OK, true), ClipboardImages.message(ClipboardImage.Result.OK, false));
        assertNotEquals(ClipboardImages.message(ClipboardImage.Result.TOO_LARGE, true),
                ClipboardImages.message(ClipboardImage.Result.TOO_LARGE, false));
        for (ClipboardImage.Result r : ClipboardImage.Result.values()) {
            assertNotEquals(0, ClipboardImages.message(r, true));
        }
    }
}
