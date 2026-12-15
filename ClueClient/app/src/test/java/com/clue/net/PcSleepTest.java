package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.limelight.nvstream.http.HostHttpResponseException;

import org.junit.Test;

import java.io.IOException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

public class PcSleepTest {
    private static final PowerActions READY = new PowerActions(true, true, true, "t1");
    private static final PowerActions BUSY = new PowerActions(true, true, false, null);

    /** Answers discovery from a queue (the last answer repeats) and records every call. */
    private static final class FakeHost implements PcSleep.Host {
        final Deque<PowerActions> answers = new LinkedList<>(); // takes null (no power actions)
        final List<String> calls = new ArrayList<>();
        boolean accept = true;
        Exception discoveryError;
        Exception sleepError;

        FakeHost(PowerActions... answers) {
            this.answers.addAll(Arrays.asList(answers));
        }

        @Override
        public void quitApp() {
            calls.add("quit");
        }

        @Override
        public PowerActions powerActions() throws Exception {
            calls.add("discover");
            if (discoveryError != null) {
                throw discoveryError;
            }
            return answers.size() > 1 ? answers.poll() : answers.peek();
        }

        @Override
        public boolean requestSleep(String token) throws Exception {
            calls.add("sleep " + token);
            if (sleepError != null) {
                throw sleepError;
            }
            return accept;
        }

        @Override
        public void pause(long ms) {
            calls.add("pause " + ms);
        }
    }

    @Test
    public void readyHostAcceptsTheSleepRequestOnce() {
        FakeHost host = new FakeHost(READY);
        PcSleep.Result r = PcSleep.run(host, false, false);
        assertEquals(PcSleep.Outcome.ACCEPTED, r.outcome);
        assertNull(r.error);
        assertEquals(Arrays.asList("discover", "sleep t1"), host.calls);
    }

    @Test
    public void quitsTheRetainedAppFirstOnlyWhenAsked() {
        FakeHost host = new FakeHost(READY);
        PcSleep.run(host, true, false);
        assertEquals(Arrays.asList("quit", "discover", "sleep t1"), host.calls);
    }

    @Test
    public void hostWithoutPowerActionsIsNotAllowed() {
        FakeHost host = new FakeHost((PowerActions) null);
        assertEquals(PcSleep.Outcome.NOT_ALLOWED, PcSleep.run(host, false, true).outcome);
        assertEquals(Arrays.asList("discover"), host.calls);
    }

    @Test
    public void supportedButNotAllowedIsNotAllowed() {
        FakeHost host = new FakeHost(new PowerActions(true, false, true, "t1"));
        assertEquals(PcSleep.Outcome.NOT_ALLOWED, PcSleep.run(host, false, false).outcome);
    }

    @Test
    public void busyHostIsBusyWithoutWaiting() {
        FakeHost host = new FakeHost(BUSY);
        assertEquals(PcSleep.Outcome.BUSY, PcSleep.run(host, false, false).outcome);
        assertEquals(Arrays.asList("discover"), host.calls);
    }

    @Test
    public void availableWithoutTokenIsBusy() {
        FakeHost host = new FakeHost(new PowerActions(true, true, true, null));
        assertEquals(PcSleep.Outcome.BUSY, PcSleep.run(host, false, false).outcome);
    }

    @Test
    public void waitingRepeatsDiscoveryUntilTheHostIsAvailable() {
        FakeHost host = new FakeHost(BUSY, BUSY, READY);
        assertEquals(PcSleep.Outcome.ACCEPTED, PcSleep.run(host, true, true).outcome);
        assertEquals(Arrays.asList("quit", "discover", "pause 500", "discover", "pause 500", "discover", "sleep t1"),
                host.calls);
    }

    @Test
    public void waitingGivesUpAfterTenPolls() {
        FakeHost host = new FakeHost(BUSY);
        assertEquals(PcSleep.Outcome.BUSY, PcSleep.run(host, false, true).outcome);
        assertEquals(1 + PcSleep.BUSY_POLLS, host.calls.stream().filter("discover"::equals).count());
        assertEquals(PcSleep.BUSY_POLLS, host.calls.stream().filter(c -> c.startsWith("pause")).count());
    }

    @Test
    public void refusedRequestFailsAsNotAccepted() {
        FakeHost host = new FakeHost(READY);
        host.accept = false;
        PcSleep.Result r = PcSleep.run(host, false, false);
        assertEquals(PcSleep.Outcome.FAILED, r.outcome);
        assertEquals("not accepted", r.error);
    }

    @Test
    public void httpErrorsMapToOutcomes() {
        assertEquals(PcSleep.Outcome.BUSY, sleepError(409).outcome);
        assertEquals(PcSleep.Outcome.BUSY, sleepError(503).outcome);
        assertEquals(PcSleep.Outcome.NOT_ALLOWED, sleepError(401).outcome);
        assertEquals(PcSleep.Outcome.NOT_ALLOWED, sleepError(403).outcome);
        assertEquals(PcSleep.Outcome.UNSUPPORTED, sleepError(501).outcome);
        PcSleep.Result other = sleepError(500);
        assertEquals(PcSleep.Outcome.FAILED, other.outcome);
        assertEquals(new HostHttpResponseException(500, "Internal").getMessage(), other.error);
    }

    @Test
    public void discoveryErrorsFailWithTheirMessage() {
        FakeHost host = new FakeHost(READY);
        host.discoveryError = new IOException("unreachable");
        PcSleep.Result r = PcSleep.run(host, false, true);
        assertEquals(PcSleep.Outcome.FAILED, r.outcome);
        assertEquals("unreachable", r.error);
    }

    @Test
    public void rubylightsXmlStatus202IsAccepted() {
        // Rubylight's accepted answer carries status_code="202" in the XML root, which the XML
        // reader raises as an error
        PcSleep.Result r = sleepError(202);
        assertEquals(PcSleep.Outcome.ACCEPTED, r.outcome);
        assertNull(r.error);
    }

    @Test
    public void a202DuringDiscoveryIsStillAFailure() {
        FakeHost host = new FakeHost(READY);
        host.discoveryError = new HostHttpResponseException(202, "Accepted");
        assertEquals(PcSleep.Outcome.FAILED, PcSleep.run(host, false, false).outcome);
    }

    private static PcSleep.Result sleepError(int code) {
        FakeHost host = new FakeHost(READY);
        host.sleepError = new HostHttpResponseException(code, "Internal");
        return PcSleep.run(host, false, false);
    }
}
