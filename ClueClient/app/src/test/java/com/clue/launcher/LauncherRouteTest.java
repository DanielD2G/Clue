package com.clue.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class LauncherRouteTest {
    @Test
    public void opensTheLastPcWhileItIsPaired() {
        assertEquals("b", LauncherRoute.libraryHost("b", Arrays.asList("a", "b")));
    }

    @Test
    public void fallsBackToTheFirstPairedPcInPriorityOrder() {
        // The last PC was removed or unpaired
        assertEquals("a", LauncherRoute.libraryHost("gone", Arrays.asList("a", "b")));
        // First run after pairing from the PCs page: nothing remembered yet
        assertEquals("a", LauncherRoute.libraryHost(null, Arrays.asList("a", "b")));
    }

    @Test
    public void noLibraryWithoutAPairedPc() {
        assertNull(LauncherRoute.libraryHost("a", Collections.emptyList()));
        assertNull(LauncherRoute.libraryHost(null, Collections.emptyList()));
    }

    @Test
    public void aPlainStartOpensTheLibraryWhateverTheAction() {
        // Home-screen icon, launcher shortcut, recreated task: same route
        assertEquals(LauncherRoute.LIBRARY, LauncherRoute.start(false, false, "a"));
    }

    @Test
    public void firstRunShowsThePcsPage() {
        assertEquals(LauncherRoute.PCS_PAGE, LauncherRoute.start(false, false, null));
    }

    @Test
    public void pcTasksAndRecreationKeepTheirOwnScreen() {
        assertEquals(LauncherRoute.TASK, LauncherRoute.start(false, true, "a"));
        assertEquals(LauncherRoute.TASK, LauncherRoute.start(true, false, "a"));
        assertEquals(LauncherRoute.TASK, LauncherRoute.start(true, false, null));
    }

    @Test
    public void leavingAPageOpenedForAFailingPcSkipsThatPc() {
        // AppView found "b" no longer paired: B on the PCs page goes to another PC, not back to "b"
        assertEquals("a", LauncherRoute.libraryHost("b", Arrays.asList("a", "b"), "b"));
        assertEquals("c", LauncherRoute.libraryHost("b", Arrays.asList("b", "c"), "b"));
        // The failing PC was the only one: no library, the page stays as the screen
        assertNull(LauncherRoute.libraryHost("b", Collections.singletonList("b"), "b"));
        // Nothing to avoid: the plain choice
        assertEquals("b", LauncherRoute.libraryHost("b", Arrays.asList("a", "b"), null));
    }

    @Test
    public void aPairedPcOpensItsOwnLibraryWhateverItsState() {
        assertEquals(LauncherRoute.LIBRARY, LauncherRoute.pick(true, true));
        // Asleep, or offline with no wake address: its Home in that state
        assertEquals(LauncherRoute.LIBRARY, LauncherRoute.pick(false, true));
    }

    @Test
    public void anUnpairedPcGoesToThePcsPage() {
        assertEquals(LauncherRoute.PAIR, LauncherRoute.pick(true, false));
        // It cannot be paired while it does not answer
        assertEquals(LauncherRoute.PCS_PAGE, LauncherRoute.pick(false, false));
    }
}
