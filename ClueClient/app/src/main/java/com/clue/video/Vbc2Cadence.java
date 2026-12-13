package com.clue.video;

/**
 * The bitstream is fixed at 165. A slower display must not throttle reference
 * decoding. Pace just the GL posts and always use the latest decoded buffer.
 */
final class Vbc2Cadence {
    private volatile long periodNs = 6_060_606L;
    private long nextNs;
    private long drainUntilNs;

    void setDisplayRate(float hz) {
        if (hz >= 24 && hz <= 240) periodNs = Math.round(1e9 / hz);
    }

    long remainingNs(long now) {
        // No ordinary hold when the display keeps up with the stream.
        long due = periodNs <= 6_080_000L ? drainUntilNs : Math.max(nextNs, drainUntilNs);
        return Math.max(0, due - now);
    }

    void posted(long drawStartNs, long postedNs) {
        long period = periodNs;
        // Carry fractional lateness forward, but do not burst after idle time.
        if (drawStartNs - nextNs >= period / 2) nextNs = drawStartNs;
        nextNs += period;
        // A draw that took most of a refresh usually waited for a window
        // buffer. Give the compositor one interval to drain while we keep
        // decoding. Never queue an extra swap just to catch up.
        drainUntilNs = postedNs - drawStartNs >= period * 2 / 3 ? postedNs + period : 0;
    }
}
