package com.clue.ui;

import android.animation.AnimatorInflater;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import com.limelight.R;

/**
 * CLUE: shared tokens and small builders for the redesigned launcher (design/mockups/shared/clue.css).
 * Colours keep the mockups' token names; sizes are in dp, as the mockups are (1 CSS px = 1 dp).
 * UI only: none of this runs on a stream's hot path.
 */
public final class ClueUi {

    /**
     * The system's animator duration scale (developer options; 0 when animations are off).
     * ValueAnimator.getDurationScale() is API 33; below it the setting is read directly.
     */
    public static float durationScale(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            return ValueAnimator.getDurationScale();
        }
        return android.provider.Settings.Global.getFloat(c.getContentResolver(),
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    public static final int BG = 0xFF0A0B0D;
    public static final int RAIL_BG = 0xFF0E1013;
    public static final int SURFACE = 0xFF121417;
    public static final int SURFACE_RAISED = 0xFF1A1D22;
    public static final int SURFACE_PRESSED = 0xFF22262C;
    public static final int STROKE = 0xFF262A31;
    public static final int LINE2 = 0xFF343A43;
    public static final int TEXT = 0xFFF2F4F7;
    public static final int TEXT_DIM = 0xFF9AA3AF;
    public static final int SET_ICON = 0xFFC9CED6;
    public static final int ACCENT = 0xFF3DDC97;
    public static final int ACCENT_DARK = 0xFF25B576;
    public static final int ACCENT_FOCUS_A = 0xFF5CE6AA;
    public static final int ACCENT_FOCUS_B = 0xFF2FCB86;
    public static final int INK = 0xFF04170E;
    public static final int SET_NAVY = 0xFF0E3324;
    public static final int DANGER = 0xFFFF8A80;
    public static final int ONLINE = 0xFF3DDC97;
    public static final int DESKTOP = 0xFF1BC6D4;
    public static final int DESKTOP_DARK = 0xFF0E9FB3;
    public static final int DESKTOP_FOCUS_A = 0xFF44D6E2;
    public static final int DESKTOP_FOCUS_B = 0xFF16B2C6;
    public static final int DESKTOP_INK = 0xFF02191C;
    public static final int XBOX_A = 0xFF169C16;
    public static final int XBOX_B = 0xFF107C10;
    public static final int XBOX_FOCUS_A = 0xFF1FA81F;
    public static final int XBOX_FOCUS_B = 0xFF128A12;
    public static final int PC_ART_A = 0xFF22405F;
    public static final int PC_ART_B = 0xFF141B25;
    /** White at 5%: the wash under a focused control that is not the current one. */
    public static final int WHITE_5 = 0x0DFFFFFF;

    /** clue_ease, cubic-bezier(0.2, 0.8, 0.2, 1). */
    public static final PathInterpolator EASE = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);

    private ClueUi() {
    }

    public static int alpha(int color, float a) {
        return (Math.round(a * 255) << 24) | (color & 0x00FFFFFF);
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static float dpf(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** A rounded rectangle; the stroke is drawn inside the bounds (a CSS inset box-shadow ring). */
    public static GradientDrawable round(int fill, float radiusPx, int strokeColor, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    /** A diagonal gradient (CSS linear-gradient(135deg, a, b)). */
    public static GradientDrawable gradient(int a, int b, float radiusPx) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{a, b});
        d.setCornerRadius(radiusPx);
        return d;
    }

    /**
     * Focus / press states that crossfade (M4): pressed, then focused (selected-and-focused first
     * when given), then rest. {@code enterMs}/{@code exitMs} are the fades.
     */
    public static StateListDrawable states(Drawable rest, Drawable focused, Drawable pressed, int enterMs, int exitMs) {
        return states(rest, focused, null, pressed, enterMs, exitMs);
    }

    public static StateListDrawable states(Drawable rest, Drawable focused, Drawable selectedFocused, Drawable pressed,
                                           int enterMs, int exitMs) {
        StateListDrawable s = new StateListDrawable();
        if (pressed != null) {
            s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        }
        if (selectedFocused != null) {
            s.addState(new int[]{android.R.attr.state_focused, android.R.attr.state_selected}, selectedFocused);
        }
        if (focused != null) {
            s.addState(new int[]{android.R.attr.state_focused}, focused);
        }
        s.addState(new int[]{}, rest != null ? rest : new ColorDrawable(0));
        s.setEnterFadeDuration(enterMs);
        s.setExitFadeDuration(exitMs);
        return s;
    }

    /** box-btn: the host chip and round icon buttons (clue_host_chip_bg). */
    public static StateListDrawable boxButton(Context c) {
        float r = dpf(c, 10);
        int line = dp(c, 1), ring = dp(c, 2);
        return states(round(RAIL_BG, r, LINE2, line), round(SURFACE_RAISED, r, ACCENT, ring),
                round(SURFACE_PRESSED, r, LINE2, line), 160, 160);
    }

    /** A boxButton lit in the accent: a 14% accent fill and a 55% accent line, the full ring focused. */
    public static StateListDrawable litBoxButton(Context c) {
        float r = dpf(c, 10);
        int line = dp(c, 1), ring = dp(c, 2);
        return states(round(alpha(ACCENT, 0.14f), r, alpha(ACCENT, 0.55f), line), round(alpha(ACCENT, 0.24f), r, ACCENT, ring),
                round(alpha(ACCENT, 0.32f), r, ACCENT, line), 160, 160);
    }

    /** btn-secondary: dark 90% box, 1dp line; focused raised with the accent ring. */
    public static StateListDrawable secondaryButton(Context c) {
        float r = dpf(c, 12);
        return states(round(0xE60E1013, r, LINE2, dp(c, 1)), round(SURFACE_RAISED, r, ACCENT, dp(c, 2)),
                round(SURFACE_PRESSED, r, ACCENT, dp(c, 2)), 120, 120);
    }

    /**
     * The launch buttons' gradients: primary (accent), Desktop (turquoise), Xbox (green). Focused gets
     * the lighter gradient with a 2dp white ring.
     */
    public static StateListDrawable gradientButton(Context c, int a, int b, int fa, int fb, float radiusDp) {
        float r = dpf(c, radiusDp);
        GradientDrawable focused = gradient(fa, fb, r);
        focused.setStroke(dp(c, 2), TEXT);
        return states(gradient(a, b, r), focused, gradient(a, b, r), 120, 120);
    }

    public static void press(View v) {
        v.setStateListAnimator(AnimatorInflater.loadStateListAnimator(v.getContext(), R.animator.clue_press));
        FocusRoom.setLift(v, 1.02f);
    }

    public static void pressPrimary(View v) {
        v.setStateListAnimator(AnimatorInflater.loadStateListAnimator(v.getContext(), R.animator.clue_press_primary));
        FocusRoom.setLift(v, 1.02f);
    }

    public static void pressSubtle(View v) {
        v.setStateListAnimator(AnimatorInflater.loadStateListAnimator(v.getContext(), R.animator.clue_press_subtle));
        FocusRoom.setLift(v, 1f); // no lift when focused
    }

    public static TextView text(Context c, float sp, int color, int weight) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(font(weight));
        return t;
    }

    /** 400, 500 or 700, as the mockups' Roboto weights. */
    public static Typeface font(int weight) {
        if (weight >= 700) {
            return Typeface.create("sans-serif", Typeface.BOLD);
        }
        if (weight >= 500) {
            return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        }
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    /** section-label: 13sp bold, 0.18em tracking, upper case, dim. */
    public static TextView sectionLabel(Context c, CharSequence s) {
        TextView t = text(c, 13, TEXT_DIM, 700);
        t.setLetterSpacing(0.18f);
        t.setAllCaps(true);
        t.setText(s);
        return t;
    }

    public static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Animates a text colour (and an optional icon tint) to {@code to}, as the CSS colour transitions. */
    public static void tint(final TextView t, final ImageView icon, int to, int ms) {
        Object tag = t.getTag(R.id.clue_qm_tint);
        if (tag instanceof ValueAnimator) {
            ((ValueAnimator) tag).cancel();
        }
        int from = t.getCurrentTextColor();
        if (from == to) {
            if (icon != null) {
                icon.setImageTintList(android.content.res.ColorStateList.valueOf(to));
            }
            return;
        }
        if (ms <= 0) {
            t.setTextColor(to);
            if (icon != null) {
                icon.setImageTintList(android.content.res.ColorStateList.valueOf(to));
            }
            return;
        }
        ValueAnimator a = ValueAnimator.ofArgb(from, to);
        a.setDuration(ms);
        a.addUpdateListener(v -> {
            int col = (int) v.getAnimatedValue();
            t.setTextColor(col);
            if (icon != null) {
                icon.setImageTintList(android.content.res.ColorStateList.valueOf(col));
            }
        });
        t.setTag(R.id.clue_qm_tint, a);
        a.start();
    }

    /** A view swapped in: fades in rising {@code riseDp} (M8 pages 300ms / 12dp; hero 220ms / 6dp). */
    public static void riseIn(View v, float riseDp, int ms) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(dpf(v.getContext(), riseDp));
        v.animate().alpha(1f).translationY(0f).setDuration(ms).setInterpolator(EASE).start();
    }

    /**
     * A slow pulse (alpha 1 to 0.35 and back, 900 ms each way) while {@code v} is on screen, for a
     * state still being found out (the PC chip's dot while Clue checks whether the PC is on). It
     * runs only while the view is attached. The returned stop ends it and restores the alpha.
     */
    public static Runnable breathe(View v) {
        ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.35f);
        a.setDuration(900);
        a.setRepeatMode(ValueAnimator.REVERSE);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setInterpolator(EASE);
        View.OnAttachStateChangeListener l = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                a.start();
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                a.cancel();
            }
        };
        v.addOnAttachStateChangeListener(l);
        if (v.isAttachedToWindow()) {
            a.start();
        }
        return () -> {
            v.removeOnAttachStateChangeListener(l);
            a.cancel();
            v.setAlpha(1f);
        };
    }
}
