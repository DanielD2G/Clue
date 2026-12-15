package com.clue.audio;

import android.content.Context;

import com.clue.net.HostCapabilities;
import com.limelight.LimeLog;

/**
 * The microphone for one Game activity: whether to ask the host for the stream, when to capture,
 * and the mute state of the game menu, which lasts across reconnects. Game calls
 * {@link #onStreamStarted} from connectionStarted and {@link #onStreamStopping} before it stops the
 * connection; the menu reads {@link #active} and changes {@link #setMuted}.
 */
public final class MicrophoneSession {
    private final Context context;
    private final boolean settingOn;
    private final int audioSource;
    private Microphone microphone; // guarded by this
    private boolean muted;         // guarded by this

    /**
     * @param settingOn   the user turned the microphone setting on
     * @param audioSource the Android audio source (MicrophonePolicy.audioSource)
     */
    public MicrophoneSession(Context context, boolean settingOn, int audioSource) {
        this.context = context.getApplicationContext();
        this.settingOn = settingOn;
        this.audioSource = audioSource;
    }

    /** Whether the next connection asks the host for the microphone stream. */
    public boolean requestStream() {
        boolean permitted = settingOn && Microphone.permitted(context);
        if (settingOn && !permitted) {
            LimeLog.warning("Microphone: the setting is on but Android's permission is not granted");
        }
        return MicrophonePolicy.requestStream(settingOn, permitted);
    }

    /** Any thread, once the connection is up: starts capturing when the host took the stream. */
    public synchronized void onStreamStarted(HostCapabilities caps) {
        if (microphone != null || !MicrophonePolicy.capture(settingOn, Microphone.permitted(context), caps.microphone())) {
            return;
        }
        microphone = new Microphone(audioSource);
        microphone.setMuted(muted);
        microphone.start();
    }

    /** Any thread but the UI's if it can help it: stops capturing and closes the native stream. */
    public synchronized void onStreamStopping() {
        if (microphone != null) {
            microphone.stop();
            microphone = null;
        }
    }

    /** Whether the microphone is being sent (or muted) in this stream. */
    public synchronized boolean active() {
        return microphone != null;
    }

    public synchronized boolean muted() {
        return muted;
    }

    public synchronized void setMuted(boolean value) {
        muted = value;
        if (microphone != null) {
            microphone.setMuted(value);
        }
    }
}
