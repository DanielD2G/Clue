package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReplaceConfirmationTest {

    @Test
    public void onlyAHostWithTheNativeApiTakesTheParameter() {
        assertFalse(ReplaceConfirmation.supported(0)); // absent (ClueHost, Sunshine) or unpaired
        assertTrue(ReplaceConfirmation.supported(1));
        assertTrue(ReplaceConfirmation.supported(2));
    }

    @Test
    public void otherHostsGetNoParameter() {
        assertEquals("", ReplaceConfirmation.launchParameter(false, false));
        assertEquals("", ReplaceConfirmation.launchParameter(false, true));
    }

    @Test
    public void aLaunchClosesTheOtherGameOnlyWithTheUsersYes() {
        // "0" never redeems the host's prompt, so a retry or a second tap cannot close the game
        assertEquals("&rlConfirmReplace=0", ReplaceConfirmation.launchParameter(true, false));
        assertEquals("&rlConfirmReplace=1", ReplaceConfirmation.launchParameter(true, true));
    }

    @Test
    public void only410FromAHostThatTakesTheParameterIsAPrompt() {
        assertTrue(ReplaceConfirmation.isPrompt(true, 410));
        // ClueHost and other hosts keep showing the 410 as a failure, as before
        assertFalse(ReplaceConfirmation.isPrompt(false, 410));
        for (int code : new int[] {0, 400, 403, 404, 409, 470, 503, 599}) {
            assertFalse("status " + code, ReplaceConfirmation.isPrompt(true, code));
        }
    }
}
