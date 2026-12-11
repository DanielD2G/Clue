package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

public class HostUpdateFollowerTest {
    private static final String OFFERED = HostUpdateTest.IDLE_OFFERED;
    private static final String INSTALLING = OFFERED.replace("\"idle\"", "\"installing\"")
            .replace("\"install_now\":false", "\"install_now\":true");
    private static final String BACK_NEW = "{\"current_version\":\"4.4.0\",\"latest_version\":null,\"phase\":\"idle\","
            + "\"install_supported\":true,\"error\":null,\"waiting_for\":null,\"install_now\":false}";
    private static final String BACK_OLD = HostUpdateTest.IDLE_UP_TO_DATE.replace("\"error\":null",
            "\"error\":\"Setup rolled back.\"");

    /** Answers GET /update from a queue (the last answer repeats; null is "no answer") and records calls. */
    private static final class FakeHost implements HostUpdateFollower.Host {
        HostUpdateFollower.Answer install = new HostUpdateFollower.Answer(202, INSTALLING);
        boolean unreachable;
        final Deque<String> updates = new LinkedList<>();
        final List<String> calls = new ArrayList<>();
        String last;

        @Override
        public HostUpdateFollower.Answer install() throws IOException {
            calls.add("install");
            if (unreachable) {
                throw new IOException("no route");
            }
            return install;
        }

        @Override
        public String update() {
            calls.add("update");
            if (!updates.isEmpty()) {
                last = updates.poll();
            }
            return last;
        }
    }

    private static final class Recorder implements HostUpdateFollower.Ui {
        final List<String> events = new ArrayList<>();

        @Override public void started(String version) { events.add("started " + version); }
        @Override public void waiting(String reason) { events.add("waiting " + reason); }
        @Override public void back(String version) { events.add("back " + version); }
        @Override public void timedOut(String version) { events.add("timedOut " + version); }
        @Override public void nothingToInstall() { events.add("nothing"); }
        @Override public void updateFailed(String error) { events.add("updateFailed " + error); }
        @Override public void cameBackOn(String version, String error) { events.add("cameBackOn " + version + " " + error); }
        @Override public void refused(String message, String code) { events.add("refused " + code + " " + message); }
        @Override public void failed() { events.add("failed"); }
    }

    private final List<Long> slept = new ArrayList<>();
    private final HostUpdateFollower.Sleeper sleeper = ms -> {
        slept.add(ms);
        return true;
    };

    private List<String> run(FakeHost host) {
        Recorder ui = new Recorder();
        new HostUpdateFollower(host, ui, sleeper, false).run();
        return ui.events;
    }

    @Test
    public void installsThenFollowsUntilTheHostIsBackOnTheNewVersion() {
        FakeHost host = new FakeHost();
        host.updates.add(INSTALLING);
        host.updates.add(null);
        host.updates.add(null);
        host.updates.add(BACK_NEW);
        List<String> events = run(host);
        assertEquals(Arrays.asList("started 4.4.0", "back 4.4.0"), events);
        assertEquals(4, slept.size());
        assertEquals(HostUpdateFollower.POLL_MS, (long) slept.get(0));
        assertEquals("install", host.calls.get(0));
    }

    @Test
    public void refusalsCarryTheHostsWords() {
        FakeHost host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(409, HostUpdateTest.HOST_IN_USE);
        assertEquals(Arrays.asList("refused host_in_use Living room TV is streaming from this PC."), run(host));
        assertEquals(Arrays.asList("install"), host.calls);

        host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(403, "{\"error\":{\"code\":\"host_control_required\","
                + "\"message\":\"Turn on Host control for this device.\"}}");
        assertEquals(Arrays.asList("refused host_control_required Turn on Host control for this device."), run(host));

        host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(409, "{\"error\":{\"code\":\"update_unavailable\","
                + "\"message\":\"No newer release is available.\"}}");
        assertEquals(Arrays.asList("refused update_unavailable No newer release is available."), run(host));
    }

    @Test
    public void anUnreachableHostOrAnUnreadableAnswerFails() {
        FakeHost host = new FakeHost();
        host.unreachable = true;
        assertEquals(Arrays.asList("failed"), run(host));

        host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(500, "{\"error\":{\"code\":\"internal\",\"message\":\"x\"}}");
        assertEquals(Arrays.asList("failed"), run(host));

        host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(202, "not json");
        assertEquals(Arrays.asList("failed"), run(host));
    }

    @Test
    public void aTwoOhTwoWithNothingToInstallEndsAtOnce() {
        FakeHost host = new FakeHost();
        host.install = new HostUpdateFollower.Answer(202, HostUpdateTest.IDLE_UP_TO_DATE);
        assertEquals(Arrays.asList("nothing"), run(host));
        assertTrue(slept.isEmpty());
    }

    @Test
    public void aFailedPhaseEndsWithTheUpdatersWords() {
        FakeHost host = new FakeHost();
        host.updates.add(HostUpdateTest.FAILED);
        assertEquals(Arrays.asList("started 4.4.0", "updateFailed The download did not match the release."), run(host));
    }

    @Test
    public void backOnTheOldVersionAfterGoingAwayIsAGiveUp() {
        FakeHost host = new FakeHost();
        host.updates.add(INSTALLING);
        host.updates.add(null);
        host.updates.add(BACK_OLD);
        assertEquals(Arrays.asList("started 4.4.0", "cameBackOn 4.3.3 Setup rolled back."), run(host));
    }

    @Test
    public void theOldVersionBeforeGoingAwayIsNotAGiveUp() {
        // Still idle on the old version right after the 202 (the host has not started): keep waiting
        FakeHost host = new FakeHost();
        host.updates.add(HostUpdateTest.IDLE_UP_TO_DATE);
        host.updates.add(null);
        host.updates.add(BACK_NEW);
        assertEquals(Arrays.asList("started 4.4.0", "back 4.4.0"), run(host));
    }

    @Test
    public void waitingIsReportedOncePerReasonAndDoesNotUseTheActiveBudget() {
        FakeHost host = new FakeHost();
        String waiting = HostUpdateTest.WAITING;
        long active = HostUpdateFollower.WAIT_MS / HostUpdateFollower.POLL_MS;
        for (long i = 0; i < active + 10; i++) {
            host.updates.add(waiting);
        }
        host.updates.add(BACK_NEW);
        List<String> events = run(host);
        assertEquals(Arrays.asList("started 4.4.0", "waiting Living room TV is streaming from this PC.", "back 4.4.0"), events);
    }

    @Test
    public void timesOutAfterTheActiveBudget() {
        FakeHost host = new FakeHost();
        host.updates.add(INSTALLING); // repeats
        List<String> events = run(host);
        assertEquals(Arrays.asList("started 4.4.0", "timedOut 4.4.0"), events);
        assertEquals(HostUpdateFollower.WAIT_MS / HostUpdateFollower.POLL_MS, slept.size());
    }

    @Test
    public void timesOutAfterTheTotalBudgetWhileWaiting() {
        FakeHost host = new FakeHost();
        host.updates.add(HostUpdateTest.WAITING); // repeats
        List<String> events = run(host);
        assertEquals("timedOut 4.4.0", events.get(events.size() - 1));
        assertEquals(HostUpdateFollower.MAX_WAIT_MS / HostUpdateFollower.POLL_MS, slept.size());
        assertEquals(3L * 60 * 60_000, HostUpdateFollower.MAX_WAIT_MS);
    }

    @Test
    public void aCancelledWaitEndsSilently() {
        FakeHost host = new FakeHost();
        host.updates.add(INSTALLING);
        Recorder ui = new Recorder();
        new HostUpdateFollower(host, ui, ms -> false, false).run();
        assertEquals(Arrays.asList("started 4.4.0"), ui.events);
    }

    @Test
    public void theSimulationNeverAsksTheHost() {
        FakeHost host = new FakeHost();
        Recorder ui = new Recorder();
        new HostUpdateFollower(host, ui, sleeper, true).run();
        assertTrue(host.calls.isEmpty());
        assertEquals(Arrays.asList("refused simulated null"), ui.events);
    }
}
