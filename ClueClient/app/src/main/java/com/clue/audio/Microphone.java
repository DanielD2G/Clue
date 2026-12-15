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
 * <p>{@link #stop} comes from Game before the connection stops, and waits at most
 * {@link #STOP_WAIT_MS}. It stops the recording first, which wakes a blocked read. If the thread
 * is still stuck in Android after the wait, stop closes the native stream for it: the stream's
 * generation (clue_mic.c) makes any later call from that thread inert, and the thread releases its
 * AudioRecord whenever its read returns.
 */
public final class Microphone {
    private static final String TAG = "Microphone: ";
    /** The longest {@link #stop} waits for the capture thread. */
    static final long STOP_WAIT_MS = 300;

    private final int audioSource;
    private final Object lock = new Object();
    private Thread thread;
    // Guarded by lock
    private boolean running;
    private boolean muted;
    private AudioRecord record;   // while the capture thread has one
    private boolean recording;    // record is started
    // The native stream the capture thread opened, 0 until it has one
    private volatile int generation;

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

    /**
     * Stops capturing. Returns once the native stream is closed, after at most
     * {@link #STOP_WAIT_MS} of waiting for the capture thread. Any thread but the capture one.
     */
    public synchronized void stop() {
        Thread t = thread;
        if (t == null) {
            return;
        }
        thread = null;
        synchronized (lock) {
            running = false;
            lock.notifyAll();
            // Stopping the recording wakes a read blocked in Android
            stopRecordingLocked();
        }
        if (!joinWithin(t, STOP_WAIT_MS)) {
            LimeLog.warning(TAG + "the capture thread did not stop in " + STOP_WAIT_MS +
                    " ms; closing its stream without it");
            int g = generation;
            if (g > 0) {
                MoonBridge.clueMicClose(g);
            }
        }
    }

    /**
     * Waits for {@code t} to end, at most {@code timeoutMs} in all, even across interrupts (which
     * are kept for the caller). Returns whether it ended.
     */
    static boolean joinWithin(Thread t, long timeoutMs) {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        boolean interrupted = false;
        try {
            for (;;) {
                long left = deadline - System.nanoTime();
                if (!t.isAlive()) {
                    return true;
                }
                if (left <= 0) {
                    return false;
                }
                try {
                    t.join(Math.max(1, left / 1_000_000L));
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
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

    private void stopRecordingLocked() {
        if (record != null && recording) {
            try {
                record.stop();
            } catch (IllegalStateException ignored) {
            }
            recording = false;
        }
    }

    // ---------- capture thread ----------

    @SuppressLint("MissingPermission") // Game starts it only with RECORD_AUDIO granted
    private void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_LESS_FAVORABLE);

        int g = MoonBridge.clueMicOpen(MicrophonePolicy.BITRATE, MicrophonePolicy.LOSS_PERCENT);
        if (g <= 0) {
            LimeLog.warning(TAG + "native open failed: " + g);
            return;
        }
        generation = g;
        AudioRecord created = null;
        try {
            int minBytes = AudioRecord.getMinBufferSize(MicrophonePolicy.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            created = new AudioRecord.Builder()
                    .setAudioSource(audioSource)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(MicrophonePolicy.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBytes, 4 * MicrophonePolicy.FRAME_BYTES))
                    .build();
            if (created.getState() != AudioRecord.STATE_INITIALIZED) {
                LimeLog.warning(TAG + "AudioRecord did not initialize");
                return;
            }
            synchronized (lock) {
                if (!running) {
                    return; // stopped while opening
                }
                record = created;
            }
            LimeLog.info(TAG + "capturing, source " + audioSource + ", buffer " + minBytes + " bytes minimum");
            capture(created, g);
        } catch (RuntimeException e) {
            LimeLog.warning(TAG + "capture failed: " + e);
        } finally {
            synchronized (lock) {
                stopRecordingLocked();
                record = null;
            }
            // Only this thread reads from it, so release can't race a read
            if (created != null) {
                created.release();
            }
            // A no-op when stop() already closed this generation, or a newer one is open
            MoonBridge.clueMicClose(g);
        }
    }

    private void capture(AudioRecord rec, int g) {
        ByteBuffer pcm = ByteBuffer.allocateDirect(MicrophonePolicy.FRAME_BYTES).order(ByteOrder.nativeOrder());
        int sendErrors = 0;

        for (;;) {
            synchronized (lock) {
                while (running && muted) {
                    stopRecordingLocked();
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!running) {
                    return;
                }
                if (!recording) {
                    // The encoder starts from silence, not from the frame before a pause.
                    // Started under the lock, so stop() cannot miss it.
                    MoonBridge.clueMicResetEncoder(g);
                    rec.startRecording();
                    recording = true;
                }
            }
            int read = rec.read(pcm, MicrophonePolicy.FRAME_BYTES, AudioRecord.READ_BLOCKING);
            if (read < 0) {
                LimeLog.warning(TAG + "read failed: " + read);
                return;
            }
            if (read == MicrophonePolicy.FRAME_BYTES) {
                if (MoonBridge.clueMicEncodeAndSend(g, pcm, MicrophonePolicy.FRAME_SAMPLES) < 0 && sendErrors++ == 0) {
                    LimeLog.warning(TAG + "a packet was not sent");
                }
            }
            // A short read: stopped or muted meanwhile; the loop sorts it out
        }
    }
}
