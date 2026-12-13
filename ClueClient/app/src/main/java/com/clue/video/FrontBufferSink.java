package com.clue.video;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.Surface;

import com.clue.trace.FrontBufferTrace;
import com.limelight.LimeLog;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Debug SDR presenter. MediaCodec feeds an external texture. The display keeps
 * scanning the same window buffer while the GPU writes to it, so tearing is possible.
 * Only the initial black buffer is swapped. No display deadline gates a video frame.
 */
public final class FrontBufferSink implements SurfaceTexture.OnFrameAvailableListener, Runnable {
    private static final int MUTABLE_RENDER_BUFFER_BIT_KHR = 0x1000;
    private static final int FRONT_BUFFER_AUTO_REFRESH_ANDROID = 0x314c;
    private static final long PROBE_TIMEOUT_NS = 4_000_000L;

    private final FrontBufferFrames frames = new FrontBufferFrames();
    private final FrontBufferTrace trace;
    private final Surface output;
    private final Runnable fallback;
    private final Thread thread = new Thread(this, "Clue front buffer");
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile Looper looper;
    private volatile boolean stopped;
    private Surface input;
    private SurfaceTexture texture;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private final float[] matrix = new float[16];
    private int transform;
    private long fence;
    private long submittedNs;

    private FrontBufferSink(Surface output, FrontBufferTrace trace, Runnable fallback) {
        this.output = output;
        this.trace = trace;
        this.fallback = fallback;
    }

    /** Setup only. On failure disconnect EGL before the ordinary codec claims the window. */
    public static FrontBufferSink open(Surface output, FrontBufferTrace trace, Runnable fallback) {
        FrontBufferSink sink = new FrontBufferSink(output, trace, fallback);
        sink.thread.start();
        try {
            if (sink.ready.await(1500, TimeUnit.MILLISECONDS) && sink.input != null && !sink.stopped) {
                return sink;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        sink.close(false);
        trace.state = "setup-fallback";
        return null;
    }

    @Override
    public void run() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            Looper.prepare();
            looper = Looper.myLooper();
            if (stopped) return;
            init();
            if (stopped) return;
            trace.state = "active";
            LimeLog.info("Clue front buffer active, mode " + trace.mode);
            ready.countDown();
            Looper.loop();
        } catch (RuntimeException e) {
            LimeLog.warning("Clue front buffer unavailable: " + e);
            if (ready.getCount() == 0 && !stopped) fail();
        } finally {
            stopped = true;
            destroy();
            ready.countDown();
        }
    }

    public Surface inputSurface() {
        return input;
    }

    /** Called before releasing a codec buffer, on the sole output thread. */
    public boolean offer(long releaseNs) {
        if (stopped) return false;
        if (frames.offer(releaseNs)) return true;
        trace.pendingDrops = frames.dropped();
        if (frames.stalled(releaseNs)) fail();
        return false;
    }

    private void fail() {
        stopped = true;
        trace.state = "runtime-fallback";
        fallback.run();
    }

    public void stopDrawing() {
        stopped = true;
        Looper owner = looper;
        if (owner != null) owner.quit();
    }

    public void close(boolean fallbackToDecoder) {
        stopDrawing();
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) LimeLog.warning("Clue front buffer teardown pending");
        if (fallbackToDecoder && "active".equals(trace.state)) trace.state = "decoder-fallback";
    }

    private static void require(boolean success, String operation) {
        if (!success) throw new IllegalStateException(operation + ", EGL error " + EGL14.eglGetError());
    }

    /** A native decoder can draw directly on the same mutable EGL window.
     * Its caller owns the render thread and must bound every GPU wait. */
    public static void runDirect(Surface output, FrontBufferTrace trace, Runnable render) {
        FrontBufferSink sink = new FrontBufferSink(output, trace, null);
        try {
            sink.initWindow(true);
            sink.enableFrontBuffer();
            trace.state = "active";
            render.run();
        } finally {
            sink.destroy();
        }
    }

    interface BufferedLoop {
        void render(Runnable post);
    }

    /** For paired streams keep scanout and GL writes in separate buffers. Post
     * complete frames as soon as they are ready, without a Java vsync queue. */
    static void runBuffered(Surface output, BufferedLoop loop) {
        FrontBufferSink sink = new FrontBufferSink(output, null, null);
        try {
            sink.initWindow(false);
            int[] mode = new int[1];
            require(EGL14.eglQuerySurface(sink.display, sink.window, EGL14.EGL_RENDER_BUFFER, mode, 0)
                    && mode[0] == EGL14.EGL_BACK_BUFFER, "back buffer");
            require(EGL14.eglSwapInterval(sink.display, 0), "asynchronous swap");
            loop.render(sink::postFrame);
        } finally {
            sink.destroy();
        }
    }

    private void postFrame() {
        // Mark the frame due now. Android can supersede an older due buffer
        // when multiple frames reach the compositor before the same refresh.
        EGLExt.eglPresentationTimeANDROID(display, window, System.nanoTime());
        require(EGL14.eglSwapBuffers(display, window), "post complete frame");
    }

    private void initWindow(boolean front) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] result = new int[2];
        require(EGL14.eglInitialize(display, result, 0, result, 1), "initialize");
        if (front) {
            String ext = " " + EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS) + " ";
            require(ext.contains(" EGL_KHR_mutable_render_buffer ") &&
                    ext.contains(" EGL_ANDROID_front_buffer_auto_refresh "), "missing shared buffer extensions");
        }
        int[] attrs = {
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | (front ? MUTABLE_RENDER_BUFFER_BIT_KHR : 0),
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        require(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, result, 0)
                && result[0] > 0, "choose config");
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        require(!EGL14.EGL_NO_CONTEXT.equals(context), "create context");
        require(!stopped && output.isValid(), "invalid surface");
        window = EGL14.eglCreateWindowSurface(display, configs[0], output, new int[]{EGL14.EGL_NONE}, 0);
        require(!EGL14.EGL_NO_SURFACE.equals(window), "create window");
        require(EGL14.eglMakeCurrent(display, window, window, context), "make current");
        require(EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, result, 0) &&
                EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, result, 1)
                && result[0] > 0 && result[1] > 0, "window size");
        GLES30.glViewport(0, 0, result[0], result[1]);
    }

    private void init() {
        initWindow(true);
        int[] result = new int[1];
        initProgram();
        GLES30.glGenTextures(1, result, 0);
        int target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
        GLES30.glBindTexture(target, result[0]);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        texture = new SurfaceTexture(result[0]);
        // Created on the GL looper, which also owns all updateTexImage calls.
        texture.setOnFrameAvailableListener(this, new Handler(looper));
        enableFrontBuffer();
        input = new Surface(texture);
    }

    private void enableFrontBuffer() {
        int[] result = new int[1];
        require(EGL14.eglSurfaceAttrib(display, window, EGL14.EGL_RENDER_BUFFER,
                EGL14.EGL_SINGLE_BUFFER), "single buffer");
        require(EGL14.eglSurfaceAttrib(display, window, FRONT_BUFFER_AUTO_REFRESH_ANDROID,
                EGL14.EGL_TRUE), "auto refresh");
        GLES30.glClearColor(0, 0, 0, 1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        require(GLES30.glGetError() == GLES30.GL_NO_ERROR, "GL init");
        // The switch takes effect on this swap. Query the actual context, not just the request.
        require(EGL14.eglSwapBuffers(display, window), "initial swap");
        trace.swaps++;
        require(EGL14.eglQueryContext(display, context, EGL14.EGL_RENDER_BUFFER, result, 0)
                && result[0] == EGL14.EGL_SINGLE_BUFFER, "single buffer inactive");
    }

    private void initProgram() {
        // A full-screen triangle, with texture coordinates transformed for decoder crop and flip.
        int program = GLES30.glCreateProgram();
        attach(program, GLES30.GL_VERTEX_SHADER, "#version 300 es\n" +
                "uniform mat4 transform; out vec2 uv; void main() {\n" +
                "vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n" +
                "gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n" +
                "uv = (transform * vec4(p, 0.0, 1.0)).xy; }");
        attach(program, GLES30.GL_FRAGMENT_SHADER, "#version 300 es\n" +
                "#extension GL_OES_EGL_image_external_essl3 : require\n" +
                "precision highp float; uniform highp samplerExternalOES video;\n" +
                "in vec2 uv; out vec4 color; void main() { color = texture(video, uv); }");
        GLES30.glLinkProgram(program);
        int[] status = new int[1];
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(GLES30.glGetProgramInfoLog(program));
        GLES30.glUseProgram(program);
        transform = GLES30.glGetUniformLocation(program, "transform");
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "video"), 0);
    }

    private static void attach(int program, int type, String source) {
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] status = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) throw new IllegalStateException(GLES30.glGetShaderInfoLog(shader));
        GLES30.glAttachShader(program, shader);
        GLES30.glDeleteShader(shader);
    }

    @Override
    public void onFrameAvailable(SurfaceTexture st) {
        if (stopped) return;
        st.updateTexImage();
        long releaseNs = st.getTimestamp();
        if (!frames.acquired(releaseNs)) return;
        long acquiredNs = System.nanoTime();
        if (fence != 0 && !completed(0)) {
            // No GPU backlog. A wedged driver also needs a way back to direct output.
            trace.gpuDrops++;
            if (acquiredNs - submittedNs >= 100_000_000L) fail();
            return;
        }
        st.getTransformMatrix(matrix);
        GLES30.glUniformMatrix4fv(transform, 1, false, matrix, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        GLES30.glFlush();
        submittedNs = System.nanoTime();
        if (fence == 0 || GLES30.glGetError() != GLES30.GL_NO_ERROR) {
            fail();
            return;
        }
        long observedNs = 0;
        if (trace.mode == FrontBufferFrames.PROBE) {
            if (completed(PROBE_TIMEOUT_NS)) observedNs = System.nanoTime();
            else trace.timeouts++;
        }
        trace.record(releaseNs, acquiredNs, submittedNs, observedNs);
    }

    private boolean completed(long timeoutNs) {
        int status = GLES30.glClientWaitSync(fence, 0, timeoutNs);
        if (status == GLES30.GL_TIMEOUT_EXPIRED) return false;
        if (status == GLES30.GL_WAIT_FAILED) throw new IllegalStateException("GPU fence failed");
        GLES30.glDeleteSync(fence);
        fence = 0;
        return true;
    }

    private void destroy() {
        if (input != null) input.release();
        if (texture != null) texture.release();
        if (EGL14.EGL_NO_DISPLAY.equals(display)) return;
        if (fence != 0) GLES30.glDeleteSync(fence);
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (!EGL14.EGL_NO_SURFACE.equals(window)) EGL14.eglDestroySurface(display, window);
        if (!EGL14.EGL_NO_CONTEXT.equals(context)) EGL14.eglDestroyContext(display, context);
        EGL14.eglTerminate(display);
        EGL14.eglReleaseThread();
    }
}
