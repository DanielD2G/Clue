package com.clue.settings;

import com.clue.defaults.Vbc2Profile;
import com.clue.net.HostCapabilities;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.preferences.PreferenceConfiguration;
import org.junit.Test;

import java.util.Arrays;
import static org.junit.Assert.*;

public class Vbc2SelectorTest {
    @Test public void addsOneChoiceOnlyToAnOfferingHost() {
        ClueSettingsSpec.Row row = ClueSettingsSpec.videoCodec(true);
        assertEquals(row.labels.length, row.values.length);
        assertEquals(ClueSettingsSpec.VBC2, row.values[row.values.length - 1]);
        assertArrayEquals(new String[]{"auto", "neverh265", "forceh265", "forceav1"},
                ClueSettingsSpec.videoCodec(false).values);
        assertFalse(Arrays.asList(ClueSettingsSpec.CODEC_VALUES).contains(ClueSettingsSpec.VBC2));
    }

    @Test public void newPollReplacesPreviousOffer() {
        ComputerDetails pc = new ComputerDetails();
        pc.offersVbc2 = true;
        ComputerDetails snapshot = new ComputerDetails(pc);
        assertTrue(snapshot.offersVbc2);
        snapshot.update(new ComputerDetails());
        assertFalse(snapshot.offersVbc2);
    }

    @Test public void retainsPerGameSettingsAndMatchesTheNegotiationGate() {
        PreferenceConfiguration p = new PreferenceConfiguration();
        p.width = 1920;
        p.height = 1080;
        p.fps = 120;
        p.stretchVideo = false;
        p.bitrate = 80000;
        p.enableHdr = true;
        p.automaticFec = true;
        Vbc2Profile.apply(p);
        assertTrue(HostCapabilities.vibeCodec(3, 0x10000, p.width, p.height, p.fps, p.bitrate, p.enableHdr));
        assertEquals(1920, p.width);
        assertEquals(1080, p.height);
        assertEquals(120, p.fps);
        assertEquals(80000, p.bitrate);
        assertFalse(p.stretchVideo);
        assertFalse(p.automaticFec);
        assertEquals(PreferenceConfiguration.FRAME_PACING_CLUE, p.framePacing);
    }
}
