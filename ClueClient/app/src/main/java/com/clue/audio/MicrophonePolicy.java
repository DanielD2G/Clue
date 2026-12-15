package com.clue.audio;

import android.media.MediaRecorder;

/**
 * The microphone's decisions, as plain logic for JVM tests: when to ask the host for the stream,
 * when to capture, which Android audio source to record from, and the encoder's settings. The
 * wire format is docs/microphone.md in RamazanKara/Rubylight.
 */
public final class MicrophonePolicy {
    /** Mono 48 kHz, as the host decodes it. */
    public static final int SAMPLE_RATE = 48000;
    /** 10 ms frames: the shortest the host's documentation suggests for voice, for the least delay. */
    public static final int FRAME_SAMPLES = SAMPLE_RATE / 100;
    public static final int FRAME_BYTES = FRAME_SAMPLES * 2;
    /** Speech needs 24 to 64 kb/s; 32 kb/s with in-band FEC. */
    public static final int BITRATE = 32000;
    /** The loss estimate that makes the encoder carry in-band FEC, as the documentation suggests. */
    public static final int LOSS_PERCENT = 10;

    /** Measurement knob values for the audio source (MeasurementKnobs.MIC_SOURCE). */
    public static final String SOURCE_MIC = "mic";
    public static final String SOURCE_VOICE = "voice";

    private MicrophonePolicy() {
    }

    /**
     * Whether to ask moonlight-common-c to set the microphone stream up for the next connection.
     * Off unless the user turned the setting on and Android granted the permission, so with the
     * setting off nothing in the RTSP exchange changes.
     */
    public static boolean requestStream(boolean settingOn, boolean permissionGranted) {
        return settingOn && permissionGranted;
    }

    /**
     * Whether a change of the setting goes through as is. Turning it on without Android's
     * permission does not: the permission is asked for first, and only then is it turned on.
     */
    public static boolean settingChangeAllowed(boolean turningOn, boolean permissionGranted) {
        return !turningOn || permissionGranted;
    }

    /** Whether to capture once the connection is up: the host also took the stream. */
    public static boolean capture(boolean settingOn, boolean permissionGranted, boolean negotiated) {
        return requestStream(settingOn, permissionGranted) && negotiated;
    }

    /**
     * The Android audio source. The default is the plain MIC source: it does not start the
     * platform's voice-call processing (VOICE_COMMUNICATION engages the HAL's VoIP capture path
     * with echo cancellation, which takes a reference from the playback path and on some devices
     * moves or reprocesses playback), so the game sound keeps its own output untouched. Clue never
     * changes the audio mode or the communication device either. The price is no echo
     * cancellation: with the tablet's speaker, the PC can hear its own game sound. The knob value
     * "voice" picks VOICE_COMMUNICATION for the on-device comparison.
     */
    public static int audioSource(String knob) {
        return SOURCE_VOICE.equals(knob) ?
                MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.MIC;
    }

    /** Whether a knob value names a source. */
    public static boolean isSource(String knob) {
        return SOURCE_MIC.equals(knob) || SOURCE_VOICE.equals(knob);
    }
}
