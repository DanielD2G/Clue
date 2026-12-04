package com.limelight.ui;

import android.app.Activity;
import android.view.View;

import com.limelight.R;
import com.limelight.utils.HelpLauncher;

// CLUE: wires the shared icon rail (clue_rail.xml) the same way on every screen: the current
// page is selected, the page buttons call back, and Help is always there (except on Fire TV,
// whose remote can't navigate the wiki; upstream hid it there for the Amazon review).
// The rail has Library and Settings; hosts are picked from the chip at the top right, so there
// is no Computers page any more.
public final class ClueRail {
    public interface Listener {
        void onTab(int tab);
    }

    private ClueRail() {
    }

    private static int idFor(int tab) {
        return tab == LauncherUi.TAB_SETTINGS ? R.id.tab_settings : R.id.tab_library;
    }

    public static void setup(final Activity activity, int activeTab, final Listener listener) {
        for (int tab : new int[]{LauncherUi.TAB_LIBRARY, LauncherUi.TAB_SETTINGS}) {
            View view = activity.findViewById(idFor(tab));
            view.setSelected(tab == activeTab);
            view.setOnClickListener(v -> listener.onTab(tab));
        }
        View help = activity.findViewById(R.id.action_help);
        if (activity.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
            help.setVisibility(View.GONE);
        }
        else {
            help.setOnClickListener(v -> HelpLauncher.launchSetupGuide(activity));
        }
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
