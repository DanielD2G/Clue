package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class HostSessionTest {
    // docs/native-api.md, "Discovery and capabilities"
    private static final String CAPS = "{\"api_version\":1,\"host\":{\"name\":\"PC\",\"version\":\"4.3.3\"},"
            + "\"features\":[\"library\",\"session\",\"session.close_game\",\"session.launcher\","
            + "\"session.continue_here\",\"update\"],"
            + "\"permissions\":{\"list\":true,\"view\":true,\"launch\":true,\"host_control\":true}}";
    private static final String CAPS_NO_CONTROL = CAPS.replace("\"host_control\":true", "\"host_control\":false");

    // docs/native-api.md, "Session": this device streams app 1093052211
    private static final String MINE = "{\"revision\":42,\"state\":\"streaming\",\"owner\":\"you\","
            + "\"app\":{\"install_id\":\"c6f1\",\"app_id\":1093052211,\"title\":\"Dota 2\"},\"game_running\":true,"
            + "\"actions\":[{\"id\":\"resume\",\"allowed\":true},{\"id\":\"disconnect\",\"allowed\":true},"
            + "{\"id\":\"end\",\"allowed\":true},{\"id\":\"close_game\",\"allowed\":false,\"reason\":\"host_control_required\"}]}";

    private static final String OTHER = "{\"revision\":7,\"state\":\"streaming\",\"owner\":\"other_device\",\"app\":null,"
            + "\"playing_on\":{\"device\":\"Living room TV\",\"app\":{\"app_id\":1093052211,\"title\":\"Dota 2\"}},"
            + "\"actions\":[{\"id\":\"end\",\"allowed\":false,\"reason\":\"not_session_owner\"}]}";

    @Test
    public void featuresAreReadFromCapabilities() {
        HostSession.Features f = HostSession.features(CAPS);
        assertTrue(f.session);
        assertTrue(f.closeGame);
        assertTrue(f.continueHere);
        assertTrue(f.hostControl);
        assertFalse(HostSession.features(CAPS_NO_CONTROL).hostControl);
    }

    @Test
    public void aHostWithoutTheNativeApiListsNothing() {
        for (String body : new String[]{null, "", "<root status_code=\"404\"/>", "{}", "[]", "{\"features\":\"session\"}"}) {
            HostSession.Features f = HostSession.features(body);
            assertFalse(body, f.session);
            assertFalse(body, f.closeGame);
            assertFalse(body, f.continueHere);
        }
    }

    @Test
    public void subFeaturesNeedSession() {
        HostSession.Features f = HostSession.features("{\"features\":[\"session.close_game\",\"session.continue_here\"]}");
        assertFalse(f.closeGame);
        assertFalse(f.continueHere);
    }

    @Test
    public void sessionIsParsed() {
        HostSession s = HostSession.parse(MINE);
        assertNotNull(s);
        assertEquals("streaming", s.state);
        assertTrue(s.mine());
        assertEquals(1093052211, s.appId);
        assertTrue(s.gameRunning);
        assertTrue(s.allowed(HostSession.END));
        assertFalse(s.allowed(HostSession.CLOSE_GAME));
        assertFalse(s.allowed("unknown"));
        assertNull(s.playingOn);
        assertNull(HostSession.parse("{\"error\":{\"code\":\"x\"}}"));
        assertNull(HostSession.parse("not json"));
    }

    @Test
    public void offersOnTheAppThisDeviceStreams() {
        HostSession.Features f = HostSession.features(CAPS);
        assertEquals(Collections.singletonList(HostSession.END), HostSession.offersFor(f, HostSession.parse(MINE), 1093052211));
        // Another app's page offers nothing
        assertEquals(Collections.emptyList(), HostSession.offersFor(f, HostSession.parse(MINE), 5));
        // With Host control the host allows Close game too
        String withClose = MINE.replace("{\"id\":\"close_game\",\"allowed\":false,\"reason\":\"host_control_required\"}",
                "{\"id\":\"close_game\",\"allowed\":true}");
        assertEquals(Arrays.asList(HostSession.END, HostSession.CLOSE_GAME),
                HostSession.offersFor(f, HostSession.parse(withClose), 1093052211));
    }

    @Test
    public void continueHereWhenAnotherDevicePlays() {
        HostSession.Features f = HostSession.features(CAPS);
        HostSession s = HostSession.parse(OTHER);
        assertEquals("Living room TV", s.playingOn);
        assertEquals(1093052211, s.playingOnAppId);
        assertEquals(Collections.singletonList(HostSession.CONTINUE_HERE), HostSession.offersFor(f, s, 1093052211));
        assertEquals(Collections.emptyList(), HostSession.offersFor(f, s, 5));
        // Without the feature, nothing
        HostSession.Features noContinue = HostSession.features(CAPS.replace(",\"session.continue_here\"", ""));
        assertEquals(Collections.emptyList(), HostSession.offersFor(noContinue, s, 1093052211));
    }

    @Test
    public void nothingIsOfferedWithoutTheSessionFeature() {
        assertEquals(Collections.emptyList(),
                HostSession.offersFor(HostSession.Features.NONE, HostSession.parse(MINE), 1093052211));
        assertEquals(Collections.emptyList(), HostSession.offersFor(HostSession.features(CAPS), null, 1));
    }

    /** A fake host that records the requests and answers from a script. */
    private static final class FakeHost implements HostSession.Requester {
        final List<String> calls = new ArrayList<>();
        String caps, session;
        int actionCode = 200;
        String actionBody = MINE;
        boolean down;

        @Override
        public HostUpdateFollower.Answer request(boolean post, String path) throws IOException {
            calls.add((post ? "POST " : "GET ") + path);
            if (down) {
                throw new IOException("unreachable");
            }
            if (post) {
                return new HostUpdateFollower.Answer(actionCode, actionBody);
            }
            if ("capabilities".equals(path)) {
                return caps != null ? new HostUpdateFollower.Answer(200, caps) : new HostUpdateFollower.Answer(404, null);
            }
            return session != null ? new HostUpdateFollower.Answer(200, session) : new HostUpdateFollower.Answer(404, null);
        }
    }

    @Test
    public void readAsksForTheSessionOnlyWhenListed() {
        FakeHost classic = new FakeHost();
        HostSession.Snapshot s = HostSession.read(classic);
        assertFalse(s.features.session);
        assertNull(s.session);
        assertEquals(Collections.singletonList("GET capabilities"), classic.calls);

        FakeHost ruby = new FakeHost();
        ruby.caps = CAPS;
        ruby.session = MINE;
        s = HostSession.read(ruby);
        assertTrue(s.features.session);
        assertNotNull(s.session);
        assertEquals(Arrays.asList("GET capabilities", "GET session"), ruby.calls);

        FakeHost down = new FakeHost();
        down.down = true;
        assertFalse(HostSession.read(down).features.session);
    }

    @Test
    public void actionsUseTheDocumentedPaths() {
        FakeHost h = new FakeHost();
        assertTrue(HostSession.run(h, HostSession.END).done);
        assertTrue(HostSession.run(h, HostSession.CLOSE_GAME).done);
        assertTrue(HostSession.run(h, HostSession.CONTINUE_HERE).done);
        assertEquals(Arrays.asList("POST session/end", "POST session/close-game", "POST session/continue-here"), h.calls);
    }

    @Test
    public void aRefusedActionCarriesTheHostsWords() {
        FakeHost h = new FakeHost();
        h.actionCode = 409;
        h.actionBody = "{\"error\":{\"code\":\"session_busy\",\"message\":\"A launch is in progress\"}}";
        HostSession.Result r = HostSession.run(h, HostSession.END);
        assertFalse(r.done);
        assertEquals("A launch is in progress", r.message);
        h.down = true;
        r = HostSession.run(h, HostSession.END);
        assertFalse(r.done);
        assertNull(r.message);
    }

    @Test
    public void quitUsesCloseGameOnlyWhenTheHostAllowsIt() {
        // A classic host: nothing native, the caller uses /cancel
        FakeHost classic = new FakeHost();
        assertNull(HostSession.quitNatively(classic));
        assertEquals(Collections.singletonList("GET capabilities"), classic.calls);

        // Rubylight without Host control for this device: /cancel too
        FakeHost noControl = new FakeHost();
        noControl.caps = CAPS_NO_CONTROL;
        noControl.session = MINE;
        assertNull(HostSession.quitNatively(noControl));
        assertFalse(noControl.calls.contains("POST session/close-game"));

        // Rubylight that allows it
        FakeHost allowed = new FakeHost();
        allowed.caps = CAPS;
        allowed.session = MINE.replace("{\"id\":\"close_game\",\"allowed\":false,\"reason\":\"host_control_required\"}",
                "{\"id\":\"close_game\",\"allowed\":true}");
        assertNotNull(HostSession.quitNatively(allowed));
        assertTrue(allowed.calls.contains("POST session/close-game"));

        // A refused close falls back to /cancel
        allowed.actionCode = 409;
        assertNull(HostSession.quitNatively(allowed));
    }

    @Test
    public void onlyAHostWhoseServerinfoListsTheFieldIsAsked() {
        assertTrue(HostSession.listsLastFailure("<root status_code=\"200\"><RustHostLastFailure></RustHostLastFailure></root>"));
        assertTrue(HostSession.listsLastFailure("<root status_code=\"200\"><RustHostLastFailure/></root>"));
        assertTrue(HostSession.listsLastFailure("<root><RustHostLastFailure>Encoder failed</RustHostLastFailure></root>"));
        // ClueHost, Sunshine, or no serverinfo at all
        assertFalse(HostSession.listsLastFailure("<root status_code=\"200\"><hostname>PC</hostname></root>"));
        assertFalse(HostSession.listsLastFailure(null));
    }

    @Test
    public void theReasonIsWaitedForAtMostTheBound() {
        assertEquals("Encoder failed", HostSession.failureWithin(() -> "Encoder failed", 1_000));
        assertNull(HostSession.failureWithin(() -> {
            throw new IOException("unreachable");
        }, 1_000));
        // A PC that does not answer: the dialog waits the bound, not the request's timeouts
        long start = System.nanoTime();
        assertNull(HostSession.failureWithin(() -> {
            Thread.sleep(10_000);
            return "too late";
        }, 200));
        long waitedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue("waited " + waitedMs + " ms", waitedMs < 1_000);
        assertEquals(1_000L, HostSession.FAILURE_WAIT_MS);
    }

    @Test
    public void lastFailureIsCleanedAndNotRepeated() {
        assertNull(HostSession.lastFailure(null));
        assertNull(HostSession.lastFailure(""));
        assertNull(HostSession.lastFailure("  \n "));
        assertEquals("The player removed you from the game", HostSession.lastFailure(" The player removed\nyou from the game "));
        assertNull(HostSession.failureLine(null, "dialog"));
        assertNull(HostSession.failureLine("Encoder failed", "Error: Encoder failed"));
        assertEquals("Encoder failed", HostSession.failureLine("Encoder failed", "Connection terminated"));
    }
}
