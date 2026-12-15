package com.clue.net;

import com.limelight.LimeLog;

/**
 * The Rubylight protocol extensions for one Game activity: what to turn on when a stream starts,
 * what to do with a control message the host sends, and what to turn off when the stream stops.
 * Every extension is gated on the {@link HostCapabilities} of the current stream, so a host that
 * lists nothing (ClueHost, Sunshine, GFE) gets nothing.
 *
 * <ul>
 *   <li>Link notices (0x5538): asked for at stream start; the latest one is kept for the
 *   notification line.</li>
 *   <li>FEC loss reports (0x5539): on when the host takes them.</li>
 *   <li>Frame slack reports (0x5530): on when the host lists them and the user turned them on.
 *   The presenter itself is unchanged.</li>
 *   <li>Display luminance (0x5531): sent once at stream start when the host lists it and the stream
 *   asked for Dolby Vision or HLG.</li>
 * </ul>
 *
 * <p>{@link Host} is the activity: it sends the messages, switches the reports and redraws the
 * notification line. The link notice state is UI thread only; the capabilities are volatile.
 */
public final class HostExtensions {

    /** The Game activity, as the extensions need it. */
    public interface Host {
        /** Any thread: sends a control message reliably; returns the native error code. */
        int sendControlMessage(int messageType, byte[] payload);

        /** Any thread: turns the FEC loss reports on or off. */
        void setFecReports(boolean enabled);

        /** Any thread: turns the frame slack reports on or off. */
        void setPhaseLockReports(boolean enabled);

        /** Any thread: the phase lock evidence for the log, or null when there is none. */
        String phaseLockSummary();

        /** Runs the task on the UI thread. */
        void runOnUiThread(Runnable task);

        /** UI thread: the link notice to show changed. */
        void onNoticeChanged();

        /**
         * Any thread: the display luminance message (0x5531) for this stream, or null when its
         * ANNOUNCE asked for no Dolby Vision or HLG format (com.clue.hdr.DisplayLuminance).
         */
        byte[] displayLuminanceReport();
    }

    private final Host host;
    private volatile HostCapabilities caps = HostCapabilities.NONE;
    private final LinkNotice.Tracker notices = new LinkNotice.Tracker();

    public HostExtensions(Host host) {
        this.host = host;
    }

    /** What the host of the current stream advertised; NONE before the first stream starts. */
    public HostCapabilities capabilities() {
        return caps;
    }

    /**
     * Any thread, when a stream (re)starts: records what the host advertised, forgets the last
     * link notice and turns on each extension the host listed.
     *
     * @param phaseLockWanted the user turned frame slack reports on
     */
    public void onStreamStarted(HostCapabilities caps, boolean phaseLockWanted) {
        this.caps = caps;
        LimeLog.info("Host capabilities: " + caps);
        host.runOnUiThread(() -> {
            notices.reset();
            host.onNoticeChanged();
        });
        if (caps.linkNotices()) {
            int err = host.sendControlMessage(HostCapabilities.LINK_NOTICE, LinkNotice.encodeRequest(true));
            LimeLog.info("Link notice request sent: " + err);
        }
        host.setFecReports(caps.fecReports());
        host.setPhaseLockReports(caps.phaseLock() && phaseLockWanted);
        if (caps.displayLuminance()) {
            byte[] luminance = host.displayLuminanceReport();
            if (luminance != null) {
                int err = host.sendControlMessage(HostCapabilities.DISPLAY_LUMINANCE, luminance);
                LimeLog.info("Display luminance sent: " + err);
            }
        }
    }

    /** Any thread: a control message from the host. Only ids we negotiated are acted on. */
    public void onControlMessage(int messageType, byte[] payload) {
        if (messageType == HostCapabilities.LINK_NOTICE && caps.linkNotices()) {
            final byte[] copy = payload.clone();
            host.runOnUiThread(() -> {
                if (notices.onPayload(copy)) {
                    LimeLog.info("Link notice: " + notices.shown());
                    host.onNoticeChanged();
                }
            });
        }
    }

    /** Any thread, when the stream stops: logs the phase lock evidence and turns its reports off. */
    public void onStreamStopped() {
        String summary = host.phaseLockSummary();
        if (summary != null) {
            LimeLog.info(summary);
        }
        host.setPhaseLockReports(false);
    }

    /** UI thread: the link notice to show, or null when the host is at the requested bitrate. */
    public LinkNotice shownNotice() {
        return notices.shown();
    }
}
