package com.limelight.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import com.limelight.R;
import com.limelight.utils.HelpLauncher;

// CLUE: wires the shared icon rail (clue_rail.xml) the same way on every screen: the current
// page is selected, the page buttons call back, and Help is always there (except on Fire TV,
// whose remote can't navigate the wiki; upstream hid it there for the Amazon review).
// The rail has Library and Settings; hosts are picked from the chip at the top right.
//
// Library and Settings are separate activities, but moving between them from the rail looks
// like DroidDeck's single screen: the rail never moves. The switch has no window animation and
// both screens draw the same rail in the same place; the pill starts gliding on the tap and the
// next screen carries the same glide on (the springs are a function of time, so it picks up
// where the last frame left off). Only the page beside the rail fades through the background:
// out in 90 ms, then in over 300 ms rising 12dp, like DroidDeck's page content.
public final class ClueRail {
    public interface Listener {
        void onTab(int tab);
    }

    private static final long OUT_MS = 90;
    private static final long IN_MS = 300;
    private static final float RISE_DP = 12;

    // The page the rail is leaving, and when the tap was (uptime), for the next screen's glide
    private static int leavingTab = -1;
    private static long leavingAt;

    private ClueRail() {
    }

    private static int idFor(int tab) {
        return tab == LauncherUi.TAB_SETTINGS ? R.id.tab_settings : R.id.tab_library;
    }

    public static void setup(final Activity activity, final int activeTab, final Listener listener) {
        final ClueRailView rail = activity.findViewById(R.id.clue_rail);
        for (int tab : new int[]{LauncherUi.TAB_LIBRARY, LauncherUi.TAB_SETTINGS}) {
            View view = activity.findViewById(idFor(tab));
            view.setSelected(tab == activeTab);
            view.setOnClickListener(v -> {
                if (tab == activeTab) {
                    listener.onTab(tab);
                }
                else {
                    leave(activity, activeTab, tab, () -> listener.onTab(tab));
                }
            });
        }
        rail.select(activity.findViewById(idFor(activeTab)));
        rail.activeTab = activeTab;
        View help = activity.findViewById(R.id.action_help);
        if (activity.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
            help.setVisibility(View.GONE);
        }
        else {
            help.setOnClickListener(v -> HelpLauncher.launchSetupGuide(activity));
        }
        // The veil over the page (not the rail) that the page fades through. A screen opened from
        // the rail starts veiled so its first frame already matches the one before it.
        rail.veil = addVeil(activity, rail);
        if (leavingTab >= 0 && leavingTab != activeTab) {
            rail.veil.setAlpha(1f);
            rail.veil.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Moves to another rail page: the pill glides, the page fades out, then {@code go} opens the
     * other screen without a window animation.
     */
    public static void leave(final Activity activity, int fromTab, int toTab, final Runnable go) {
        final ClueRailView rail = activity.findViewById(R.id.clue_rail);
        if (rail == null || rail.leaving) {
            return;
        }
        rail.leaving = true;
        leavingTab = fromTab;
        leavingAt = SystemClock.uptimeMillis();
        rail.glide(activity.findViewById(idFor(fromTab)), activity.findViewById(idFor(toTab)), 0);
        final View veil = rail.veil;
        veil.animate().cancel();
        veil.setVisibility(View.VISIBLE);
        veil.animate().alpha(1f).setDuration(OUT_MS).setInterpolator(null).withEndAction(() -> {
            go.run();
            activity.overridePendingTransition(0, 0);
            rail.leaving = false;
        }).start();
    }

    /**
     * From the screen's onResume: if the page is veiled (it is coming back, or was just opened
     * from the rail), the pill finishes its glide and the page fades in rising.
     */
    public static void onResume(Activity activity) {
        final ClueRailView rail = activity.findViewById(R.id.clue_rail);
        if (rail == null || rail.veil == null) {
            return;
        }
        rail.leaving = false;
        final int from = leavingTab;
        final long at = leavingAt;
        leavingTab = -1;
        if (rail.veil.getVisibility() != View.VISIBLE) {
            return;
        }
        if (from >= 0 && from != rail.activeTab) {
            final View fromView = activity.findViewById(idFor(from));
            final View toView = activity.findViewById(idFor(rail.activeTab));
            whenLaidOut(rail, () -> rail.glide(fromView, toView,
                    (SystemClock.uptimeMillis() - at) / Math.max(0.01f, durationScale())));
        }
        final View veil = rail.veil;
        veil.animate().cancel();
        veil.animate().alpha(0f).setDuration(IN_MS).setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f))
                .withEndAction(() -> veil.setVisibility(View.GONE)).start();
        // The page rises a little as it appears (the rail and the background art stay put)
        float rise = RISE_DP * activity.getResources().getDisplayMetrics().density;
        ViewGroup row = (ViewGroup) rail.getParent();
        for (int i = 0; i < row.getChildCount(); i++) {
            View page = row.getChildAt(i);
            if (page == rail) {
                continue;
            }
            page.animate().cancel();
            page.setTranslationY(rise);
            page.animate().translationY(0f).setDuration(IN_MS)
                    .setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f)).start();
        }
    }

    private static float durationScale() {
        return android.os.Build.VERSION.SDK_INT >= 26 ? ValueAnimator.getDurationScale() : 1f;
    }

    private static void whenLaidOut(final View view, final Runnable then) {
        if (view.isLaidOut()) {
            then.run();
            return;
        }
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                then.run();
                return true;
            }
        });
    }

    // A plain background view over everything right of the rail, in the window's top layer
    private static View addVeil(Activity activity, final View rail) {
        final View veil = new View(activity);
        veil.setBackgroundColor(activity.getColor(R.color.clue_launcher_bg));
        veil.setAlpha(0f);
        veil.setVisibility(View.GONE);
        veil.setClickable(false);
        veil.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.leftMargin = activity.getResources().getDimensionPixelSize(R.dimen.clue_home_rail_width);
        ((ViewGroup) activity.getWindow().getDecorView()).addView(veil, lp);
        // Keep it exactly beside the rail, wherever the window puts the rail
        final int[] at = new int[2];
        rail.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            rail.getLocationInWindow(at);
            int left = at[0] + rail.getWidth();
            if (lp.leftMargin != left) {
                lp.leftMargin = left;
                veil.setLayoutParams(lp);
            }
        });
        return veil;
    }

    // D-pad right from any rail item goes to {@code id}
    public static void setNextFocusRight(Activity activity, int id) {
        activity.findViewById(R.id.tab_library).setNextFocusRightId(id);
        activity.findViewById(R.id.tab_settings).setNextFocusRightId(id);
        activity.findViewById(R.id.action_help).setNextFocusRightId(id);
    }

    public static int tabId(int tab) {
        return idFor(tab);
    }
}
