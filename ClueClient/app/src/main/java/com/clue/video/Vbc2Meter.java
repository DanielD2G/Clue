package com.clue.video;

import com.clue.trace.FrameTrace;
import com.limelight.binding.video.PerfOverlayListener;

/**
 * One producer on the front-buffer thread. Count completed draws, including the GL fence,
 * independently of arrival rate. No vsync callbacks exist for this single-buffer path.
 */
final class Vbc2Meter {
    private final PerfOverlayListener listener;
    private long startNs;
    private int intervals;
    private long decodeNs, hostTenthsMs;
    private int hostSamples;
    private long lastLost;

    Vbc2Meter(PerfOverlayListener listener) {
        this.listener = listener;
    }

    // The record and these fields change slots together under the existing handoff lock.
    static final class Frame {
        int number;
        long receiveUs, completeUs, captureUs, lost;
        int hostTenthsMs;

        void set(int number, long receiveUs, long completeUs, long captureUs, int hostTenthsMs, long lost) {
            this.number = number;
            this.receiveUs = receiveUs;
            this.completeUs = completeUs;
            this.captureUs = captureUs;
            this.hostTenthsMs = hostTenthsMs;
            this.lost = lost;
        }
    }

    void presented(FrameTrace trace, Frame frame, long inNs, long decodedNs, long presentedNs) {
        if (trace != null) {
            long pts = inNs / 1000L;
            trace.onReceived(frame.number, frame.receiveUs, frame.completeUs, frame.hostTenthsMs, frame.captureUs);
            trace.onDecodeInput(frame.number, pts, inNs);
            trace.onDecodeOutput(pts, decodedNs);
            trace.onRelease(pts, decodedNs, 0);
            trace.onPresented(pts, presentedNs);
        }
        if (startNs == 0) {
            startNs = presentedNs;
            lastLost = frame.lost;
            listener.onPerfNumbers(0, 0, (decodedNs - inNs) / 1e6f, frame.hostTenthsMs / 10f,
                    PerfOverlayListener.FORMAT_VBC2);
            return;
        }
        intervals++;
        decodeNs += decodedNs - inNs;
        if (frame.hostTenthsMs > 0) {
            hostTenthsMs += frame.hostTenthsMs;
            hostSamples++;
        }
        long elapsed = presentedNs - startNs;
        if (elapsed < 1_000_000_000L) return;
        long lost = frame.lost - lastLost;
        listener.onPerfNumbers(100f * lost / (intervals + lost), intervals * 1e9f / elapsed,
                decodeNs / (intervals * 1e6f), hostSamples == 0 ? 0 : hostTenthsMs / (10f * hostSamples),
                PerfOverlayListener.FORMAT_VBC2);
        startNs = presentedNs;
        lastLost = frame.lost;
        intervals = hostSamples = 0;
        decodeNs = hostTenthsMs = 0;
    }
}
