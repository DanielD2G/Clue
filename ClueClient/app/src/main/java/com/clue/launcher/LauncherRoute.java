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
    /** Show the PCs page and pair this PC there (its PIN dialog). */
    public static final int PAIR = 3;

    private LauncherRoute() {
    }

    /**
     * The PC whose library a start opens: the last PC used while it is still paired, else the first
     * paired PC in priority order; null when no PC is paired.
     */
    public static String libraryHost(String lastHost, List<String> pairedInPriorityOrder) {
        return libraryHost(lastHost, pairedInPriorityOrder, null);
    }

    /**
     * {@link #libraryHost(String, List)}, never {@code avoid}: the PC a PCs page was opened for
     * because its library failed (removed, or no longer paired), so leaving the page does not
     * bounce back to it.
     */
    public static String libraryHost(String lastHost, List<String> pairedInPriorityOrder, String avoid) {
        if (lastHost != null && !lastHost.equals(avoid) && pairedInPriorityOrder.contains(lastHost)) {
            return lastHost;
        }
        for (String id : pairedInPriorityOrder) {
            if (!id.equals(avoid)) {
                return id;
            }
        }
        return null;
    }

    /**
     * What picking a PC opens, from any screen. A paired PC opens its own library whatever its
     * state: asleep it offers Wake, offline with no wake address it says so, and its cached games
     * stay listed. An unpaired PC goes to the PCs page, and is paired there when it answers.
     */
    public static int pick(boolean online, boolean paired) {
        if (paired) {
            return LIBRARY;
        }
        return online ? PAIR : PCS_PAGE;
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
