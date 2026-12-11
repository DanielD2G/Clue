package com.clue.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.limelight.BuildConfig;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/** Runs in the debug unit tests, where BuildConfig.DEBUG is true. */
public class HostUpdateSimulationTest {
    @Before
    public void debugOnly() {
        Assume.assumeTrue(BuildConfig.DEBUG);
    }

    @After
    public void off() {
        HostUpdateSimulation.set(null);
    }

    @Test
    public void offersTheSimulatedVersionOnAnIdleHost() {
        assertFalse(HostUpdateSimulation.active());
        assertNull(HostUpdateSimulation.answer("4.3.3"));
        HostUpdateSimulation.set("v9.9.9");
        assertTrue(HostUpdateSimulation.active());
        HostUpdate u = HostUpdateSimulation.answer("4.3.3");
        assertEquals("9.9.9", u.offered());
        assertTrue(u.installable());
    }

    @Test
    public void offOrABadVersionTurnsItOff() {
        HostUpdateSimulation.set("9.9.9");
        HostUpdateSimulation.set("off");
        assertFalse(HostUpdateSimulation.active());
        HostUpdateSimulation.set("9.9.9");
        HostUpdateSimulation.set("<b>9</b>");
        assertFalse(HostUpdateSimulation.active());
    }
}
