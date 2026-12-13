package com.clue.ui;

import android.app.Activity;
import android.preference.PreferenceManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * The frame meter of one stream: its level (off, compact, full), the corner it sits in and the
 * numbers it shows. The level lives in {@link PreferenceConfiguration#enablePerfOverlay} plus the
 * full flag here, because the decoder renderer reads that field to decide whether to gather stats.
 * The corner is kept in the default shared preferences under {@link #POSITION_PREF}.
 *
 * <p>UI thread, except {@link #onDecoderNumbers}, which the decoder thread calls once a second.
 */
public final class FrameMeterHud {
    /** Meter levels, as the quick menu lists them. */
    public static final int OFF = 0, COMPACT = 1, FULL = 2;
    static final String POSITION_PREF = "clue_meter_position";

    private final Activity activity;
    private final FrameMeterView meter;
    private final PreferenceConfiguration prefs;
    private boolean full;
    private volatile int videoFormat = -1;
    private boolean reportedVbc2;

    public FrameMeterHud(Activity activity, FrameMeterView meter, PreferenceConfiguration prefs) {
        this.activity = activity;
        this.meter = meter;
        this.prefs = prefs;
        meter.setStreamInfo(prefs.width, prefs.height, prefs.fps, null);
        applyPosition();
    }

    /** The level after {@code level} in the cycle compact, full, off. */
    public static int next(int level) {
        return level == COMPACT ? FULL : level == FULL ? OFF : COMPACT;
    }

    public int level() {
        return !prefs.enablePerfOverlay ? OFF : full ? FULL : COMPACT;
    }

    /** Records the level; {@link #apply} shows it. */
    public void setLevel(int level) {
        prefs.enablePerfOverlay = level > OFF;
        full = level == FULL;
    }

    /** Shows the meter in its current style, or hides it when off or while overlays are hidden. */
    public void apply(boolean hidingOverlays) {
        meter.setStyle(full ? FrameMeterView.FULL : FrameMeterView.COMPACT);
        if (prefs.enablePerfOverlay && !hidingOverlays) {
            meter.show();
        } else {
            meter.hide();
        }
    }

    public void setHdr(boolean enabled) {
        meter.setHdr(enabled);
    }

    /** Decoder thread, once a second: the meter's numbers, and the codec when it changes. */
    public void onDecoderNumbers(float lossPct, float fps, float decodeMs, float hostLatencyMs,
                                 int videoFormat) {
        meter.setDecoderNumbers(lossPct, fps, decodeMs, hostLatencyMs);
        if (!reportedVbc2 && videoFormat == com.limelight.binding.video.PerfOverlayListener.FORMAT_VBC2 && fps > 0) {
            reportedVbc2 = true;
            activity.runOnUiThread(() -> android.util.Log.i("ClueVBC2",
                    "Frame meter: " + fps + " fps, decode " + decodeMs + " ms, host " + hostLatencyMs + " ms"));
        }
        if (videoFormat != this.videoFormat) {
            this.videoFormat = videoFormat;
            final String codec = codecLabel(videoFormat);
            activity.runOnUiThread(() -> meter.setCodec(codec));
        }
    }

    /** The codec of the stream for the quick menu header, or null before the first numbers. */
    public String codecLabel() {
        int format = videoFormat;
        return format >= 0 ? codecLabel(format) : null;
    }

    /** The corner: FrameMeterView.TOP_LEFT, TOP_RIGHT or BOTTOM_LEFT. */
    public int position() {
        return PreferenceManager.getDefaultSharedPreferences(activity).getInt(POSITION_PREF,
                FrameMeterView.TOP_LEFT);
    }

    public void setPosition(int position) {
        PreferenceManager.getDefaultSharedPreferences(activity).edit().putInt(POSITION_PREF, position).apply();
        applyPosition();
    }

    // The glass sits 16dp from the screen edges; the view is larger by the reach of its shadow.
    // The corners are physical screen corners, so they do not flip in right-to-left locales.
    @android.annotation.SuppressLint("RtlHardcoded")
    private void applyPosition() {
        View box = (View) meter.getParent();
        if (!(box.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        int position = position();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
        int edge = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        lp.gravity = (position == FrameMeterView.TOP_RIGHT ? Gravity.RIGHT : Gravity.LEFT)
                | (position == FrameMeterView.BOTTOM_LEFT ? Gravity.BOTTOM : Gravity.TOP);
        lp.leftMargin = edge - meter.shadowPadLeft();
        lp.rightMargin = edge - meter.shadowPadLeft();
        lp.topMargin = edge - meter.shadowPadTop();
        lp.bottomMargin = edge - meter.shadowPadBottom();
        box.setLayoutParams(lp);
        meter.setCorner(position);
    }

    /** The short codec name the meter and the quick menu show, such as "HEVC 10". */
    static String codecLabel(int videoFormat) {
        if (videoFormat == com.limelight.binding.video.PerfOverlayListener.FORMAT_VBC2) return "VBC2";
        boolean tenBit = (videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0;
        if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
            return "H.264";
        } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
            return tenBit ? "HEVC 10" : "HEVC";
        } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
            return tenBit ? "AV1 10" : "AV1";
        }
        return "—";
    }
}
