package com.limelight.binding.video;

public interface PerfOverlayListener {
    // Display only. Never pass this marker as a codec bit to Moonlight.
    int FORMAT_VBC2 = 1 << 16;

    // CLUE: upstream's onPerfUpdate(String) handed over the performance overlay text, which Clue's
    // frame meter replaced. The meter gets these numbers once a second from the decoder thread.
    // Primitives only, so the decoder allocates nothing for the meter.
    default void onPerfNumbers(float lossPct, float fps, float decodeMs, float hostLatencyMs,
                               int videoFormat) {
    }
}
