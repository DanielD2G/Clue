package com.clue.ui;

import android.app.Activity;
import android.widget.TextView;

import com.clue.net.HostExtensions;
import com.clue.net.LinkNotice;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * The overlays drawn over the stream: the frame meter ({@link FrameMeterHud}) and the notification
 * line at the top. The line shows the host's link notice first, then the connection-quality
 * warning; "disable warnings" leaves it untouched. Picture-in-picture hides both overlays, and
 * leaving it brings each back in the state it had.
 *
 * <p>UI thread, except {@link #hud()}, which the decoder thread reads to pass its numbers.
 */
public final class StreamOverlays {
    private final Activity activity;
    private final PreferenceConfiguration prefs;
    private final HostExtensions hostExtensions;
    private final TextView notificationView;
    private final FrameMeterHud hud;
    private final NotificationLine line = new NotificationLine();
    private String connectionWarning;

    public StreamOverlays(Activity activity, PreferenceConfiguration prefs, HostExtensions hostExtensions) {
        this.activity = activity;
        this.prefs = prefs;
        this.hostExtensions = hostExtensions;
        notificationView = activity.findViewById(R.id.notificationOverlay);
        // The frame meter, in the corner picked in the quick menu
        hud = new FrameMeterHud(activity, activity.findViewById(R.id.frameMeter), prefs);
    }

    public FrameMeterHud hud() {
        return hud;
    }

    /** Shows or hides the frame meter for its level, or hides it while the overlays are hidden. */
    public void applyMeter() {
        hud.apply(line.hidden());
    }

    /** Sets the frame meter level (FrameMeterHud.OFF, COMPACT or FULL) and shows it. */
    public void setMeterLevel(int level) {
        hud.setLevel(level);
        applyMeter();
    }

    /** Hides both overlays (entering picture-in-picture) or restores them (leaving it). */
    public void setHidden(boolean hidden) {
        int visibility = line.setHidden(hidden);
        applyMeter();
        notificationView.setVisibility(visibility);
    }

    /** A connection status from the stream (MoonBridge.CONN_STATUS_*). */
    public void onConnectionStatus(int connectionStatus) {
        if (prefs.disableWarnings) {
            return;
        }
        switch (NotificationLine.warningFor(connectionStatus, prefs.bitrate)) {
            case NotificationLine.SLOW:
                connectionWarning = activity.getString(R.string.slow_connection_msg);
                break;
            case NotificationLine.POOR:
                connectionWarning = activity.getString(R.string.poor_connection_msg);
                break;
            case NotificationLine.NONE:
                connectionWarning = null;
                break;
            default:
                break;
        }
        refreshNotification();
    }

    /** Shows the notification line for the current link notice and connection warning. */
    public void refreshNotification() {
        if (prefs.disableWarnings || notificationView == null) {
            return;
        }
        String noticeText = null;
        LinkNotice notice = hostExtensions.shownNotice();
        if (notice != null) {
            String mbps = notice.currentMbps(activity.getResources().getConfiguration().locale);
            noticeText = activity.getString(notice.state == LinkNotice.STATE_FLOOR
                    ? R.string.clue_link_notice_floor : R.string.clue_link_notice_limited, mbps);
        }
        String text = NotificationLine.text(noticeText, connectionWarning);
        if (text != null) {
            notificationView.setText(text);
        }
        int visibility = line.onText(text);
        if (visibility != NotificationLine.UNCHANGED) {
            notificationView.setVisibility(visibility);
        }
    }
}
