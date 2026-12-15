package com.clue.audio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Process;

import com.limelight.LimeLog;
import com.limelight.nvstream.jni.MoonBridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The tablet's microphone, sent to the PC during a stream on hosts that take it (Rubylight's
 * microphone stream). One capture thread records 10 ms frames with AudioRecord and hands each to
 * native code (clue_mic.c), which encodes it with Opus and moonlight-common-c encrypts and sends
 * it. Nothing here touches the stream's hot paths, and nothing allocates per frame: the PCM goes
 * into one direct buffer the thread reuses.
 *
 * <p>The thread runs one step below the default priority, so it never competes with input,
 * decoding or the audio output (whose AAudio callback thread is real-time anyway). Muting stops the
 * recording, so Android's microphone indicator goes off; nothing is sent while muted, which is how
 * the host's protocol mutes.
 *
 * <p>{@link #start} and {@link #stop} come from Game; {@link #stop} returns only after the thread
 * has closed the native stream, so it must run before the connection stops.
 */
public final class Microphone {
    private static final String TAG = "Microphone: ";

    private final int audioSource;
    private final Object lock = new Object();
    private Thread thread;
    // Guarded by lock
    private boolean running;
    private boolean muted;

    public Microphone(int audioSource) {
        this.audioSource = audioSource;
    }

    /** Whether Android lets Clue record. */
    public static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** Starts capturing; the stream must have been negotiated. Any thread. */
    public synchronized void start() {
        if (thread != null) {
            return;
        }
        synchronized (lock) {
            running = true;
        }
        thread = new Thread(this::run, "Clue microphone");
        thread.start();
    }

    /** Stops capturing and waits until the native stream is closed. Any thread but the capture one. */
    public synchronized void stop() {
        Thread t = thread;
        if (t == null) {
            return;
        }
        synchronized (lock) {
            running = false;
            lock.notifyAll();
        }
        boolean interrupted = false;
        while (t.isAlive()) {
            try {
                t.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        thread = null;
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    public synchronized boolean isRunning() {
        return thread != null;
    }

    public boolean isMuted() {
        synchronized (lock) {
            return muted;
        }
    }

    /** Mutes or unmutes; the recording stops while muted. Any thread. */
    public void setMuted(boolean value) {
        synchronized (lock) {
            muted = value;
            lock.notifyAll();
        }
        LimeLog.info(TAG + (value ? "muted" : "unmuted"));
    }

    // ---------- capture thread ----------

    @SuppressLint("MissingPermission") // Game starts it only with RECORD_AUDIO granted
    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_LESS_FAVORABLE);

        int err = MoonBridge.clueMicOpen(MicrophonePolicy.BITRATE, MicrophonePolicy.LOSS_PERCENT);
        if (err != 0) {
            LimeLog.warning(TAG + "native open failed: " + err);
            return;
        }
        AudioRecord record = null;
        try {
            int minBytes = AudioRecord.getMinBufferSize(MicrophonePolicy.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord.Builder()
                    .setAudioSource(audioSource)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(MicrophonePolicy.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBytes, 4 * MicrophonePolicy.FRAME_BYTES))
                    .build();
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                LimeLog.warning(TAG + "AudioRecord did not initialize");
                return;
            }
            LimeLog.info(TAG + "capturing, source " + audioSource + ", buffer " + minBytes + " bytes minimum");
            capture(record);
        } catch (RuntimeException e) {
            LimeLog.warning(TAG + "capture failed: " + e);
        } finally {
            if (record != null) {
                try {
                    record.stop();
                } catch (IllegalStateException ignored) {
                }
                record.release();
            }
            MoonBridge.clueMicClose();
        }
    }

    private void capture(AudioRecord record) {
        ByteBuffer pcm = ByteBuffer.allocateDirect(MicrophonePolicy.FRAME_BYTES).order(ByteOrder.nativeOrder());
        boolean recording = false;
        int sendErrors = 0;

        for (;;) {
            synchronized (lock) {
                while (running && muted) {
                    if (recording) {
                        record.stop();
                        recording = false;
                    }
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!running) {
                    return;
                }
            }
            if (!recording) {
                // The encoder starts from silence, not from the frame before a pause
                MoonBridge.clueMicResetEncoder();
                record.startRecording();
                recording = true;
            }
            int read = record.read(pcm, MicrophonePolicy.FRAME_BYTES, AudioRecord.READ_BLOCKING);
            if (read < 0) {
                LimeLog.warning(TAG + "read failed: " + read);
                return;
            }
            if (read == MicrophonePolicy.FRAME_BYTES) {
                if (MoonBridge.clueMicEncodeAndSend(pcm, MicrophonePolicy.FRAME_SAMPLES) < 0 && sendErrors++ == 0) {
                    LimeLog.warning(TAG + "a packet was not sent");
                }
            }
        }
    }
}
