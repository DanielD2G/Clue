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
}
