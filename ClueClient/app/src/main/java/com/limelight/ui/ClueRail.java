package com.limelight.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;

import com.limelight.R;
import com.limelight.utils.HelpLauncher;

import java.lang.ref.WeakReference;

// CLUE: wires the shared icon rail (clue_rail.xml) the same way on every screen: the current
// page is selected, the page buttons call back, and Help is always there (except on Fire TV,
// whose remote can't navigate the wiki; upstream hid it there for the Amazon review).
// The rail has Library and Settings; hosts are picked from the chip at the top right.
//
// Library and Settings are separate activities, but moving between them from the rail looks
// like DroidDeck's single screen: the rail never moves and the content area is never empty.
// Settings is a translucent window opened over the Library, so the Library stays alive and
// drawn underneath it. Both draw the same rail in the same place, and the switch has no window
// animation:
// - Library to Settings: the Settings page fades in over the Library page, rising 12dp.
// - Settings to Library: the Settings page fades out over the Library page, which rises 12dp;
//   then Settings closes.
// The pill starts gliding on the tap, and the next screen carries the same glide on (the
// springs are a function of time, so it picks up where the last frame left off).
public final class ClueRail {
    public interface Listener {
        void onTab(int tab);
    }

    private static final long FADE_MS = 300;
    private static final float RISE_DP = 12;
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);

    // The page the rail is leaving, and when the tap was (uptime), for the next screen's glide
    private static int leavingTab = -1;
    private static long leavingAt;
    // The rail of the Library under Settings, so its page can rise as Settings fades away
    private static WeakReference<ClueRailView> railBelow = new WeakReference<>(null);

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
        // A screen opened from the rail starts with its page hidden, so its first frame shows
        // the screen below it (with the same rail) and the page fades in from there
        if (leavingTab >= 0 && leavingTab != activeTab) {
            rail.entering = true;
            forPages(rail, page -> page.setAlpha(0f));
        }
    }

    /**
     * Moves to another rail page: the pill glides, then {@code go} opens the other screen
     * without a window animation. Leaving Settings for the Library under it, the Settings page
     * first fades out over the Library.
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
        if (toTab == LauncherUi.TAB_SETTINGS) {
            // Settings opens over this page and fades in over it
            railBelow = new WeakReference<>(rail);
            go.run();
            activity.overridePendingTransition(0, 0);
            return;
        }
        // The Library under this window rises while this page fades away over it
        ClueRailView below = railBelow.get();
        if (below != null && below.isAttachedToWindow() && below.activeTab == toTab) {
            rise(below);
        }
        final View[] last = new View[1];
        forPages(rail, page -> last[0] = page);
        forPages(rail, page -> {
            page.animate().cancel();
            page.animate().alpha(0f).setDuration(FADE_MS).setInterpolator(EASE).withEndAction(page == last[0] ? () -> {
                go.run();
                activity.overridePendingTransition(0, 0);
            } : null).start();
        });
    }

    /**
     * From the screen's onResume: if it was just opened from the rail or came back to, the pill
     * finishes its glide; a screen just opened fades its page in, rising.
     */
    public static void onResume(Activity activity) {
        final ClueRailView rail = activity.findViewById(R.id.clue_rail);
        if (rail == null) {
            return;
        }
        rail.leaving = false;
        final int from = leavingTab;
        final long at = leavingAt;
        leavingTab = -1;
        if (from >= 0 && from != rail.activeTab) {
            final View fromView = activity.findViewById(idFor(from));
            final View toView = activity.findViewById(idFor(rail.activeTab));
            whenLaidOut(rail, () -> rail.glide(fromView, toView,
                    (SystemClock.uptimeMillis() - at) / Math.max(0.01f, durationScale())));
        }
        if (rail.entering) {
            rail.entering = false;
            forPages(rail, page -> {
                page.animate().cancel();
                page.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(EASE).start();
            });
            rise(rail);
        }
        else {
            // Back on a page that was left (or cut short): make sure it is fully shown
            forPages(rail, page -> {
                page.setAlpha(1f);
            });
        }
    }

    // The pages beside the rail rise a little (the rail and the background art stay put)
    private static void rise(ClueRailView rail) {
        final float rise = RISE_DP * rail.getResources().getDisplayMetrics().density;
        forPages(rail, page -> {
            page.setTranslationY(rise);
            page.animate().translationY(0f).setDuration(FADE_MS).setInterpolator(EASE).start();
        });
    }

    private interface PageAction {
        void run(View page);
    }

    private static void forPages(ClueRailView rail, PageAction action) {
        ViewGroup row = (ViewGroup) rail.getParent();
        for (int i = 0; i < row.getChildCount(); i++) {
            View page = row.getChildAt(i);
            if (page != rail) {
                action.run(page);
            }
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
