package com.clue.appupdate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReleaseVersionTest {
    @Test
    public void matchesTheBuildsVersionCode() {
        // app/build.gradle: 0.1.0 used 10099, its first candidate 10001
        assertEquals(10099, ReleaseVersion.code("v0.1.0"));
        assertEquals(10001, ReleaseVersion.code("v0.1.0-rc.1"));
        assertEquals(10199, ReleaseVersion.code("0.1.1"));
        assertEquals(1020399, ReleaseVersion.code("v1.2.3"));
    }

    @Test
    public void ordersReleasesAndCandidates() {
        assertTrue(ReleaseVersion.code("v0.1.0-rc.2") > ReleaseVersion.code("v0.1.0-rc.1"));
        assertTrue(ReleaseVersion.code("v0.1.0") > ReleaseVersion.code("v0.1.0-rc.2"));
        assertTrue(ReleaseVersion.code("v0.1.1") > ReleaseVersion.code("v0.1.0"));
        assertTrue(ReleaseVersion.code("v0.2.0") > ReleaseVersion.code("v0.1.99"));
    }

    @Test
    public void anythingElseIsNoVersion() {
        assertEquals(-1, ReleaseVersion.code(null));
        assertEquals(-1, ReleaseVersion.code(""));
        assertEquals(-1, ReleaseVersion.code("nightly"));
        assertEquals(-1, ReleaseVersion.code("v0.1"));
        assertEquals(-1, ReleaseVersion.code("v0.1.0-beta"));
        assertEquals(-1, ReleaseVersion.code("v0.1.0-rc.0"));
        assertEquals(-1, ReleaseVersion.code("v0.1.0-rc.99"));
    }

    @Test
    public void theNameDropsTheV() {
        assertEquals("0.1.2", ReleaseVersion.name("v0.1.2"));
        assertEquals("0.1.2-rc.1", ReleaseVersion.name("0.1.2-rc.1"));
    }
}
