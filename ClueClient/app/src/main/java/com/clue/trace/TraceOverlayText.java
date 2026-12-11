package com.clue.trace;

import java.util.Arrays;
import java.util.Locale;

/**
 * The lines Clue's own trace adds to the detailed stats card: latency per stage, cadence, audio
 * and input timing over the newest 2 s at 120 fps.
 *
 * The decoder renderer calls {@link #append} once a second, after the frame of that second is
 * queued, and only while the detailed card is visible. It runs on the submit thread.
 */
public final class TraceOverlayText {
    private final TraceStats stats = new TraceStats(240);
    private final long[] wireScratch = new long[1024];

    /**
     * Appends the trace lines, each starting with a newline.
     *
     * @param refreshRate the stream's frame rate, which sets the expected frame interval
     * @return false, with nothing appended, when no trace session is running
     */
    public boolean append(StringBuilder sb, int refreshRate) {
        TraceSession session = TraceSession.current();
        if (session == null) {
            return false;
        }
        stats.compute(session.frames(), session.input(),
                1_000_000_000L / Math.max(1, refreshRate));
        sb.append(String.format(Locale.US,
                "\nClue net+assembly %.1f/%.1f · decode %.1f/%.1f · to screen %.1f/%.1f ms (p50/p99)",
                stats.netP50(), stats.netP99(),
                stats.decodeP50(), stats.decodeP99(),
                stats.toPresentP50(), stats.toPresentP99()));
        sb.append(String.format(Locale.US,
                "\nRepeated %.1f%% · not presented %.1f%% · audio dropped %d",
                stats.repeatedPct(), stats.unpresentedPct(),
                session.counters().audioPacketsDropped.get()));
        long audioUs = session.counters().audioOutputLatencyUs();
        if (audioUs >= 0) {
            sb.append(String.format(Locale.US, " · audio %.1f ms, %d dropouts",
                    audioUs / 1000.0, session.counters().audioUnderruns.get()));
        }
        sb.append(String.format(Locale.US,
                "\nInput→send %.2f/%.2f ms (p50/p99)",
                stats.inputSendP50(), stats.inputSendP99()));
        session.drainInputWire();
        int wireN = session.recentInputWireNs(0, wireScratch);
        if (wireN > 0) {
            Arrays.sort(wireScratch, 0, wireN);
            sb.append(String.format(Locale.US,
                    "\nQueued→air %.2f/%.2f ms (p50/p99, %d packets)",
                    wireScratch[wireN / 2] / 1e6,
                    wireScratch[Math.min(wireN - 1, (int) (wireN * 0.99))] / 1e6, wireN));
        }
        return true;
    }
}
