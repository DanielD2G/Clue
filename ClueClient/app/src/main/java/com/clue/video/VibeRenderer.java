package com.clue.video;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Surface;

import com.clue.trace.FrontBufferTrace;
import com.clue.trace.TraceSession;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.jni.MoonBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Paired GameStream receiver. One picture can wait behind the one on the GPU. */
public final class VibeRenderer extends VideoDecoderRenderer {
    private static final String TAG = "ClueVBC2";
    private static final int MAX_RECORD = 360016;

    // Serialized by NvConnection's MoonBridge lock. Lives in moonlight-core.
    public static native void request(boolean enabled);
    private static native long open(String shaders, String vertex, int width, int height, int fps, int kbps);
    // Returns CLOCK_MONOTONIC at Vulkan completion, or zero for a broken reference.
    private static native long decode(long state, byte[] record, int length);
    private static native void drawLatest(long state);
    private static native void close(long state);

    private final Context context;
    private final Surface surface;
    private final Runnable received;
    private final CountDownLatch ready = new CountDownLatch(1);
    private final Object lock = new Object();
    private byte[] pending = new byte[MAX_RECORD];
    private int length;
    private final Vbc2Meter meter;
    private final CluePresenter presenter;
    private Vbc2Meter.Frame pendingInfo = new Vbc2Meter.Frame();
    private int lastFrame;
    private boolean haveFrame;
    private long lost;
    private volatile boolean running;
    private volatile boolean stopped;
    private volatile boolean needRefresh;
    private Thread thread;

    private final int kbps;
    private int width, height, fps;

    public VibeRenderer(Context context, Surface surface, CluePresenter presenter, int kbps, Runnable received,
                        com.limelight.binding.video.PerfOverlayListener listener) {
        this.kbps = kbps;
        meter = new Vbc2Meter(listener);
        this.context = context;
        this.surface = surface;
        this.presenter = presenter;
        this.received = received;
    }

    @Override public int setup(int format, int width, int height, int fps) {
        if (format != MoonBridge.VIDEO_FORMAT_AV1_MAIN8 || !surface.isValid() ||
                !com.clue.net.HostCapabilities.validVbc2Profile(width, height, fps, kbps)) return -1;
        this.width = width;
        this.height = height;
        this.fps = fps;
        thread = new Thread(this::render, "Clue VBC2");
        thread.start();
        try {
            if (ready.await(5, TimeUnit.SECONDS) && running) return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        stop();
        return -1;
    }

    private void render() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
            System.loadLibrary("clue_vbc2");
            File dir = new File(context.getFilesDir(), "vbc2-game");
            if (!dir.isDirectory() && !dir.mkdir()) throw new IllegalStateException("Shader directory");
            for (String name : new String[]{"restore", "restore16", "unpalette", "refresh", "nv12out"}) {
                try (InputStream in = context.getAssets().open("shaders/" + name + ".spv");
                     FileOutputStream out = new FileOutputStream(new File(dir, name + ".spv"))) {
                    byte[] buffer = new byte[16384];
                    for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
                }
            }
            LinearFrontBuffer target = presenter.vbc2Target(fps);
            if (!stopped) FrontBufferSink.runDirect(surface, new FrontBufferTrace(0), target,
                    () -> draw(dir, vertexShader(target)));
        } catch (IllegalStateException e) {
            // Android can revoke the parent surface while the decoder is drawing.
            if (stopped || !surface.isValid()) Log.i(TAG, "Paired VBC2 surface closed");
            else Log.e(TAG, "VBC2 receiver stopped", e);
        } catch (Exception | LinkageError e) {
            Log.e(TAG, "VBC2 receiver stopped", e);
        } finally {
            running = false;
            ready.countDown();
        }
    }

    // The shared front buffer applies the parent transform in the vertex shader.
    // I420 is stored top row first, independently of the panel orientation.
    static String vertexShader(LinearFrontBuffer target) {
        return "#version 310 es\n" +
                "out highp vec2 sampleUV; void main() {\n" +
                "vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n" +
                "gl_Position = vec4(" + target.position() + " * 2.0 - 1.0, 0.0, 1.0);\n" +
                "sampleUV = vec2(p.x, 1.0 - p.y); }";
    }

    private void draw(File dir, String vertex) {
        long state = open(dir.getAbsolutePath(), vertex, width, height, fps, kbps);
        if (state == 0) throw new IllegalStateException("Vulkan initialization failed");
        try {
            byte[] active = new byte[MAX_RECORD];
            Vbc2Meter.Frame info = new Vbc2Meter.Frame();
            boolean first = true;
            int completed = 0;
            Log.i(TAG, "Paired VBC2 v3 " + width + "x" + height + " " + fps + " FPS " + kbps +
                    " kbps, linear front buffer");
            running = true;
            ready.countDown();
            while (!stopped && surface.isValid()) {
                int bytes;
                synchronized (lock) {
                    while (!stopped && length == 0 && surface.isValid()) lock.wait(100);
                    if (stopped || !surface.isValid()) break;
                    byte[] temp = active;
                    active = pending;
                    pending = temp;
                    Vbc2Meter.Frame previous = info;
                    info = pendingInfo;
                    pendingInfo = previous;
                    bytes = length;
                    length = 0;
                }
                long inNs = System.nanoTime();
                long decodedNs = decode(state, active, bytes);
                if (decodedNs == 0) {
                    needRefresh = true;
                    continue;
                }
                if (stopped || !surface.isValid()) break;
                drawLatest(state);
                if (stopped || !surface.isValid()) break;
                meter.presented(TraceSession.activeFrames(), info, inNs, decodedNs, System.nanoTime());
                completed++;
                if (first) {
                    received.run();
                    first = false;
                    Log.i(TAG, "First paired VBC2 frame presented");
                    // One confirmation per stream, only after a real VBC2 record reaches the display.
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (!stopped) android.widget.Toast.makeText(context, com.limelight.R.string.clue_vbc2_active,
                                android.widget.Toast.LENGTH_SHORT).show();
                    });
                }
            }
            Log.i(TAG, "Paired VBC2 completed draws=" + completed);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close(state);
        }
    }

    @Override public int submitDecodeUnit(byte[] data, int bytes, int type, int frame, int frameType,
            char latency, long receive, long enqueue, long presentation, long capture) {
        if (!running || stopped || bytes < 16 || bytes > MAX_RECORD || bytes > data.length) {
            return MoonBridge.DR_NEED_IDR;
        }
        synchronized (lock) {
            // Frame numbers are unsigned on the wire. Subtraction also handles 32-bit wrap.
            int advance = frame - lastFrame;
            if (haveFrame && advance > 1) lost += advance - 1;
            if (!haveFrame || advance > 0) lastFrame = frame;
            haveFrame = true;
            if (length != 0) return MoonBridge.DR_NEED_IDR;
            if (needRefresh) {
                needRefresh = false;
                if (data[8] != 5) return MoonBridge.DR_NEED_IDR;
            }
            pendingInfo.set(frame, receive, enqueue, capture, latency, lost);
            System.arraycopy(data, 0, pending, 0, bytes);
            length = bytes;
            lock.notifyAll();
        }
        return MoonBridge.DR_OK;
    }

    @Override public void start() {}
    @Override public void stop() {
        stopped = true;
        synchronized (lock) { lock.notifyAll(); }
    }
    @Override public void cleanup() {
        stop();
        if (thread != null) {
            try { thread.join(1000); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
    @Override public int getCapabilities() { return MoonBridge.CAPABILITY_DIRECT_SUBMIT; }
    @Override public void setHdrMode(boolean enabled, byte[] metadata) {}
}
