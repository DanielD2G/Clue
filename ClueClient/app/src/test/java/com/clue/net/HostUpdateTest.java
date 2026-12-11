package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/** Recorded shapes from Rubylight's native API docs (Capabilities, Power and update, Errors). */
public class HostUpdateTest {
    static final String CAPS_UPDATE_HOST_CONTROL = "{\"api_version\":1,"
            + "\"host\":{\"name\":\"GAMING-PC\",\"version\":\"4.3.3\",\"unique_id\":\"5E0F\"},"
            + "\"features\":[\"library\",\"session\",\"power.restart\",\"update\",\"pairing.approve\"],"
            + "\"permissions\":{\"list\":true,\"view\":true,\"launch\":true,\"host_control\":true}}";
    static final String CAPS_UPDATE_NO_HOST_CONTROL = CAPS_UPDATE_HOST_CONTROL.replace("\"host_control\":true",
            "\"host_control\":false");
    static final String CAPS_NO_UPDATE = CAPS_UPDATE_HOST_CONTROL.replace(",\"update\"", "");

    static final String IDLE_UP_TO_DATE = "{\"current_version\":\"4.3.3\",\"latest_version\":null,\"phase\":\"idle\","
            + "\"install_supported\":true,\"error\":null,\"waiting_for\":null,\"install_now\":false}";
    static final String IDLE_OFFERED = "{\"current_version\":\"4.3.3\",\"latest_version\":\"v4.4.0\",\"phase\":\"idle\","
            + "\"install_supported\":true,\"error\":null,\"waiting_for\":null,\"install_now\":false}";
    static final String WAITING = "{\"current_version\":\"4.3.3\",\"latest_version\":\"4.4.0\",\"phase\":\"waiting\","
            + "\"install_supported\":true,\"error\":null,"
            + "\"waiting_for\":\"Living room TV is streaming from this PC.\",\"install_now\":true}";
    static final String FAILED = "{\"current_version\":\"4.3.3\",\"latest_version\":\"4.4.0\",\"phase\":\"failed\","
            + "\"install_supported\":true,\"error\":\"The download did not match the release.\",\"waiting_for\":null,"
            + "\"install_now\":false}";
    static final String HOST_IN_USE = "{\"error\":{\"code\":\"host_in_use\","
            + "\"message\":\"Living room TV is streaming from this PC.\",\"setting\":null,\"retry_after_ms\":null}}";

    @After
    public void tearDown() {
        HostUpdate.forgetAll();
    }

    @Test
    public void installNeedsTheFeatureAndHostControl() {
        assertTrue(HostUpdate.allowsInstall(CAPS_UPDATE_HOST_CONTROL));
        assertFalse(HostUpdate.allowsInstall(CAPS_UPDATE_NO_HOST_CONTROL));
        assertFalse(HostUpdate.allowsInstall(CAPS_NO_UPDATE));
    }

    @Test
    public void missingOrBrokenCapabilitiesAllowNothing() {
        assertFalse(HostUpdate.allowsInstall(null));
        assertFalse(HostUpdate.allowsInstall(""));
        assertFalse(HostUpdate.allowsInstall("<html>404</html>"));
        assertFalse(HostUpdate.allowsInstall("{\"features\":[\"update\"]}"));
        assertFalse(HostUpdate.allowsInstall("{\"features\":\"update\",\"permissions\":{\"host_control\":true}}"));
        // Only a JSON true counts
        assertFalse(HostUpdate.allowsInstall(CAPS_UPDATE_HOST_CONTROL.replace("\"host_control\":true",
                "\"host_control\":\"true\"")));
    }

    @Test
    public void upToDateOffersNothing() {
        HostUpdate u = HostUpdate.parse(IDLE_UP_TO_DATE);
        assertNotNull(u);
        assertNull(u.offered());
        assertFalse(u.installable());
        assertFalse(u.worthShowing());
    }

    @Test
    public void anIdleHostWithANewerReleaseOffersItWithoutItsV() {
        HostUpdate u = HostUpdate.parse(IDLE_OFFERED);
        assertEquals("4.4.0", u.offered());
        assertTrue(u.installable());
        assertTrue(u.worthShowing());
    }

    @Test
    public void theRunningVersionIsNotOffered() {
        HostUpdate u = HostUpdate.parse(IDLE_OFFERED.replace("v4.4.0", "v4.3.3"));
        assertNull(u.offered());
    }

    @Test
    public void aHostThatCannotInstallOffersNothing() {
        HostUpdate u = HostUpdate.parse(IDLE_OFFERED.replace("\"install_supported\":true", "\"install_supported\":false"));
        assertNull(u.offered());
    }

    @Test
    public void inProgressPhasesHideInstall() {
        HostUpdate u = HostUpdate.parse(WAITING);
        assertTrue(u.inProgress());
        assertFalse(u.installable());
        assertTrue(u.worthShowing());
        assertEquals("Living room TV is streaming from this PC.", u.waitingFor);
        for (String phase : new String[]{"downloading", "ready", "installing", "verifying"}) {
            HostUpdate p = HostUpdate.parse(IDLE_OFFERED.replace("\"idle\"", "\"" + phase + "\""));
            assertTrue(phase, p.inProgress());
            assertFalse(phase, p.installable());
        }
    }

    @Test
    public void aFailedUpdateShowsItsErrorAndMayBeTriedAgain() {
        HostUpdate u = HostUpdate.parse(FAILED);
        assertTrue(u.failed());
        assertFalse(u.inProgress());
        assertTrue(u.installable());
        assertEquals("The download did not match the release.", u.error);
    }

    @Test
    public void notAnUpdateAnswerIsNull() {
        assertNull(HostUpdate.parse(null));
        assertNull(HostUpdate.parse("[]"));
        assertNull(HostUpdate.parse("{\"games\":[]}"));
        assertNull(HostUpdate.parse(HOST_IN_USE));
        assertNull(HostUpdate.parse("not json"));
    }

    @Test
    public void aVersionThatIsNotShapedLikeOneIsNone() {
        HostUpdate u = HostUpdate.parse(IDLE_OFFERED.replace("v4.4.0", "4.4.0<script>"));
        assertNull(u.latestVersion);
        assertNull(u.offered());
        u = HostUpdate.parse(IDLE_OFFERED.replace("v4.4.0", "1234567890123456789012345678901234567890X"));
        assertNull(u.offered());
        assertEquals("4.4.0-beta.1+build.7", HostUpdate.version("v4.4.0-beta.1+build.7"));
    }

    @Test
    public void hostTextIsPlainCleanedAndCut() {
        assertNull(HostUpdate.text(null));
        assertNull(HostUpdate.text(" \n\t "));
        assertEquals("Living room TV is streaming.", HostUpdate.text("  Living room\nTV\u0000 is ‮streaming. "));
        StringBuilder longer = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longer.append('a');
        }
        String cut = HostUpdate.text(longer.toString());
        assertEquals(HostUpdate.MAX_TEXT, cut.length());
        assertTrue(cut.endsWith("…"));
    }

    @Test
    public void errorAnswersGiveCodeAndMessage() {
        assertEquals("host_in_use", HostUpdate.errorCode(HOST_IN_USE));
        assertEquals("Living room TV is streaming from this PC.", HostUpdate.errorMessage(HOST_IN_USE));
        assertNull(HostUpdate.errorMessage("{}"));
        assertNull(HostUpdate.errorMessage(null));
    }

    @Test
    public void arrivedIgnoresOneLeadingVAndSpaces() {
        assertTrue(HostUpdate.arrived(" v4.4.0", "4.4.0"));
        assertFalse(HostUpdate.arrived("4.3.3", "4.4.0"));
        assertFalse(HostUpdate.arrived("", ""));
    }

    @Test
    public void eachPcIsAskedOncePerLaunchUnlessThePcsPageOpens() {
        assertTrue(HostUpdate.shouldCheck("ABC", false));
        assertFalse(HostUpdate.shouldCheck("abc", false));
        assertTrue(HostUpdate.shouldCheck("abc", true));
        assertTrue(HostUpdate.shouldCheck("other", false));
        assertFalse(HostUpdate.shouldCheck(null, true));
    }

    /** Answers each native API path from a map and records what was asked. */
    private static HostUpdate.Requester host(java.util.Map<String, HostUpdateFollower.Answer> answers, java.util.List<String> asked) {
        return path -> {
            asked.add(path);
            HostUpdateFollower.Answer a = answers.get(path);
            if (a == null) {
                throw new java.io.IOException("unreachable");
            }
            return a;
        };
    }

    @Test
    public void checkAsksTheUpdaterOnlyWithTheFeatureAndHostControl() {
        java.util.Map<String, HostUpdateFollower.Answer> answers = new java.util.HashMap<>();
        java.util.List<String> asked = new java.util.ArrayList<>();
        answers.put("capabilities", new HostUpdateFollower.Answer(200, CAPS_UPDATE_NO_HOST_CONTROL));
        answers.put("update", new HostUpdateFollower.Answer(200, IDLE_OFFERED));
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        assertEquals(java.util.Arrays.asList("capabilities"), asked);
        assertNull(HostUpdate.known("pc"));

        asked.clear();
        answers.put("capabilities", new HostUpdateFollower.Answer(200, CAPS_UPDATE_HOST_CONTROL));
        HostUpdate u = HostUpdate.check(host(answers, asked), "pc");
        assertEquals("4.4.0", u.offered());
        assertEquals(java.util.Arrays.asList("capabilities", "update"), asked);
        assertEquals(u, HostUpdate.known("pc"));
    }

    @Test
    public void checkShowsNothingWithoutTheNativeApiOrAnAnswer() {
        java.util.Map<String, HostUpdateFollower.Answer> answers = new java.util.HashMap<>();
        java.util.List<String> asked = new java.util.ArrayList<>();
        // A host without the native API answers 404
        answers.put("capabilities", new HostUpdateFollower.Answer(404, "{\"error\":{\"code\":\"not_found\"}}"));
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        assertEquals(java.util.Arrays.asList("capabilities"), asked);
        // Unreachable
        answers.clear();
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        // Allowed, but the updater does not answer, or has nothing
        answers.put("capabilities", new HostUpdateFollower.Answer(200, CAPS_UPDATE_HOST_CONTROL));
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        answers.put("update", new HostUpdateFollower.Answer(500, "{}"));
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        answers.put("update", new HostUpdateFollower.Answer(200, IDLE_UP_TO_DATE));
        assertNull(HostUpdate.check(host(answers, asked), "pc"));
        assertNull(HostUpdate.known("pc"));
    }

    @Test
    public void rememberedAnswersAreKeptPerPc() {
        HostUpdate u = HostUpdate.parse(IDLE_OFFERED);
        HostUpdate.remember("ABC", u);
        assertEquals(u, HostUpdate.known("abc"));
        HostUpdate.remember("abc", null);
        assertNull(HostUpdate.known("ABC"));
    }
}
