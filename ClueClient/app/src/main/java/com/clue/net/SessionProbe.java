package com.clue.net;

/**
 * CLUE: learns, once per stream and well after its first frame, which native session actions the
 * host offers ({@link HostSession#read}), so the game menu can show End session. The request runs
 * on its own low-priority daemon thread after {@link #DELAY_MS}, so it never shares a thread with
 * the stream or delays its setup. Until it answers, and on any host without the native API,
 * nothing extra shows.
 */
public final class SessionProbe {
    /** How long after the stream starts the host is asked. */
    public static final long DELAY_MS = 5_000L;

    private volatile HostSession.Features features = HostSession.Features.NONE;
    private volatile boolean started;

    /** Starts the one request of this stream; later calls (a reconnect) do nothing. */
    public void start(final HostSession.Requester host) {
        if (started || host == null) {
            return;
        }
        started = true;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(DELAY_MS);
            } catch (InterruptedException e) {
                return;
            }
            features = HostSession.read(host).features;
        }, "clue-session-probe");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** The host lists native sessions: End session can be offered. */
    public boolean endSession() {
        return features.session;
    }
}
