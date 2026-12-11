package com.clue.launcher;

import java.util.List;

/**
 * Where PcView sends the user. PcView has no screen of its own any more (its old LauncherUi stays
 * hidden): a start opens a paired PC's library (AppView), and with no paired PC the PCs page is the
 * screen. PC tasks handed to PcView (pair, wake, a host's options, Manage PCs) run over the PCs page.
 */
public final class LauncherRoute {
    /** Open {@link #libraryHost}'s library now. */
    public static final int LIBRARY = 0;
    /** Show the PCs page: no PC is paired yet. */
    public static final int PCS_PAGE = 1;
    /** Do the PC task the intent asked for, or keep what was there (a recreated activity). */
    public static final int TASK = 2;

    private LauncherRoute() {
    }

    /**
     * The PC whose library a start opens: the last PC used while it is still paired, else the first
     * paired PC in priority order; null when no PC is paired.
     */
    public static String libraryHost(String lastHost, List<String> pairedInPriorityOrder) {
        if (lastHost != null && pairedInPriorityOrder.contains(lastHost)) {
            return lastHost;
        }
        return pairedInPriorityOrder.isEmpty() ? null : pairedInPriorityOrder.get(0);
    }

    /**
     * What a PcView start does. The intent's action does not matter: launcher shortcuts, recreated
     * tasks and the language restart come without ACTION_MAIN and must not land on the old screen.
     *
     * @param restored     the activity is being recreated from saved state
     * @param pcTask       the intent asks for a PC task (Manage PCs, a host action, the host picker)
     * @param libraryHost  {@link #libraryHost}'s answer
     */
    public static int start(boolean restored, boolean pcTask, String libraryHost) {
        if (restored || pcTask) {
            return TASK;
        }
        return libraryHost != null ? LIBRARY : PCS_PAGE;
    }
}
