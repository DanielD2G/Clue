package com.clue.input;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.limelight.nvstream.input.ControllerPacket;

import org.junit.Before;
import org.junit.Test;

public class ShortcutEngineTest {
    private static final int START = ControllerPacket.PLAY_FLAG;
    private static final int SELECT = ControllerPacket.BACK_FLAG;
    private static final int LB = ControllerPacket.LB_FLAG;
    private static final int RB = ControllerPacket.RB_FLAG;
    private static final int A = ControllerPacket.A_FLAG;
    private static final int QUIT_SET = START | SELECT | LB | RB;
    private static final int NONE = ShortcutEngine.NONE;

    /** Records the timer the engine asks for. */
    private static final class FakeTimer implements ShortcutEngine.Timer {
        long at = -1;
        int schedules, cancels;

        @Override
        public void schedule(long uptimeMs) {
            at = uptimeMs;
            schedules++;
        }

        @Override
        public void cancel() {
            at = -1;
            cancels++;
        }
    }

    private FakeTimer timer;
    private ShortcutEngine engine;

    // The timer runs: what was scheduled is used up, and the engine may set it again
    private int fire(long now) {
        timer.at = -1;
        return engine.expire(now);
    }

    @Before
    public void setUp() {
        timer = new FakeTimer();
        engine = new ShortcutEngine(timer);
        engine.configure(new Shortcut[]{Shortcuts.DEFAULT_MENU, null, Shortcuts.DEFAULT_QUIT});
    }

    // ---------- tap, then hold (the default menu shortcut) ----------

    @Test
    public void tapThenHoldFiresWhenTheHoldIsReached() {
        assertEquals(NONE, engine.update(START, 10_000));
        assertEquals(NONE, engine.update(0, 10_080));     // the tap
        assertEquals(NONE, engine.update(START, 10_200)); // 120 ms later
        assertEquals(10_950, timer.at);
        assertEquals(NONE, fire(10_949));        // early: set again
        assertEquals(10_950, timer.at);
        assertEquals(Shortcuts.MENU, fire(10_950));
        assertEquals(NONE, fire(11_000));        // only once
    }

    @Test
    public void tapThenHoldAtExactlyTheGap() {
        engine.update(START, 10_000);
        engine.update(0, 10_100);
        engine.update(START, 10_300); // 200 ms: still in time
        assertEquals(10_300 + 750, timer.at);
    }

    @Test
    public void lateSecondPressDoesNotArm() {
        engine.update(START, 10_000);
        engine.update(0, 10_100);
        engine.update(START, 10_301); // 201 ms
        assertEquals(-1, timer.at);
        assertEquals(NONE, fire(20_000));
    }

    @Test
    public void holdWithoutATapDoesNotArm() {
        engine.update(START, 10_000);
        assertEquals(-1, timer.at);
        assertEquals(NONE, fire(11_000));
    }

    @Test
    public void releasingBeforeTheHoldEndsCancels() {
        engine.update(START, 10_000);
        engine.update(0, 10_050);
        engine.update(START, 10_100);
        assertEquals(10_850, timer.at);
        engine.update(0, 10_600);
        assertEquals(-1, timer.at);
        // A timer already on its way finds nothing to fire
        assertEquals(NONE, fire(10_850));
    }

    @Test
    public void anotherButtonBreaksTheSet() {
        engine.update(START, 10_000);
        engine.update(0, 10_050);
        engine.update(START, 10_100);
        engine.update(START | A, 10_300); // not exactly Start any more
        assertEquals(-1, timer.at);
        assertEquals(NONE, fire(10_850));
    }

    // ---------- hold ----------

    @Test
    public void holdFiresAtItsTime() {
        engine.configure(new Shortcut[]{null, new Shortcut(SELECT, Shortcut.HOLD, 1500), null});
        engine.update(SELECT, 5_000);
        assertEquals(6_500, timer.at);
        assertEquals(Shortcuts.MOUSE, fire(6_500));
        assertEquals(NONE, engine.update(SELECT, 6_600)); // unchanged
        engine.update(0, 7_000);
        assertEquals(-1, timer.at); // nothing pending after it fired
    }

    @Test
    public void holdOfTwoButtonsWaitsForBoth() {
        engine.configure(new Shortcut[]{null, new Shortcut(LB | RB, Shortcut.HOLD, 1000), null});
        engine.update(LB, 1_000);
        assertEquals(-1, timer.at);
        engine.update(LB | RB, 1_200);
        assertEquals(2_200, timer.at);
        assertEquals(Shortcuts.MOUSE, fire(2_200));
    }

    // ---------- together ----------

    @Test
    public void togetherFiresWhenTheSetCompletes() {
        assertEquals(NONE, engine.update(START, 1_000));
        assertEquals(NONE, engine.update(START | SELECT, 1_010));
        assertEquals(NONE, engine.update(START | SELECT | LB, 1_020));
        assertEquals(Shortcuts.QUIT, engine.update(QUIT_SET, 1_030));
    }

    @Test
    public void togetherFiresOncePerCompletion() {
        assertEquals(Shortcuts.QUIT, engine.update(QUIT_SET, 1_000));
        assertEquals(NONE, engine.update(QUIT_SET, 1_100)); // same buttons
        engine.update(START | SELECT | LB, 1_200);
        assertEquals(Shortcuts.QUIT, engine.update(QUIT_SET, 1_300)); // completed again
    }

    @Test
    public void togetherWithAnExtraButtonDoesNotFire() {
        assertEquals(NONE, engine.update(QUIT_SET | A, 1_000));
    }

    @Test
    public void togetherWinsOverAHoldOfTheSameSet() {
        engine.configure(new Shortcut[]{new Shortcut(LB | RB, Shortcut.HOLD, 1000), null,
                new Shortcut(LB | RB, Shortcut.TOGETHER, 0)});
        assertEquals(Shortcuts.QUIT, engine.update(LB | RB, 1_000));
        assertEquals(-1, timer.at);
    }

    // ---------- overlapping sets and unrelated changes ----------

    @Test
    public void overlappingSetsDoNotBothFire() {
        // Start alone arms the menu; the quit set (with Start in it) does not keep it armed
        engine.update(START, 10_000);
        engine.update(0, 10_050);
        engine.update(START, 10_100);
        assertEquals(10_850, timer.at);
        engine.update(START | SELECT, 10_200);
        engine.update(START | SELECT | LB, 10_210);
        assertEquals(Shortcuts.QUIT, engine.update(QUIT_SET, 10_220));
        assertEquals(NONE, fire(10_850));
    }

    @Test
    public void theShortestHoldOfOneSetRunsTheTimer() {
        engine.configure(new Shortcut[]{new Shortcut(START, Shortcut.TAP_HOLD, 750),
                new Shortcut(START, Shortcut.HOLD, 2000), null});
        // A plain hold: only the 2 s one
        engine.update(START, 1_000);
        assertEquals(3_000, timer.at);
        engine.update(0, 1_100);
        // Tapped, then held: the menu's 0.75 s ends first, and the 2 s one doesn't follow
        engine.update(START, 1_200);
        assertEquals(1_950, timer.at);
        assertEquals(Shortcuts.MENU, fire(1_950));
        assertEquals(NONE, fire(3_200));
    }

    @Test
    public void unrelatedChangesDoNothing() {
        int schedules = timer.schedules;
        assertEquals(NONE, engine.update(A, 1_000));
        assertEquals(NONE, engine.update(A | ControllerPacket.X_FLAG, 1_010));
        assertEquals(NONE, engine.update(0, 1_020));
        assertEquals(NONE, engine.update(ControllerPacket.Y_FLAG, 1_030));
        assertEquals(schedules, timer.schedules);
        assertEquals(-1, timer.at);
    }

    @Test
    public void anUnchangedMaskIsNotLookedAt() {
        engine.update(START, 1_000);
        engine.update(0, 1_050);
        engine.update(START, 1_100);
        int schedules = timer.schedules, cancels = timer.cancels;
        for (int i = 0; i < 100; i++) {
            assertEquals(NONE, engine.update(START, 1_101 + i)); // key repeats, stick-only reports
        }
        assertEquals(schedules, timer.schedules);
        assertEquals(cancels, timer.cancels);
        assertEquals(Shortcuts.MENU, fire(1_850));
    }

    @Test
    public void buttonsNoShortcutUsesAreIgnored() {
        // The touchpad click is no shortcut button: holding it doesn't break the set
        engine.update(ControllerPacket.TOUCHPAD_FLAG, 1_000);
        assertEquals(Shortcuts.QUIT, engine.update(QUIT_SET | ControllerPacket.TOUCHPAD_FLAG, 1_010));
    }

    @Test
    public void triggersCountAsButtons() {
        engine.configure(new Shortcut[]{null, new Shortcut(Shortcut.LT | Shortcut.RT, Shortcut.TOGETHER, 0), null});
        assertEquals(NONE, engine.update(Shortcut.triggers(0.6f, 0.2f), 1_000));
        assertEquals(Shortcuts.MOUSE, engine.update(Shortcut.triggers(0.6f, 0.5f), 1_010));
    }

    @Test
    public void unassignedActionsNeverFire() {
        engine.configure(new Shortcut[]{null, null, null});
        engine.update(START, 1_000);
        engine.update(0, 1_050);
        engine.update(START, 1_100);
        assertEquals(-1, timer.at);
        assertEquals(NONE, engine.update(QUIT_SET, 1_200));
    }

    @Test
    public void resetForgetsTheTapAndTheHold() {
        engine.update(START, 1_000);
        engine.update(0, 1_050);
        engine.update(START, 1_100);
        engine.reset();
        assertEquals(-1, timer.at);
        assertEquals(0, engine.mask());
        assertEquals(NONE, fire(1_850));
        // The tap before the reset doesn't count
        engine.update(START, 1_900);
        assertEquals(-1, timer.at);
    }

    @Test
    public void heldAfterFiringNeedsAChangeToFireAgain() {
        engine.configure(new Shortcut[]{null, new Shortcut(SELECT, Shortcut.HOLD, 500), null});
        engine.update(SELECT, 1_000);
        assertEquals(Shortcuts.MOUSE, fire(1_500));
        assertFalse(timer.at >= 0);
        engine.update(0, 2_000);
        engine.update(SELECT, 2_100);
        assertTrue(timer.at == 2_600);
    }
}
