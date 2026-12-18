package com.clue.video;

import android.graphics.Rect;
import android.hardware.DataSpace;
import android.hardware.HardwareBuffer;
import android.opengl.GLES30;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.AttachedSurfaceControl;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceView;

import com.limelight.LimeLog;

/**
 * One RGBA buffer for direct scanout. The normal EGL window can be allocated with
 * UBWC on the Legion. Updating compression metadata while the display reads the
 * pixels can cause block corruption. Request CPU-readable storage to discourage
 * compression and verify the actual allocation with the display dump.
 * All drawing stays on the GPU. There is no per-frame transaction or CPU copy.
 *
 * SurfaceFlinger never sees a new buffer on this layer, so its idle timer (2 s on the Legion)
 * expires and the panel drops to its lowest mode (30 Hz) despite the vote below. A transaction
 * that carries a frame rate vote counts as activity and resets that timer, so the same vote is
 * sent again once a second from the main thread. The layer does not change, so SurfaceFlinger
 * neither composites nor presents. The GL thread and the video path are not involved.
 */
final class LinearFrontBuffer {
    static final long KEEP_ALIVE_PERIOD_MS = 1000;

    private final SurfaceControl parent;
    private final int width, height, hint, fps;
    private HardwareBuffer buffer;
    // Written on the GL thread (show, close), read by the keep-alive on the main thread.
    private SurfaceControl layer;
    private final Object layerLock = new Object();
    private final Handler keepAliveHandler = new Handler(Looper.getMainLooper());
    private SurfaceControl.Transaction keepAliveTx;
    private final Runnable keepAlive = this::keepAlive;

    // The parent belongs to SurfaceView. Only the child and its buffer are ours.
    static LinearFrontBuffer snapshot(SurfaceView view, int fps) {
        if (Build.VERSION.SDK_INT < 33 || !view.isAttachedToWindow()) return null;
        AttachedSurfaceControl root = view.getRootSurfaceControl();
        SurfaceControl parent = view.getSurfaceControl();
        if (root == null || parent == null || !parent.isValid()) return null;
        Rect frame = view.getHolder().getSurfaceFrame();
        int hint = root.getBufferTransformHint();
        boolean swap = hint == SurfaceControl.BUFFER_TRANSFORM_ROTATE_90 ||
                hint == SurfaceControl.BUFFER_TRANSFORM_ROTATE_270;
        return new LinearFrontBuffer(parent, hint, swap ? frame.height() : frame.width(),
                swap ? frame.width() : frame.height(), fps);
    }

    private LinearFrontBuffer(SurfaceControl parent, int hint, int width, int height, int fps) {
        this.parent = parent;
        this.hint = hint;
        this.width = width;
        this.height = height;
        this.fps = fps;
    }

    // Framebuffer row zero is the first scanline. Flip GL's Y and pre-rotate once.
    String position() {
        switch (hint) {
            case SurfaceControl.BUFFER_TRANSFORM_IDENTITY: return "vec2(p.x, 1.0-p.y)";
            case SurfaceControl.BUFFER_TRANSFORM_ROTATE_90: return "p.yx";
            case SurfaceControl.BUFFER_TRANSFORM_ROTATE_180: return "vec2(1.0-p.x, p.y)";
            case SurfaceControl.BUFFER_TRANSFORM_ROTATE_270: return "(1.0-p.yx)";
            default: throw new IllegalStateException("unsupported front buffer transform");
        }
    }

    private static native boolean bindTexture(HardwareBuffer buffer);

    void bind() {
        if (Build.VERSION.SDK_INT < 33) throw new IllegalStateException("front layer requires API 33");
        long usage = HardwareBuffer.USAGE_FRONT_BUFFER | HardwareBuffer.USAGE_COMPOSER_OVERLAY |
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE |
                HardwareBuffer.USAGE_CPU_READ_OFTEN;
        if (!parent.isValid() || width <= 0 || height <= 0 ||
                !HardwareBuffer.isSupported(width, height, HardwareBuffer.RGBA_8888, 1, usage)) {
            throw new IllegalStateException("unsupported linear front buffer");
        }
        buffer = HardwareBuffer.create(width, height, HardwareBuffer.RGBA_8888, 1, usage);
        // Dedicated context. The texture and FBO die with it on the GL thread.
        int[] names = new int[2];
        GLES30.glGenTextures(1, names, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, names[0]);
        if (!bindTexture(buffer)) throw new IllegalStateException("front buffer EGLImage import");
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0);
        GLES30.glGenFramebuffers(1, names, 1);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, names[1]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, names[0], 0);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("incomplete front buffer framebuffer");
        }
        GLES30.glViewport(0, 0, width, height);
    }

    void show() {
        if (Build.VERSION.SDK_INT < 33) throw new IllegalStateException("front layer requires API 33");
        int inverse = hint;
        if (hint == SurfaceControl.BUFFER_TRANSFORM_ROTATE_90) inverse = SurfaceControl.BUFFER_TRANSFORM_ROTATE_270;
        if (hint == SurfaceControl.BUFFER_TRANSFORM_ROTATE_270) inverse = SurfaceControl.BUFFER_TRANSFORM_ROTATE_90;
        SurfaceControl created = new SurfaceControl.Builder().setName("ClueLinearFront")
                .setParent(parent).setOpaque(true).build();
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.setBuffer(created, buffer).setBufferTransform(created, inverse)
                    .setDataSpace(created, DataSpace.DATASPACE_SRGB)
                    .setFrameRate(created, fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    .setLayer(created, 1).setVisibility(created, true).apply();
        }
        synchronized (layerLock) {
            layer = created;
            keepAliveTx = new SurfaceControl.Transaction();
        }
        keepAliveHandler.postDelayed(keepAlive, KEEP_ALIVE_PERIOD_MS);
        LimeLog.info("Clue linear front buffer " + width + "x" + height + " hint=" + hint +
                (Build.VERSION.SDK_INT >= 34 ? " id=" + buffer.getId() : ""));
    }

    // Main thread. Re-sends the unchanged vote so SurfaceFlinger's idle timer never expires.
    private void keepAlive() {
        if (Build.VERSION.SDK_INT < 33) return;
        synchronized (layerLock) {
            if (layer == null || !layer.isValid()) return;
            keepAliveTx.setFrameRate(layer, fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE).apply();
        }
        keepAliveHandler.postDelayed(keepAlive, KEEP_ALIVE_PERIOD_MS);
    }

    void close() {
        if (Build.VERSION.SDK_INT < 33) return;
        keepAliveHandler.removeCallbacks(keepAlive);
        try {
            synchronized (layerLock) {
                if (keepAliveTx != null) {
                    keepAliveTx.close();
                    keepAliveTx = null;
                }
                if (layer != null) {
                    try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                        t.setVisibility(layer, false).reparent(layer, null).apply();
                    } finally {
                        layer.release();
                        layer = null;
                    }
                }
            }
        } finally {
            if (buffer != null) {
                buffer.close();
                buffer = null;
            }
        }
    }
}
