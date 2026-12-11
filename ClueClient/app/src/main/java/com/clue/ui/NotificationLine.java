package com.clue.ui;

import android.view.View;

import com.limelight.nvstream.jni.MoonBridge;

/**
 * The decisions behind the stream's notification line, kept free of views so they can be unit
 * tested: which connection warning a status asks for, which text wins, and which visibility to
 * apply while picture-in-picture hides the overlays. {@link StreamOverlays} applies them.
 */
final class NotificationLine {
    /** Connection warnings: keep the current one, none, slow connection or poor connection. */
    static final int KEEP = -1, NONE = 0, SLOW = 1, POOR = 2;
    /** Returned instead of a visibility when the view must be left as it is. */
    static final int UNCHANGED = -1;

    private int requested = View.GONE;
    private boolean hidden;

    /**
     * The warning a connection status asks for: on a poor link, SLOW above 5000 kbps and POOR at
     * or below it; NONE once the link is okay; KEEP for any other status.
     */
    static int warningFor(int connectionStatus, int bitrateKbps) {
        if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
            return bitrateKbps > 5000 ? SLOW : POOR;
        } else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
            return NONE;
        }
        return KEEP;
    }

    /** The line's text: the host's link notice first, then the connection warning, else null. */
    static String text(String noticeText, String warning) {
        return noticeText != null ? noticeText : warning;
    }

    /**
     * Records the line's new text (null for none). Returns the visibility to apply now, or
     * {@link #UNCHANGED} while the overlays are hidden.
     */
    int onText(String text) {
        requested = text != null ? View.VISIBLE : View.GONE;
        return hidden ? UNCHANGED : requested;
    }

    /** Hides or restores the line. Returns the visibility to apply: GONE, or the one it had. */
    int setHidden(boolean hidden) {
        this.hidden = hidden;
        return hidden ? View.GONE : requested;
    }

    boolean hidden() {
        return hidden;
    }
}
