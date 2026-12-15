package com.clue.net;

import com.clue.input.HostKeyboard;
import com.clue.input.TextInputNotice;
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
 *   <li>Text field notices (0x553B): asked for when the host lists them and the user turned on
 *   "Open the keyboard for PC text fields"; {@link HostKeyboard} opens and closes the keyboard.</li>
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
         * The keyboard that follows the PC's text fields, or null when the user did not turn it on
         * (or this Android cannot). With null, Clue never asks the host for text field notices.
         */
        default HostKeyboard hostKeyboard() {
            return null;
        }
    }

    private final Host host;
    private volatile HostCapabilities caps = HostCapabilities.NONE;
    private final LinkNotice.Tracker notices = new LinkNotice.Tracker();
    private volatile boolean textInputAsked;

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
        HostKeyboard keyboard = host.hostKeyboard();
        textInputAsked = keyboard != null && caps.textInput();
        if (textInputAsked) {
            host.runOnUiThread(keyboard::reset);
            int err = host.sendControlMessage(HostCapabilities.TEXT_INPUT,
                    TextInputNotice.encodeRequest(true, caps.textInputElementIds()));
            LimeLog.info("Text field notice request sent: " + err);
        }
        host.setFecReports(caps.fecReports());
        host.setPhaseLockReports(caps.phaseLock() && phaseLockWanted);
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
        } else if (messageType == HostCapabilities.TEXT_INPUT && textInputAsked) {
            // No copy and no allocation: the keyboard reads the notice here and wakes the UI thread
            HostKeyboard keyboard = host.hostKeyboard();
            if (keyboard != null) {
                keyboard.onNotice(payload);
            }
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
