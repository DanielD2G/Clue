/*
 * Translated from Rubylight's Nightjar client, client/protocol/policy/src/hosts/power.rs
 * (UpdateTracker, update_target, UPDATE_WAIT_MS, UPDATE_MAX_WAIT_MS, UPDATE_POLL_MS) and
 * app/src/main/java/com/limelight/computers/HostUpdateFlow.java (the outcomes),
 * https://github.com/RamazanKara/Rubylight
 * Copyright (C) RamazanKara and the Rubylight contributors. Licensed under GPL-3.0.
 * Modified for Clue: translated from Rust to Java and folded into one blocking loop; the host
 * being back is read from GET /update alone (no /serverinfo poll); it refuses to run while the
 * debug simulation is on.
 */
package com.clue.net;

import java.io.IOException;

/**
 * Installs the host's pending update ({@code POST /api/native/v1/update/install}) and follows it
 * ({@code GET /update} every {@link #POLL_MS}) until the host is back on the new version, fails,
 * comes back on the old one, or runs out of time: {@link #WAIT_MS} of active waiting, and
 * {@link #MAX_WAIT_MS} in all including time spent waiting for another device's stream. Blocking:
 * run it on a worker thread. Each outcome is reported once and ends the run.
 */
public final class HostUpdateFollower {
    public static final long POLL_MS = 5_000L;
    public static final long WAIT_MS = 15L * 60_000L;
    public static final long MAX_WAIT_MS = 3L * 60L * 60_000L;

    /** An HTTP answer: status and raw body. */
    public static final class Answer {
        public final int code;
        public final String body;

        public Answer(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    /** The host, behind an interface so the loop runs in JVM tests. */
    public interface Host {
        /** POST /update/install with an empty body. Throws when the host could not be asked. */
        Answer install() throws IOException;

        /** GET /update's body, or null when the host does not answer it. */
        String update();
    }

    /** Waits; false when the wait was cancelled, which ends the run silently. */
    public interface Sleeper {
        boolean sleep(long ms);
    }

    /** The outcomes, on the follower's thread. */
    public interface Ui {
        /** The host took the request and installs {@code version}. */
        void started(String version);

        /** The install waits for another device's stream: the host's words, once per reason. */
        void waiting(String reason);

        /** The host is back on {@code version}. */
        void back(String version);

        /** The host did not come back with {@code version} in time. */
        void timedOut(String version);

        /** The host's 202 offered no version to install. */
        void nothingToInstall();

        /** The host's updater failed: its words, or null. */
        void updateFailed(String error);

        /** The host came back on {@code version}, not the new one: setup gave up (its error, or null). */
        void cameBackOn(String version, String error);

        /** The host refused (403/409): its words, or null when it gave none; {@code code} as sent. */
        void refused(String message, String code);

        /** The host could not be asked, or its answer was not one. */
        void failed();
    }

    private final Host host;
    private final Ui ui;
    private final Sleeper sleeper;
    private final boolean simulated;

    public HostUpdateFollower(Host host, Ui ui, Sleeper sleeper) {
        this(host, ui, sleeper, HostUpdateSimulation.active());
    }

    HostUpdateFollower(Host host, Ui ui, Sleeper sleeper, boolean simulated) {
        this.host = host;
        this.ui = ui;
        this.sleeper = sleeper;
        this.simulated = simulated;
    }

    /** Asks the host to install and follows it. Never asks anything while the simulation is on. */
    public void run() {
        if (simulated) {
            ui.refused(null, "simulated");
            return;
        }
        Answer answer;
        try {
            answer = host.install();
        } catch (IOException | RuntimeException e) {
            ui.failed();
            return;
        }
        if (answer == null) {
            ui.failed();
            return;
        }
        if (answer.code == 403 || answer.code == 409) {
            ui.refused(HostUpdate.errorMessage(answer.body), HostUpdate.errorCode(answer.body));
            return;
        }
        if (answer.code < 200 || answer.code >= 300) {
            ui.failed();
            return;
        }
        HostUpdate accepted = HostUpdate.parse(answer.body);
        if (accepted == null) {
            ui.failed();
            return;
        }
        String target = accepted.offered();
        if (target == null) {
            ui.nothingToInstall();
            return;
        }
        ui.started(target);
        follow(target);
    }

    private void follow(String target) {
        long pollsLimit = WAIT_MS / POLL_MS;
        long maxPolls = MAX_WAIT_MS / POLL_MS;
        long total = 0;
        long counted = 0;
        boolean gone = false;
        String waiting = null;
        while (true) {
            if (counted >= pollsLimit || total >= maxPolls) {
                ui.timedOut(target);
                return;
            }
            if (!sleeper.sleep(POLL_MS)) {
                return;
            }
            total++;
            HostUpdate now = HostUpdate.parse(host.update());
            if (now == null) {
                // Gone: restarting to install, or not reachable
                gone = true;
                counted++;
                continue;
            }
            if (HostUpdate.arrived(now.currentVersion, target)) {
                ui.back(target);
                return;
            }
            if (now.failed()) {
                ui.updateFailed(now.error);
                return;
            }
            if (gone && now.gaveUp(target)) {
                ui.cameBackOn(now.currentVersion, now.error);
                return;
            }
            String newlyWaiting = null;
            if (!equal(now.waitingFor, waiting)) {
                waiting = now.waitingFor;
                newlyWaiting = waiting;
            }
            if (waiting == null) {
                counted++;
            }
            if (newlyWaiting != null) {
                ui.waiting(newlyWaiting);
            }
        }
    }

    private static boolean equal(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
