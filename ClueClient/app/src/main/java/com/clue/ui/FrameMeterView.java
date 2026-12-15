package com.clue.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;

import com.clue.trace.FrameTrace;
import com.clue.trace.TraceSession;
import com.limelight.R;

import java.util.Calendar;

/**
 * In-stream frame meter, as design/mockups/stream.html draws it: dark glass with a hairline edge
 * and a soft shadow (no glow), in one of two styles.
 * <ul>
 *   <li><b>Compact</b>: a 30dp pill with a status dot, fps, the total latency and the loss.</li>
 *   <li><b>Full</b>: a 316dp card: "Clue", the clock and the stream format; the fps next to a
 *   frame-time line (area fill, dashed budget line at the target frame time); Avg / 1% low /
 *   0.1% low / Loss; and the latency split into network, PC, decode and display. When the host
 *   sends its readings (Rubylight's hardware metrics), a last row shows its CPU, GPU, GPU
 *   temperature and encoder load.</li>
 * </ul>
 * The dot turns amber when packets are lost or the latency passes 16 ms. It appears with a fade
 * (180 ms, linear) while scaling up from 0.96 (260 ms, Clue ease), and leaves the same way.
 *
 * Cost rules (the stream must not lose frames to this view):
 * - Statistics are computed on a background-priority thread at {@link #SAMPLE_HZ}, never on the
 *   decoder or presentation threads, and published to the UI thread by copying into a front buffer.
 * - The view redraws only after a sample (5 times a second). onDraw allocates nothing: numbers are
 *   formatted into a char[], the line is a preallocated float[] and the area a reused Path.
 * - The glass and its shadow are rendered once per style into a bitmap (the shadow blur needs a
 *   software canvas). The compact pill's width follows its text by drawing the cached pill's two
 *   ends, so it never needs a relayout.
 */
public class FrameMeterView extends View {
    public static final int SAMPLE_HZ = 5;
    public static final int COMPACT = 1, FULL = 2;
    /** Where the meter sits; the pivot of its scale follows the corner. */
    public static final int TOP_LEFT = 0, TOP_RIGHT = 1, BOTTOM_LEFT = 2;
    private static final int WINDOW = 2048;

    // Mockup palette; the accent comes from the theme
    private static final int GLASS = 0xCC0C0E11;
    private static final int EDGE = 0x12FFFFFF;
    private static final int SHADOW = 0x73000000;
    private static final int TEXT = 0xFFF2F4F7;
    private static final int DIM = 0xFF9AA3AF;
    private static final int SEP = 0x29FFFFFF;
    private static final int WARN = 0xFFFFB547;
    private static final int SEG_PC = 0xFF8FA3BF, SEG_DEC = 0xFFC9CED6, SEG_DISP = 0xFF4DD0E1;
    private static final int BUDGET = 0x29FFFFFF;
    private static final float WARN_LATENCY_MS = 16f;

    // Geometry in dp. The bitmap and the view are larger than the glass by the shadow's reach.
    private static final float PAD_X = 28, PAD_T = 20, PAD_B = 40;
    private static final float SHADOW_BLUR = 26, SHADOW_DY = 10;
    private static final float COMPACT_H = 30, COMPACT_MAX_W = 320;
    private static final float FULL_W = 316, FULL_H = 210;
    /** The full card's extra row of host readings, when the host sends them. */
    private static final float HOST_ROW_H = 40;

    private final float dp;
    private final int accent;
    private final Interpolator ease;
    private final Paint headPaint, headBoldPaint, fpsPaint, fpsUnitPaint, statLabelPaint, statValuePaint;
    private final Paint latValuePaint, keyValuePaint, compactPaint, compactBoldPaint, compactUnitPaint;
    private final Paint linePaint, areaPaint, budgetPaint, fillPaint, bitmapPaint;
    private final Path area = new Path();
    private final RectF r = new RectF();
    private final Rect src = new Rect(), dst = new Rect();
    private Bitmap compactChrome, fullChrome, fullHostChrome;
    private final String[] hostLabels = new String[4];

    // The host's readings (HostMetricsPoller's thread writes them, onDraw reads them); NaN = unavailable
    private volatile float hostCpu = Float.NaN, hostGpu = Float.NaN, hostTemp = Float.NaN, hostEncoder = Float.NaN;
    private boolean hostRow; // UI thread: the full card has the host row

    private final char[] buf = new char[16];
    private final char[] clock = new char[8];
    private int clockLen;
    private long nextClockMs;
    private final Calendar cal = Calendar.getInstance();
    private final boolean clock24;
    private final String fpsUnit = "fps", msUnit = "ms", lossUnit, brand = "Clue";
    private final String[] statLabels = new String[4], keyLabels = new String[4];
    private final String latencyLabel;

    private final float[] sparkLines = new float[FrameMeterStats.SPARK_POINTS * 4];

    // Published by the sampler thread
    private final Object lock = new Object();
    private final FrameMeterStats back = new FrameMeterStats(WINDOW);
    private final FrameMeterStats front = new FrameMeterStats(1);

    // Stream info set from the UI thread
    private int streamW, streamH;
    private String codec = "—";
    private char[] infoLabel = new char[0];
    private float targetFrameMs = 1000f / 60;
    private boolean hdr;
    private volatile float lossPct;
    private volatile float fallbackFps;
    private volatile float fallbackDecodeMs;
    private volatile float fallbackHostMs;

    private int style = COMPACT;
    private int corner = TOP_LEFT;
    private boolean shown;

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
        accent = context.getColor(R.color.clue_accent);
        ease = AnimationUtils.loadInterpolator(context, R.interpolator.clue_ease);

        Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);

        headPaint = text(medium, 12 * sp, DIM);
        headBoldPaint = text(bold, 12 * sp, TEXT);
        headBoldPaint.setLetterSpacing(0.02f);
        fpsPaint = text(bold, 44 * sp, TEXT);
        fpsPaint.setLetterSpacing(-0.02f);
        fpsUnitPaint = text(medium, 14 * sp, DIM);
        statLabelPaint = text(medium, 11 * sp, DIM);
        statLabelPaint.setLetterSpacing(0.06f);
        statValuePaint = text(bold, 15 * sp, TEXT);
        latValuePaint = text(bold, 13 * sp, TEXT);
        keyValuePaint = text(bold, 12 * sp, TEXT);
        compactPaint = text(medium, 13 * sp, TEXT);
        compactBoldPaint = text(bold, 13 * sp, TEXT);
        compactUnitPaint = text(regular, 13 * sp, DIM);

        linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setColor(accent);
        linePaint.setStrokeWidth(1.6f * dp);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        areaPaint.setColor(withAlpha(accent, 0.12f));
        budgetPaint = new Paint();
        budgetPaint.setColor(BUDGET);
        budgetPaint.setStrokeWidth(Math.max(1, dp));
        budgetPaint.setStyle(Paint.Style.STROKE);
        budgetPaint.setPathEffect(new DashPathEffect(new float[]{3 * dp, 3 * dp}, 0));
        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

        lossUnit = context.getString(R.string.clue_meter_loss_unit);
        statLabels[0] = context.getString(R.string.clue_meter_avg).toUpperCase();
        statLabels[1] = context.getString(R.string.clue_meter_low1).toUpperCase();
        statLabels[2] = context.getString(R.string.clue_meter_low01).toUpperCase();
        statLabels[3] = context.getString(R.string.clue_meter_loss).toUpperCase();
        keyLabels[0] = context.getString(R.string.clue_meter_network);
        keyLabels[1] = context.getString(R.string.clue_meter_pc);
        keyLabels[2] = context.getString(R.string.clue_meter_decode);
        keyLabels[3] = context.getString(R.string.clue_meter_display);
        latencyLabel = context.getString(R.string.clue_meter_latency).toUpperCase();
        hostLabels[0] = context.getString(R.string.clue_meter_host_cpu).toUpperCase();
        hostLabels[1] = context.getString(R.string.clue_meter_host_gpu).toUpperCase();
        hostLabels[2] = context.getString(R.string.clue_meter_host_gpu_temp).toUpperCase();
        hostLabels[3] = context.getString(R.string.clue_meter_host_encoder).toUpperCase();

        // Touches go to the stream underneath
        setClickable(false);
        setFocusable(false);
    }

    private static Paint text(Typeface tf, float size, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf);
        p.setTextSize(size);
        p.setColor(color);
        p.setFontFeatureSettings("tnum");
        return p;
    }

    static int withAlpha(int color, float alpha) {
        return (Math.round(255 * alpha) << 24) | (color & 0x00FFFFFF);
    }

    // ---------- stream info (UI thread, not per frame) ----------

    /** Stream parameters shown in the meter; call when the stream starts. */
    public void setStreamInfo(int width, int height, int fps, String codecName) {
        streamW = width;
        streamH = height;
        targetFrameMs = 1000f / Math.max(1, fps);
        if (codecName != null) codec = codecName;
        rebuildInfo();
    }

    public void setCodec(String codecName) {
        codec = codecName != null ? codecName : "—";
        rebuildInfo();
    }

    public void setHdr(boolean enabled) {
        hdr = enabled;
        rebuildInfo();
    }

    private void rebuildInfo() {
        infoLabel = (streamW + " x " + streamH + " · " + codec + " · " + (hdr ? "HDR" : "SDR")).toCharArray();
        postInvalidate();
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

    /**
     * UI thread: whether the full card has a row for the host's readings (the host of the stream
     * sends them). Changes the card's height, so it relays out.
     */
    public void setHostRow(boolean shown) {
        if (shown == hostRow) return;
        hostRow = shown;
        requestLayout();
        invalidate();
    }

    /**
     * The host's readings, about once a second from the host metrics thread (primitives only:
     * nothing is allocated). NaN means unavailable; the meter redraws them at its next sample.
     */
    public void setHostMetrics(float cpuPercent, float gpuPercent, float gpuTemperatureC, float encoderPercent) {
        hostCpu = cpuPercent;
        hostGpu = gpuPercent;
        hostTemp = gpuTemperatureC;
        hostEncoder = encoderPercent;
    }

    // ---------- style, position, show / hide ----------

    /** Compact pill or Full card; switching is instant, as in the mockup. */
    public void setStyle(int newStyle) {
        if (newStyle == style) return;
        style = newStyle;
        requestLayout();
        invalidate();
    }

    public int getStyle() {
        return style;
    }

    public void setCorner(int newCorner) {
        corner = newCorner;
        updatePivot();
    }

    /** How far the shadow reaches past the glass on each side, so the glass can sit 16dp in. */
    public int shadowPadLeft() {
        return Math.round(PAD_X * dp);
    }

    public int shadowPadTop() {
        return Math.round(PAD_T * dp);
    }

    public int shadowPadBottom() {
        return Math.round(PAD_B * dp);
    }

    /** Shows the meter (fade 180 ms + scale from 0.96 in 260 ms) and starts sampling. */
    public void show() {
        if (!shown) {
            shown = true;
            animate().cancel();
            if (getVisibility() != VISIBLE) {
                setAlpha(0f);
                setScaleX(0.96f);
                setScaleY(0.96f);
                setVisibility(VISIBLE);
            }
            updatePivot();
            animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(ease).withLayer().start();
            fade(1f, null);
        }
        startSampling();
    }

    /** Hides it the same way and stops sampling. */
    public void hide() {
        stopSampling();
        if (!shown) {
            return;
        }
        shown = false;
        animate().cancel();
        animate().scaleX(0.96f).scaleY(0.96f).setDuration(260).setInterpolator(ease).start();
        fade(0f, () -> {
            if (!shown) setVisibility(GONE);
        });
    }

    private android.animation.ObjectAnimator fader;

    // Opacity on its own linear 180 ms timeline, the scale on the 260 ms ease (mockup timings)
    private void fade(float to, Runnable end) {
        if (fader != null) fader.cancel();
        fader = android.animation.ObjectAnimator.ofFloat(this, View.ALPHA, getAlpha(), to);
        fader.setDuration(180);
        fader.setInterpolator(new LinearInterpolator());
        if (end != null) {
            fader.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override
                public void onAnimationCancel(android.animation.Animator a) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(android.animation.Animator a) {
                    if (!cancelled) end.run();
                }
            });
        }
        fader.start();
    }

    private void updatePivot() {
        float px = PAD_X * dp, py = PAD_T * dp;
        float w = (style == FULL ? FULL_W : COMPACT_MAX_W) * dp, h = (style == FULL ? fullH() : COMPACT_H) * dp;
        setPivotX(corner == TOP_RIGHT ? px + w : px);
        setPivotY(corner == BOTTOM_LEFT ? py + h : py);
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

    // ---------- layout and chrome ----------

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float w = style == FULL ? FULL_W : COMPACT_MAX_W, h = style == FULL ? fullH() : COMPACT_H;
        setMeasuredDimension(Math.round((w + 2 * PAD_X) * dp), Math.round((h + PAD_T + PAD_B) * dp));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        updatePivot();
    }

    private Bitmap chrome() {
        if (style == FULL) {
            if (hostRow) {
                if (fullHostChrome == null) fullHostChrome = buildChrome(FULL_W, fullH(), 16);
                return fullHostChrome;
            }
            if (fullChrome == null) fullChrome = buildChrome(FULL_W, FULL_H, 16);
            return fullChrome;
        }
        if (compactChrome == null) compactChrome = buildChrome(COMPACT_MAX_W, COMPACT_H, COMPACT_H / 2);
        return compactChrome;
    }

    /** The glass: fill, shadow (0 10dp 32dp black 45%) and a 1dp light edge, drawn once. */
    private Bitmap buildChrome(float wDp, float hDp, float radiusDp) {
        int bw = Math.round((wDp + 2 * PAD_X) * dp), bh = Math.round((hDp + PAD_T + PAD_B) * dp);
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        RectF g = new RectF(PAD_X * dp, PAD_T * dp, (PAD_X + wDp) * dp, (PAD_T + hDp) * dp);
        float rad = radiusDp * dp;
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(0xFF000000);
        shadow.setShadowLayer(SHADOW_BLUR * dp, 0, SHADOW_DY * dp, SHADOW);
        // The shadow is drawn under an opaque shape, then the shape is cut out so only the
        // translucent glass covers the stream there
        c.drawRoundRect(g, rad, rad, shadow);
        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
        c.drawRoundRect(g, rad, rad, clear);
        Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        glass.setColor(GLASS);
        c.drawRoundRect(g, rad, rad, glass);
        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        edge.setStyle(Paint.Style.STROKE);
        float line = Math.max(1f, dp);
        edge.setStrokeWidth(line);
        edge.setColor(EDGE);
        g.inset(line / 2, line / 2);
        c.drawRoundRect(g, rad - line / 2, rad - line / 2, edge);
        return b;
    }

    // ---------- drawing ----------

    // Per-draw numbers, read under the lock
    private float dFps, dLow1, dLow01, dAvgFps, dNet, dHost, dDec, dDisp, dLatency;
    private int dSparkCount;

    @Override
    protected void onDraw(Canvas c) {
        synchronized (lock) {
            boolean traced = front.hasData();
            dFps = traced ? front.fps() : fallbackFps;
            dLow1 = front.low1Fps();
            dLow01 = front.low01Fps();
            float avgMs = traced ? front.avgFrameMs() : 0;
            dAvgFps = avgMs > 0 ? 1000f / avgMs : dFps;
            dNet = front.netMs();
            dHost = front.hostMs() > 0 ? front.hostMs() : fallbackHostMs;
            dDec = front.decodeMs() > 0 ? front.decodeMs() : fallbackDecodeMs;
            dDisp = front.toPresentMs();
            dSparkCount = front.sparkCount();
            if (style == FULL) buildSpark();
        }
        dLatency = Math.max(0, dNet) + Math.max(0, dHost) + Math.max(0, dDec) + Math.max(0, dDisp);
        boolean warn = lossPct > 0 || dLatency > WARN_LATENCY_MS;
        if (style == FULL) {
            drawFull(c, warn);
        } else {
            drawCompact(c, warn);
        }
    }

    private float compactWidth() {
        // 12 + dot 8 + 10 + fps + 10 + sep + 10 + ms + 10 + sep + 10 + loss + 14
        float w = 12 * dp + 8 * dp;
        w += 10 * dp + numberWidth(Math.round(dFps), 0, compactBoldPaint) + 3 * dp + compactUnitPaint.measureText(fpsUnit);
        w += 10 * dp + Math.max(1, dp) + 10 * dp + numberWidth(dLatency, 1, compactBoldPaint) + 3 * dp + compactUnitPaint.measureText(msUnit);
        w += 10 * dp + Math.max(1, dp) + 10 * dp + numberWidth(lossPct, 1, compactBoldPaint) + 3 * dp + compactUnitPaint.measureText(lossUnit);
        return w + 14 * dp;
    }

    private float numberWidth(float v, int decimals, Paint p) {
        int len = Fmt.fixed(buf, v, decimals);
        return p.measureText(buf, 0, len);
    }

    private void drawCompact(Canvas c, boolean warn) {
        Bitmap chrome = chrome();
        float ox = PAD_X * dp, oy = PAD_T * dp;
        int cw = Math.round(compactWidth());
        // At the top right the pill grows leftwards from the right edge
        c.save();
        c.translate(corner == TOP_RIGHT ? COMPACT_MAX_W * dp - cw : 0, 0);
        // The cached pill is COMPACT_MAX_W wide: draw its left part, then its right end, so the
        // pill hugs the text (the columns in between are identical)
        int bw = chrome.getWidth(), bh = chrome.getHeight();
        int padX = Math.round(ox);
        int split = padX + Math.round(COMPACT_H / 2 * dp);
        int right = padX + Math.max(cw, Math.round(COMPACT_H * dp)) + padX; // dst right incl. shadow
        int leftW = Math.min(split, right / 2);
        src.set(0, 0, leftW, bh);
        dst.set(0, 0, leftW, bh);
        c.drawBitmap(chrome, src, dst, bitmapPaint);
        src.set(bw - (right - leftW), 0, bw, bh);
        dst.set(leftW, 0, right, bh);
        c.drawBitmap(chrome, src, dst, bitmapPaint);

        float cy = oy + COMPACT_H / 2 * dp;
        float base = cy - (compactBoldPaint.ascent() + compactBoldPaint.descent()) / 2;
        float x = ox + 12 * dp;
        drawDot(c, x + 4 * dp, cy, warn);
        x += 8 * dp + 10 * dp;
        x = drawValue(c, Math.round(dFps), 0, fpsUnit, x, base);
        x = drawSep(c, x, cy);
        x = drawValue(c, dLatency, 1, msUnit, x, base);
        x = drawSep(c, x, cy);
        drawValue(c, lossPct, 1, lossUnit, x, base);
        c.restore();
    }

    private float drawValue(Canvas c, float v, int decimals, String unit, float x, float base) {
        int len = Fmt.fixed(buf, v, decimals);
        c.drawText(buf, 0, len, x, base, compactBoldPaint);
        x += compactBoldPaint.measureText(buf, 0, len) + 3 * dp;
        c.drawText(unit, x, base, compactUnitPaint);
        return x + compactUnitPaint.measureText(unit);
    }

    private float drawSep(Canvas c, float x, float cy) {
        x += 10 * dp;
        fillPaint.setColor(SEP);
        float w = Math.max(1, dp);
        c.drawRect(x, cy - 6 * dp, x + w, cy + 6 * dp, fillPaint);
        return x + w + 10 * dp;
    }

    // 8dp dot with a 3dp halo at 18%
    private void drawDot(Canvas c, float cx, float cy, boolean warn) {
        int color = warn ? WARN : accent;
        fillPaint.setColor(withAlpha(color, 0.18f));
        c.drawCircle(cx, cy, 7 * dp, fillPaint);
        fillPaint.setColor(color);
        c.drawCircle(cx, cy, 4 * dp, fillPaint);
    }

    private void drawFull(Canvas c, boolean warn) {
        c.drawBitmap(chrome(), 0, 0, bitmapPaint);
        float ox = PAD_X * dp, oy = PAD_T * dp;
        float left = ox + 14 * dp, right = ox + (FULL_W - 14) * dp;

        // Header: dot, Clue, clock ... format
        long now = System.currentTimeMillis();
        if (now >= nextClockMs) updateClock(now);
        float headCy = oy + 20 * dp;
        float headBase = headCy - (headPaint.ascent() + headPaint.descent()) / 2;
        drawDot(c, left + 4 * dp, headCy, warn);
        float x = left + 8 * dp + 8 * dp;
        c.drawText(brand, x, headBase, headBoldPaint);
        x += headBoldPaint.measureText(brand) + 8 * dp;
        c.drawText(clock, 0, clockLen, x, headBase, headPaint);
        if (infoLabel.length > 0) {
            float w = headPaint.measureText(infoLabel, 0, infoLabel.length);
            c.drawText(infoLabel, 0, infoLabel.length, right - w, headBase, headPaint);
        }

        // fps and the frame-time line
        float mainTop = oy + 36 * dp, mainBottom = oy + 76 * dp;
        int len = Fmt.fixed(buf, Math.round(dFps), 0);
        float fpsBase = mainBottom - 3 * dp;
        c.drawText(buf, 0, len, left, fpsBase, fpsPaint);
        float fpsEnd = left + fpsPaint.measureText(buf, 0, len) + 3 * dp;
        c.drawText(fpsUnit, fpsEnd, fpsBase, fpsUnitPaint);
        float sparkLeft = fpsEnd + fpsUnitPaint.measureText(fpsUnit) + 14 * dp;
        sparkL = sparkLeft;
        sparkR = right;
        sparkT = mainTop;
        sparkB = mainBottom;
        float budgetY = mainBottom - (mainBottom - mainTop) * 0.5f;
        c.drawLine(sparkLeft, budgetY, right, budgetY, budgetPaint);
        if (dSparkCount >= 2) {
            layoutSpark();
            c.drawPath(area, areaPaint);
            c.drawLines(sparkLines, 0, (dSparkCount - 1) * 4, linePaint);
        }

        // Avg, 1% low, 0.1% low, loss
        float colW = (right - left - 3 * 4 * dp) / 4;
        float labelBase = oy + 96 * dp, valueBase = oy + 114 * dp;
        for (int i = 0; i < 4; i++) {
            float cx = left + i * (colW + 4 * dp);
            c.drawText(statLabels[i], cx, labelBase, statLabelPaint);
            float v;
            int decimals;
            switch (i) {
                case 0: v = dAvgFps; decimals = 1; break;
                case 1: v = Math.round(dLow1); decimals = 0; break;
                case 2: v = Math.round(dLow01); decimals = 0; break;
                default: v = lossPct; decimals = 1; break;
            }
            if (v <= 0 && i < 3) {
                buf[0] = '—';
                len = 1;
            } else {
                len = Fmt.fixed(buf, v, decimals);
                if (i == 3) buf[len++] = '%';
            }
            c.drawText(buf, 0, len, cx, valueBase, statValuePaint);
        }

        // Latency: total, segmented bar, legend
        float latBase = oy + 142 * dp;
        c.drawText(latencyLabel, left, latBase, statLabelPaint);
        len = Fmt.fixed(buf, dLatency, 1);
        buf[len++] = ' ';
        buf[len++] = 'm';
        buf[len++] = 's';
        c.drawText(buf, 0, len, right - latValuePaint.measureText(buf, 0, len), latBase, latValuePaint);

        float barTop = oy + 153 * dp, barBottom = barTop + 8 * dp, gap = 2 * dp;
        float total = dLatency > 0 ? dLatency : 1;
        float usable = right - left - 3 * gap;
        c.save();
        r.set(left, barTop, right, barBottom);
        fillPaint.setColor(0x14FFFFFF);
        c.drawRoundRect(r, 4 * dp, 4 * dp, fillPaint);
        if (dLatency > 0) {
            float bx = left;
            bx = segment(c, bx, usable * Math.max(0, dNet) / total, barTop, barBottom, accent, gap);
            bx = segment(c, bx, usable * Math.max(0, dHost) / total, barTop, barBottom, SEG_PC, gap);
            bx = segment(c, bx, usable * Math.max(0, dDec) / total, barTop, barBottom, SEG_DEC, gap);
            segment(c, bx, usable * Math.max(0, dDisp) / total, barTop, barBottom, SEG_DISP, gap);
        }
        c.restore();

        float keyW = (right - left - 3 * 6 * dp) / 4;
        float keyTop = oy + 170 * dp, keyBase = oy + 178 * dp, keyValBase = oy + 193 * dp;
        for (int i = 0; i < 4; i++) {
            float kx = left + i * (keyW + 6 * dp);
            fillPaint.setColor(i == 0 ? accent : i == 1 ? SEG_PC : i == 2 ? SEG_DEC : SEG_DISP);
            r.set(kx, keyTop, kx + 8 * dp, keyTop + 8 * dp);
            c.drawRoundRect(r, 2 * dp, 2 * dp, fillPaint);
            c.drawText(keyLabels[i], kx + 13 * dp, keyBase, statLabelPaint);
            float v = i == 0 ? dNet : i == 1 ? dHost : i == 2 ? dDec : dDisp;
            if (v <= 0) {
                buf[0] = '—';
                len = 1;
            } else {
                len = Fmt.fixed(buf, v, 1);
            }
            c.drawText(buf, 0, len, kx + 13 * dp, keyValBase, keyValuePaint);
        }

        if (hostRow) {
            drawHostRow(c, left, right, oy + FULL_H);
        }
    }

    private float fullH() {
        return hostRow ? FULL_H + HOST_ROW_H : FULL_H;
    }

    // The host's readings under the latency key, in the stat columns' style: CPU, GPU, GPU
    // temperature and encoder load; a dash when the host has none
    private void drawHostRow(Canvas c, float left, float right, float top) {
        float colW = (right - left - 3 * 4 * dp) / 4;
        float labelBase = top + 4 * dp, valueBase = top + 22 * dp;
        for (int i = 0; i < 4; i++) {
            float cx = left + i * (colW + 4 * dp);
            c.drawText(hostLabels[i], cx, labelBase, statLabelPaint);
            float v = i == 0 ? hostCpu : i == 1 ? hostGpu : i == 2 ? hostTemp : hostEncoder;
            int len;
            if (Float.isNaN(v)) {
                buf[0] = '—';
                len = 1;
            } else {
                len = Fmt.fixed(buf, Math.round(v), 0);
                if (i == 2) {
                    buf[len++] = '°';
                    buf[len++] = 'C';
                } else {
                    buf[len++] = '%';
                }
            }
            c.drawText(buf, 0, len, cx, valueBase, keyValuePaint);
        }
    }

    // One bar segment with rounded outer ends (the bar's 4dp corners), 2dp gaps between
    private float segment(Canvas c, float x, float w, float top, float bottom, int color, float gap) {
        if (w <= 0) return x;
        fillPaint.setColor(color);
        r.set(x, top, x + w, bottom);
        c.drawRoundRect(r, Math.min(4 * dp, w / 2), 4 * dp, fillPaint);
        return x + w + gap;
    }

    private float sparkL, sparkR, sparkT, sparkB;
    private final float[] sparkMs = new float[FrameMeterStats.SPARK_POINTS];

    /** Copies the frame times out of the front buffer (caller holds the lock). */
    private void buildSpark() {
        int n = Math.min(dSparkCount, sparkMs.length);
        for (int i = 0; i < n; i++) {
            sparkMs[i] = front.spark(i);
        }
    }

    /** The line as segments and the area under it, newest frame on the right. */
    private void layoutSpark() {
        int n = dSparkCount;
        float span = 2 * targetFrameMs; // target at half height, twice the target at the top
        float step = (sparkR - sparkL) / (FrameMeterStats.SPARK_POINTS - 1);
        float x0 = sparkR - (n - 1) * step;
        area.rewind();
        area.moveTo(x0, sparkB);
        float prevX = x0, prevY = y(sparkMs[0], span);
        area.lineTo(prevX, prevY);
        for (int i = 1; i < n; i++) {
            float x = x0 + i * step, yy = y(sparkMs[i], span);
            int k = (i - 1) * 4;
            sparkLines[k] = prevX;
            sparkLines[k + 1] = prevY;
            sparkLines[k + 2] = x;
            sparkLines[k + 3] = yy;
            area.lineTo(x, yy);
            prevX = x;
            prevY = yy;
        }
        area.lineTo(prevX, sparkB);
        area.close();
    }

    private float y(float ms, float span) {
        float f = Math.min(1f, Math.max(0f, ms / span));
        return sparkB - (sparkB - sparkT) * f;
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
        if (h >= 10) clock[i++] = (char) ('0' + h / 10);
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
