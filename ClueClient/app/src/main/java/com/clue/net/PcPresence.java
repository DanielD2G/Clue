package com.clue.net;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * When the PC polling (ComputerManagerService) takes a saved PC as online or offline.
 *
 * Upstream waited for four failed polls in a row, each with the long timeouts and 1.5 s apart, so a
 * PC that went to sleep kept showing online for 25 to 55 s. Here the first failure is confirmed at
 * once, with the short timeouts, and two failures in a row make the PC offline: about two connect
 * timeouts (6 to 8 s).
 *
 * A PC that accepted Sleep, Shut down or Hibernate still answers for a few seconds on its way down.
 * {@link Departures} keeps it offline from that moment for every screen that listens to the
 * service, until a poll fails (it is gone), a wake is sent, or {@link #LEAVING_MS} passes.
 *
 * Plain Java, no Android types, so the rules can be unit tested.
 */
public final class PcPresence {
    public static final long POLL_PERIOD_MS = 1500;
    public static final long LEAVING_MS = 60_000;
    public static final long NOT_LEAVING = 0;
    static final int FAILED_POLLS_TO_OFFLINE = 2;

    private PcPresence() {
    }

    /** Whether {@code failures} failed polls in a row make a PC shown online offline. */
    public static boolean offlineAfter(int failures) {
        return failures >= FAILED_POLLS_TO_OFFLINE;
    }

    /**
     * Whether {@code failures} failed polls in a row make the PC offline. Only a PC shown online
     * waits for the confirming poll, so a lost packet doesn't flip it; one not shown online (its
     * state unknown since the app opened or the network changed, or already offline) is offline at
     * the first failure. Opening the app with the PC asleep then shows it asleep after one poll
     * timeout (3 s) instead of two.
     */
    public static boolean offlineAfter(int failures, boolean shownOnline) {
        return shownOnline ? offlineAfter(failures) : failures >= 1;
    }

    /** The wait before the next poll, after {@code failures} failed polls in a row. */
    public static long delayAfterPoll(int failures) {
        return failures > 0 && !offlineAfter(failures) ? 0 : POLL_PERIOD_MS;
    }

    /**
     * Whether a poll of this address gets the long timeouts: only the PC's active address while it
     * is online, and only until a poll of it fails.
     */
    public static boolean likelyOnline(boolean online, boolean activeAddress, int failures) {
        return online && activeAddress && failures == 0;
    }

    /** Until when (monotonic ms) a PC that accepted a power action at {@code nowMs} is held offline. */
    public static long leavingUntil(long nowMs) {
        return nowMs + LEAVING_MS;
    }

    public static boolean isLeaving(long nowMs, long leavingUntilMs) {
        return leavingUntilMs != NOT_LEAVING && nowMs < leavingUntilMs;
    }

    /** The PCs on their way to sleep or off, by UUID. Thread-safe. */
    public static final class Departures {
        private final Map<String, Long> until = new HashMap<>();

        /** The PC accepted Sleep, Shut down or Hibernate. */
        public synchronized void leaving(String uuid, long nowMs) {
            until.put(key(uuid), leavingUntil(nowMs));
        }

        /** A poll failed: the PC is gone, so its next answer is the PC back. */
        public synchronized void unreachable(String uuid) {
            until.remove(key(uuid));
        }

        /** A wake was sent, or the PC's state was reset. */
        public synchronized void clear(String uuid) {
            until.remove(key(uuid));
        }

        /** Whether an answer from this PC is ignored and the PC kept offline. */
        public synchronized boolean holdOffline(String uuid, long nowMs) {
            String k = key(uuid);
            Long u = until.get(k);
            if (u == null) {
                return false;
            }
            if (!isLeaving(nowMs, u)) {
                until.remove(k);
                return false;
            }
            return true;
        }

        private static String key(String uuid) {
            return uuid == null ? "" : uuid.toLowerCase(Locale.ROOT);
        }
    }
}
