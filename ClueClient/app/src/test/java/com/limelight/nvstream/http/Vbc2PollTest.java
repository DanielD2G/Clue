package com.limelight.nvstream.http;

import com.limelight.BuildConfig;
import com.limelight.nvstream.http.PairingManager.PairState;
import org.junit.Test;
import static org.junit.Assert.*;

public class Vbc2PollTest {
    private static final String INFO = "<root status_code=\"200\"><ClueVbc2Version>3</ClueVbc2Version>"
            + "<ServerCodecModeSupport>65793</ServerCodecModeSupport></root>";

    @Test public void selectorFollowsTheActualPairedServerResponse() throws Exception {
        assertEquals(BuildConfig.VBC2, NvHTTP.pollVbc2Offer(PairState.PAIRED, INFO));
        assertFalse(NvHTTP.pollVbc2Offer(PairState.NOT_PAIRED, INFO));
    }

    @Test public void incompatibleOrMissingFieldsHideTheSelector() throws Exception {
        for (String version : new String[]{"1", "2", "4", "unknown", ""}) {
            assertFalse(NvHTTP.pollVbc2Offer(PairState.PAIRED, INFO.replace(">3<", ">" + version + "<")));
        }
        assertFalse(NvHTTP.pollVbc2Offer(PairState.PAIRED, INFO.replace("65793", "257")));
        assertFalse(NvHTTP.pollVbc2Offer(PairState.PAIRED, INFO.replace("65793", "bad")));
        assertFalse(NvHTTP.pollVbc2Offer(PairState.PAIRED, "<root status_code=\"200\"/>"));
    }
}
