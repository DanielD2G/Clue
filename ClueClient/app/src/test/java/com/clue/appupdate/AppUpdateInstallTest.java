package com.clue.appupdate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class AppUpdateInstallTest {
    // As the v0.1.1 release publishes it
    private static final String SUMS =
            "d8be62aa66169de9c2fb0452af515b306e1002c49c634114a827df5ba094e9a9  clue-0.1.1-game.apk\n"
            + "ED5040380C99B1D8CC050CC6196CD05433071C105F78BCB2A0B9CEA39DF5F572 *clue-0.1.1-standard.apk\n";

    @Test
    public void findsEachApksSum() {
        assertEquals("d8be62aa66169de9c2fb0452af515b306e1002c49c634114a827df5ba094e9a9",
                AppUpdateInstall.expectedSum(SUMS, "clue-0.1.1-game.apk"));
        assertEquals("ed5040380c99b1d8cc050cc6196cd05433071c105f78bcb2a0b9cea39df5f572",
                AppUpdateInstall.expectedSum(SUMS, "clue-0.1.1-standard.apk"));
    }

    @Test
    public void noSumForAnotherFileOrABrokenLine() {
        assertNull(AppUpdateInstall.expectedSum(SUMS, "clue-0.1.2-game.apk"));
        assertNull(AppUpdateInstall.expectedSum("abc  clue-0.1.1-game.apk", "clue-0.1.1-game.apk"));
        assertNull(AppUpdateInstall.expectedSum("", "clue-0.1.1-game.apk"));
    }

    @Test
    public void hexIsLowerCaseTwoDigitsAByte() {
        assertEquals("00ff7f80", AppUpdateInstall.hex(new byte[]{0, (byte) 0xFF, 0x7F, (byte) 0x80}));
    }
}
