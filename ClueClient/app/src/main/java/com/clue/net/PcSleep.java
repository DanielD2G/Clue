package com.clue.net;

import com.limelight.nvstream.http.HostHttpResponseException;

/**
 * The "put PC to sleep" request (power-actions v1), apart from the network and the UI: discovery,
 * an optional wait while the host is busy, then one sleep request. {@code PcPower} runs it on a
 * worker thread and turns the {@link Result} into a toast.
 */
public final class PcSleep {
    /** The host connection. Calls run on the worker thread and may block. */
    public interface Host {
        /** Quits the app the host retains for Resume. */
        void quitApp() throws Exception;

        /** GET /power-actions/v1; null when the host has no power actions. */
        PowerActions powerActions() throws Exception;

        /** POST /power-actions/v1/sleep; true when the host accepted (not when it slept). */
        boolean requestSleep(String token) throws Exception;

        void pause(long ms) throws InterruptedException;
    }

    public enum Outcome { ACCEPTED, NOT_ALLOWED, BUSY, UNSUPPORTED, FAILED }

    public static final class Result {
        public final Outcome outcome;
        /** Why it failed, for {@link Outcome#FAILED}; null otherwise. */
        public final String error;

        Result(Outcome outcome, String error) {
            this.outcome = outcome;
            this.error = error;
        }
    }

    /** Discovery polls while the host is busy, at most this many times after the first. */
    static final int BUSY_POLLS = 10;
    static final long BUSY_POLL_MS = 500;

    private PcSleep() {
    }

    // Rubylight answers an accepted request with status_code="202" in the XML root (HTTP 202,
    // SleepAccepted=1). The XML reader treats any root status but 200 as an error, so that 202 comes
    // back as an exception: it means accepted, not failed.
    private static boolean requestSleep(Host host, String token) throws Exception {
        try {
            return host.requestSleep(token);
        } catch (HostHttpResponseException e) {
            if (e.getErrorCode() == 202) {
                return true;
            }
            throw e;
        }
    }

    /**
     * @param quitRunningApp quit the retained app first: the host refuses to sleep while an app
     *                       is retained for Resume
     * @param waitWhileBusy  repeat discovery (never the sleep request) while the host is still
     *                       tearing a session down, up to {@link #BUSY_POLLS} times
     */
    public static Result run(Host host, boolean quitRunningApp, boolean waitWhileBusy) {
        try {
            if (quitRunningApp) {
                host.quitApp();
            }
            PowerActions actions = host.powerActions();
            if (waitWhileBusy) {
                for (int i = 0; i < BUSY_POLLS && actions != null && actions.permitted() && !actions.available; i++) {
                    host.pause(BUSY_POLL_MS);
                    actions = host.powerActions();
                }
            }
            if (actions == null || !actions.permitted()) {
                return new Result(Outcome.NOT_ALLOWED, null);
            } else if (!actions.available || actions.sleepToken == null) {
                return new Result(Outcome.BUSY, null);
            } else if (requestSleep(host, actions.sleepToken)) {
                // Sent once: the token is single use and a retry needs a new confirmation
                return new Result(Outcome.ACCEPTED, null);
            } else {
                return new Result(Outcome.FAILED, "not accepted");
            }
        } catch (HostHttpResponseException e) {
            switch (e.getErrorCode()) {
                case 409:
                case 503:
                    return new Result(Outcome.BUSY, null);
                case 401:
                case 403:
                    return new Result(Outcome.NOT_ALLOWED, null);
                case 501:
                    return new Result(Outcome.UNSUPPORTED, null);
                default:
                    return new Result(Outcome.FAILED, e.getMessage());
            }
        } catch (Exception e) {
            return new Result(Outcome.FAILED, e.getMessage());
        }
    }
}
