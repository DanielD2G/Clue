package com.clue.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.clue.trace.FrameTrace;
import com.clue.trace.TraceSession;

import java.util.Calendar;

/**
 * In-stream frame meter: a glowing panel with the presented FPS, a live frame-time sparkline and
 * the latency figures Clue measures per frame.
 *
 * Cost rules (the stream must not lose frames to this view):
 * - Statistics are computed on a background-priority thread at {@link #SAMPLE_HZ}, never on the
 *   decoder or presentation threads, and published to the UI thread by copying into a front buffer.
 * - The view redraws only after a sample (5 times a second). onDraw allocates nothing: numbers are
 *   formatted into a char[] and the sparkline is a preallocated float[] passed to drawLines().
 * - The panel, its glow and the static labels are rendered once into a bitmap on size change
 *   (the blur needs a software canvas, which is why it is cached).
 */
public class FrameMeterView extends View {
    public static final int SAMPLE_HZ = 5;
    private static final int WINDOW = 2048;

    // Palette (DroidDeck-like, see docs/superpowers/specs/2026-12-03-clue-droiddeck-look.md)
    private static final int ACCENT = 0xFF1E9BFF;
    private static final int PANEL = 0xE60A1018;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int LABEL = 0xFFAFC0D3;
    private static final int DIM = 0xFF7F8FA3;
    private static final int CODEC = 0xFF3DA5FF;
    private static final int HDR = 0xFFFFC940;
    private static final int DISP = 0xFF4FD8E0;
    private static final int SPIKE = 0xFFFFB648;

    // Geometry in dp
    private static final float GLOW = 14, W = 432, H = 146;
    private static final float HEADER_Y = 24, RULE_Y = 36;
    private static final float FPS_X = 18, FPS_Y = 104;
    private static final float COL_A = 140, COL_A_VAL = 186, SPARK_TOP = 44, SPARK_BOTTOM = 72, SPARK_RIGHT = 302;
    private static final float COL_B = 314, COL_B_VAL = 356;
    private static final float ROW = 17, ROWS_A_Y = 89, ROWS_B_Y = 55;

    private final float dp;
    private final Paint brandPaint, clockPaint, fpsPaint, unitPaint, labelPaint, valuePaint, smallPaint;
    private final Paint sparkPaint, spikePaint, guidePaint, bitmapPaint;
    private Bitmap chrome;

    private final char[] buf = new char[16];
    private final char[] clock = new char[8];
    private int clockLen;
    private long nextClockMs;
    private final Calendar cal = Calendar.getInstance();
    private final boolean clock24;

    private final float[] sparkLines = new float[FrameMeterStats.SPARK_POINTS * 4];
    private final float[] spikeLines = new float[FrameMeterStats.SPARK_POINTS * 4];

    // Published by the sampler thread
    private final Object lock = new Object();
    private final FrameMeterStats back = new FrameMeterStats(WINDOW);
    private final FrameMeterStats front = new FrameMeterStats(1);

    // Stream info set from the UI thread
    private char[] codecLabel = "—".toCharArray();
    private char[] resLabel = new char[0];
    private float targetFrameMs = 1000f / 60;
    private boolean hdr;
    private volatile float lossPct;
    private volatile float fallbackFps;
    private volatile float fallbackDecodeMs;
    private volatile float fallbackHostMs;

    private HandlerThread samplerThread;
    private Handler sampler;
    private final Runnable sample = new Runnable() {
        @Override
        public void run() {
            FrameTrace frames = TraceSession.activeFrames();
            if (frames != null) {
                back.compute(frames);
                synchronized (lock) {
                    back.copyTo(front);
                }
            }
            postInvalidate();
            Handler h = sampler;
            if (h != null) {
                h.postDelayed(this, 1000 / SAMPLE_HZ);
            }
        }
    };

    public FrameMeterView(Context context) {
        this(context, null);
    }

    public FrameMeterView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;
        clock24 = android.text.format.DateFormat.is24HourFormat(context);

        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        Typeface tabular = Typeface.create("sans-serif-medium", Typeface.NORMAL);

        brandPaint = text(bold, 16 * sp, TEXT);
        clockPaint = text(medium, 13 * sp, DIM);
        fpsPaint = text(bold, 44 * sp, TEXT);
        fpsPaint.setLetterSpacing(-0.02f);
        unitPaint = text(medium, 14 * sp, DIM);
        labelPaint = text(medium, 13 * sp, LABEL);
        valuePaint = text(tabular, 14 * sp, TEXT);
        valuePaint.setFontFeatureSettings("tnum");
        smallPaint = text(medium, 11 * sp, DIM);

        sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        sparkPaint.setColor(ACCENT);
        sparkPaint.setStrokeWidth(1.6f * dp);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);
        spikePaint = new Paint(sparkPaint);
        spikePaint.setColor(SPIKE);
        guidePaint = new Paint();
        guidePaint.setColor(0x33FFFFFF);
        guidePaint.setStrokeWidth(1);
        bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

        // Touches go to the stream underneath
        setClickable(false);
        setFocusable(false);
    }

    private static Paint text(Typeface tf, float size, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf);
        p.setTextSize(size);
        p.setColor(color);
        return p;
    }

    /** Stream parameters shown in the meter; call when the stream starts. */
    public void setStreamInfo(int width, int height, int fps, String codec) {
        resLabel = (width + "×" + height + " · " + fps + " fps").toCharArray();
        targetFrameMs = 1000f / Math.max(1, fps);
        codecLabel = (codec != null ? codec : "—").toCharArray();
        invalidate();
    }

    public void setCodec(String codec) {
        codecLabel = (codec != null ? codec : "—").toCharArray();
    }

    public void setHdr(boolean enabled) {
        hdr = enabled;
    }

    /**
     * Figures that only the decoder knows, once a second from the decoder thread (primitives only:
     * nothing is allocated). The fallbacks are used when per-frame tracing is off.
     */
    public void setDecoderNumbers(float lossPercent, float fps, float decodeMs, float hostMs) {
        lossPct = lossPercent;
        fallbackFps = fps;
        fallbackDecodeMs = decodeMs;
        fallbackHostMs = hostMs;
    }

    /** Shows the meter with a short fade/slide and starts sampling. */
    public void show() {
        if (getVisibility() != VISIBLE) {
            setAlpha(0f);
            setTranslationY(-8 * dp);
            setVisibility(VISIBLE);
            animate().alpha(1f).translationY(0).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        startSampling();
    }

    public void hide() {
        stopSampling();
        animate().cancel();
        setVisibility(GONE);
    }

    private void startSampling() {
        if (samplerThread != null) {
            return;
        }
        samplerThread = new HandlerThread("Clue meter", Process.THREAD_PRIORITY_BACKGROUND);
        samplerThread.start();
        sampler = new Handler(samplerThread.getLooper());
        sampler.post(sample);
    }

    private void stopSampling() {
        if (samplerThread == null) {
            return;
        }
        sampler.removeCallbacks(sample);
        sampler = null;
        samplerThread.quitSafely();
        samplerThread = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSampling();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension((int) ((W + 2 * GLOW) * dp), (int) ((H + 2 * GLOW) * dp));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if (chrome != null) {
            chrome.recycle();
        }
        chrome = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        drawChrome(new Canvas(chrome));
    }

    /** The static part: panel, glow, rule and labels. Runs once per size change. */
    private void drawChrome(Canvas c) {
        float g = GLOW * dp;
        RectF r = new RectF(g, g, g + W * dp, g + H * dp);
        Path panel = panelPath(r);

        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(6 * dp);
        glow.setColor(ACCENT);
        glow.setAlpha(150);
        glow.setMaskFilter(new BlurMaskFilter(10 * dp, BlurMaskFilter.Blur.NORMAL));
        c.drawPath(panel, glow);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(PANEL);
        c.drawPath(panel, fill);

        // Faint inner gradient at the top, like light catching the glass
        Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        sheen.setShader(new android.graphics.LinearGradient(0, r.top, 0, r.top + RULE_Y * dp,
                0x221E9BFF, 0x001E9BFF, android.graphics.Shader.TileMode.CLAMP));
        c.drawPath(panel, sheen);

        Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2 * dp);
        border.setColor(ACCENT);
        c.drawPath(panel, border);

        Paint rule = new Paint();
        rule.setColor(0x2E7FB8FF);
        rule.setStrokeWidth(Math.max(1, dp));
        c.drawLine(r.left + 2 * dp, r.top + RULE_Y * dp, r.right - 28 * dp, r.top + RULE_Y * dp, rule);

        // Brand: accent dot + "Clue"
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(ACCENT);
        float bx = r.left + 18 * dp, by = r.top + HEADER_Y * dp;
        c.drawCircle(bx + 5 * dp, by - 5.5f * dp, 5 * dp, dot);
        c.drawText("Clue", bx + 14 * dp, by, brandPaint);

        // Static labels
        float ax = r.left + COL_A * dp, bxl = r.left + COL_B * dp;
        label(c, "1%", ax, r.top + ROWS_A_Y * dp, LABEL);
        label(c, "0.1%", ax, r.top + (ROWS_A_Y + ROW) * dp, LABEL);
        label(c, "CODEC", ax, r.top + (ROWS_A_Y + 2 * ROW) * dp, CODEC);
        label(c, "HDR", ax, r.top + (ROWS_A_Y + 3 * ROW) * dp, HDR);
        String[] b = {"MS", "NET", "HOST", "DEC", "DISP", "LOSS"};
        for (int i = 0; i < b.length; i++) {
            label(c, b[i], bxl, r.top + (ROWS_B_Y + i * ROW) * dp, i == 4 ? DISP : LABEL);
        }
    }

    private void label(Canvas c, String s, float x, float y, int color) {
        labelPaint.setColor(color);
        c.drawText(s, x, y, labelPaint);
        labelPaint.setColor(LABEL);
    }

    /** Rounded on the left, a big curve on the right (the meter's signature shape). */
    private Path panelPath(RectF r) {
        float small = 14 * dp, big = 58 * dp;
        Path p = new Path();
        p.addRoundRect(r, new float[]{small, small, big, big, big, big, small, small}, Path.Direction.CW);
        return p;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (chrome != null) {
            c.drawBitmap(chrome, 0, 0, bitmapPaint);
        }
        float ox = GLOW * dp, oy = GLOW * dp;

        // Clock and resolution in the header
        long now = System.currentTimeMillis();
        if (now >= nextClockMs) {
            updateClock(now);
        }
        float hx = ox + 18 * dp + 14 * dp + brandPaint.measureText("Clue") + 8 * dp;
        float hy = oy + HEADER_Y * dp;
        buf[0] = '·';
        c.drawText(buf, 0, 1, hx, hy, clockPaint);
        hx += 10 * dp;
        c.drawText(clock, 0, clockLen, hx, hy, clockPaint);
        if (resLabel.length > 0) {
            float w = smallPaint.measureText(resLabel, 0, resLabel.length);
            c.drawText(resLabel, 0, resLabel.length, ox + (W - 52) * dp - w, hy - 1 * dp, smallPaint);
        }

        float fps, low1, low01, avgMs, net, host, dec, disp;
        int n;
        boolean traced;
        synchronized (lock) {
            traced = front.hasData();
            fps = traced ? front.fps() : fallbackFps;
            low1 = front.low1Fps();
            low01 = front.low01Fps();
            avgMs = traced ? front.avgFrameMs() : (fps > 0 ? 1000f / fps : 0);
            net = front.netMs();
            host = front.hostMs() > 0 ? front.hostMs() : fallbackHostMs;
            dec = front.decodeMs() > 0 ? front.decodeMs() : fallbackDecodeMs;
            disp = front.toPresentMs();
            n = front.sparkCount();
            buildSpark(n, ox, oy);
        }

        // Big FPS
        int len = Fmt.fixed(buf, fps, 1);
        float fx = ox + FPS_X * dp, fy = oy + FPS_Y * dp;
        c.drawText(buf, 0, len, fx, fy, fpsPaint);
        c.drawText("fps", fx + fpsPaint.measureText(buf, 0, len) + 3 * dp, fy, unitPaint);

        // Sparkline
        float sl = ox + COL_A * dp, sr = ox + SPARK_RIGHT * dp;
        float sb = oy + SPARK_BOTTOM * dp, st = oy + SPARK_TOP * dp;
        float guideY = sb - (sb - st) * 0.5f; // the target frame time sits at half height
        c.drawLine(sl, guideY, sr, guideY, guidePaint);
        if (n >= 2) {
            c.drawLines(sparkLines, 0, (n - 1) * 4, sparkPaint);
            if (spikeCount > 0) {
                c.drawLines(spikeLines, 0, spikeCount * 4, spikePaint);
            }
        }

        // Column A values
        float av = ox + COL_A_VAL * dp;
        value(c, low1, 1, av, oy + ROWS_A_Y * dp, null);
        value(c, low01, 1, av, oy + (ROWS_A_Y + ROW) * dp, null);
        c.drawText(codecLabel, 0, codecLabel.length, av, oy + (ROWS_A_Y + 2 * ROW) * dp, valuePaint);
        String hdrText = hdr ? "on" : "off";
        valuePaint.setColor(hdr ? TEXT : DIM);
        c.drawText(hdrText, av, oy + (ROWS_A_Y + 3 * ROW) * dp, valuePaint);
        valuePaint.setColor(TEXT);

        // Column B values
        float bv = ox + COL_B_VAL * dp;
        value(c, avgMs, 1, bv, oy + ROWS_B_Y * dp, "ms");
        value(c, net, 1, bv, oy + (ROWS_B_Y + ROW) * dp, "ms");
        value(c, host, 1, bv, oy + (ROWS_B_Y + 2 * ROW) * dp, "ms");
        value(c, dec, 1, bv, oy + (ROWS_B_Y + 3 * ROW) * dp, "ms");
        value(c, disp, 1, bv, oy + (ROWS_B_Y + 4 * ROW) * dp, "ms");
        value(c, lossPct, 1, bv, oy + (ROWS_B_Y + 5 * ROW) * dp, "%");
    }

    private void value(Canvas c, float v, int decimals, float x, float y, String unit) {
        if (v <= 0 && !"%".equals(unit)) { // no data yet: an em dash, like the reference
            buf[0] = '—';
            valuePaint.setColor(DIM);
            c.drawText(buf, 0, 1, x, y, valuePaint);
            valuePaint.setColor(TEXT);
            return;
        }
        int len = Fmt.fixed(buf, v, decimals);
        c.drawText(buf, 0, len, x, y, valuePaint);
        if (unit != null) {
            c.drawText(unit, x + valuePaint.measureText(buf, 0, len) + 1 * dp, y, smallPaint);
        }
    }

    private int spikeCount;

    /** Fills sparkLines/spikeLines from the front buffer (caller holds the lock). */
    private void buildSpark(int n, float ox, float oy) {
        spikeCount = 0;
        if (n < 2) {
            return;
        }
        float left = ox + COL_A * dp, right = ox + SPARK_RIGHT * dp;
        float top = oy + SPARK_TOP * dp, bottom = oy + SPARK_BOTTOM * dp;
        float span = 2 * targetFrameMs; // target at half height, 2x target at the top
        float step = (right - left) / (FrameMeterStats.SPARK_POINTS - 1);
        float x0 = right - (n - 1) * step;
        float prevX = x0, prevY = y(front.spark(0), span, top, bottom);
        for (int i = 1; i < n; i++) {
            float ms = front.spark(i);
            float x = x0 + i * step, yy = y(ms, span, top, bottom);
            int k = (i - 1) * 4;
            sparkLines[k] = prevX;
            sparkLines[k + 1] = prevY;
            sparkLines[k + 2] = x;
            sparkLines[k + 3] = yy;
            if (ms > 1.5f * targetFrameMs) {
                int s = spikeCount++ * 4;
                spikeLines[s] = prevX;
                spikeLines[s + 1] = prevY;
                spikeLines[s + 2] = x;
                spikeLines[s + 3] = yy;
            }
            prevX = x;
            prevY = yy;
        }
    }

    private static float y(float ms, float span, float top, float bottom) {
        float f = Math.min(1f, ms / span);
        return bottom - (bottom - top) * f;
    }

    private void updateClock(long now) {
        cal.setTimeInMillis(now);
        int h = cal.get(Calendar.HOUR_OF_DAY), m = cal.get(Calendar.MINUTE);
        int i = 0;
        boolean pm = h >= 12;
        if (!clock24) {
            h = h % 12;
            if (h == 0) h = 12;
        }
        if (h >= 10 || clock24) clock[i++] = (char) ('0' + h / 10);
        clock[i++] = (char) ('0' + h % 10);
        clock[i++] = ':';
        clock[i++] = (char) ('0' + m / 10);
        clock[i++] = (char) ('0' + m % 10);
        if (!clock24) {
            clock[i++] = ' ';
            clock[i++] = pm ? 'P' : 'A';
            clock[i++] = 'M';
        }
        clockLen = i;
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MINUTE, 1);
        nextClockMs = cal.getTimeInMillis();
    }

    /** Allocation-free number formatting. */
    static final class Fmt {
        private Fmt() {}

        /** Writes {@code v} with {@code decimals} digits after the point; returns the length. */
        static int fixed(char[] out, float v, int decimals) {
            int i = 0;
            if (v < 0) {
                out[i++] = '-';
                v = -v;
            }
            long scale = 1;
            for (int d = 0; d < decimals; d++) scale *= 10;
            long q = Math.round((double) v * scale);
            long whole = q / scale, frac = q % scale;
            int start = i;
            if (whole == 0) {
                out[i++] = '0';
            } else {
                while (whole > 0 && i < out.length) {
                    out[i++] = (char) ('0' + whole % 10);
                    whole /= 10;
                }
                for (int a = start, b = i - 1; a < b; a++, b--) {
                    char t = out[a]; out[a] = out[b]; out[b] = t;
                }
            }
            if (decimals > 0) {
                out[i++] = '.';
                for (long s = scale / 10; s > 0; s /= 10) {
                    out[i++] = (char) ('0' + (frac / s) % 10);
                }
            }
            return i;
        }
    }
}
