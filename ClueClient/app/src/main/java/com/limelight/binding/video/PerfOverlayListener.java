package com.limelight.binding.video;

public interface PerfOverlayListener {
    void onPerfUpdate(final String text);

    // CLUE: numbers for the frame meter, once a second from the decoder thread. Primitives only,
    // so the decoder allocates nothing for the meter.
    default void onPerfNumbers(float lossPct, float fps, float decodeMs, float hostLatencyMs,
                               int videoFormat) {
    }

    // CLUE: the detailed text is built (on the decoder thread) only while it is on screen
    default boolean wantsPerfText() {
        return true;
    }
}
