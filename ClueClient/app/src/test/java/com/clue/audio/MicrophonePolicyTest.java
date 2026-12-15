package com.clue.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.MediaRecorder;

import org.junit.Test;

public class MicrophonePolicyTest {

    @Test
    public void offByDefaultNothingIsRequested() {
        // Setting off: no SETUP streamid=mic, whatever the permission
        assertFalse(MicrophonePolicy.requestStream(false, false));
        assertFalse(MicrophonePolicy.requestStream(false, true));
        // Setting on but the permission revoked since: still nothing
        assertFalse(MicrophonePolicy.requestStream(true, false));
        assertTrue(MicrophonePolicy.requestStream(true, true));
    }

    @Test
    public void capturesOnlyWhenTheHostTookTheStream() {
        assertFalse(MicrophonePolicy.capture(true, true, false));
        assertFalse(MicrophonePolicy.capture(false, true, true));
        assertFalse(MicrophonePolicy.capture(true, false, true));
        assertTrue(MicrophonePolicy.capture(true, true, true));
    }

    @Test
    public void turningOnWaitsForThePermission() {
        assertFalse(MicrophonePolicy.settingChangeAllowed(true, false));
        assertTrue(MicrophonePolicy.settingChangeAllowed(true, true));
        // Turning it off never needs anything
        assertTrue(MicrophonePolicy.settingChangeAllowed(false, false));
        assertTrue(MicrophonePolicy.settingChangeAllowed(false, true));
    }

    @Test
    public void plainMicSourceUnlessTheKnobAsksForVoice() {
        assertEquals(MediaRecorder.AudioSource.MIC, MicrophonePolicy.audioSource(null));
        assertEquals(MediaRecorder.AudioSource.MIC, MicrophonePolicy.audioSource("mic"));
        assertEquals(MediaRecorder.AudioSource.MIC, MicrophonePolicy.audioSource("unknown"));
        assertEquals(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MicrophonePolicy.audioSource("voice"));
        assertTrue(MicrophonePolicy.isSource("mic"));
        assertTrue(MicrophonePolicy.isSource("voice"));
        assertFalse(MicrophonePolicy.isSource(null));
        assertFalse(MicrophonePolicy.isSource("camcorder"));
    }

    @Test
    public void framesFollowTheHostsFormat() {
        // 10 ms of 48 kHz mono 16-bit PCM
        assertEquals(480, MicrophonePolicy.FRAME_SAMPLES);
        assertEquals(960, MicrophonePolicy.FRAME_BYTES);
        // 24 to 64 kb/s suits speech
        assertTrue(MicrophonePolicy.BITRATE >= 24000 && MicrophonePolicy.BITRATE <= 64000);
        assertTrue(MicrophonePolicy.LOSS_PERCENT > 0);
    }
}
