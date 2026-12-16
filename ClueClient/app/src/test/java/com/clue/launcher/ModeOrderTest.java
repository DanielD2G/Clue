package com.clue.launcher;

import static com.clue.net.LaunchModes.BIG_PICTURE_ID;
import static com.clue.net.LaunchModes.DESKTOP_ID;
import static com.clue.net.LaunchModes.MIRROR_ID;
import static com.clue.net.LaunchModes.SECOND_SCREEN_ID;
import static com.clue.net.LaunchModes.XBOX_ID;
import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class ModeOrderTest {
    private static final List<Integer> DEFAULT = Arrays.asList(DESKTOP_ID, XBOX_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID, MIRROR_ID);

    @Test
    public void nothingStoredIsTheDefaultOrder() {
        assertEquals(DEFAULT, ModeOrder.parse(null));
        assertEquals(DEFAULT, ModeOrder.parse(""));
        assertEquals(DEFAULT, ModeOrder.parse("garbage,,12"));
    }

    @Test
    public void storedIdsComeFirstAndMissingOnesFollowInDefaultOrder() {
        assertEquals(Arrays.asList(XBOX_ID, MIRROR_ID, DESKTOP_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID),
                ModeOrder.parse(XBOX_ID + "," + MIRROR_ID + "," + XBOX_ID));
    }

    @Test
    public void formatRoundTrips() {
        List<Integer> order = Arrays.asList(MIRROR_ID, XBOX_ID, DESKTOP_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID);
        assertEquals(order, ModeOrder.parse(ModeOrder.format(order)));
    }

    @Test
    public void sortsTheShownModesByTheOrder() {
        List<Integer> order = Arrays.asList(XBOX_ID, DESKTOP_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID, MIRROR_ID);
        assertEquals(Arrays.asList(XBOX_ID, DESKTOP_ID, MIRROR_ID),
                ModeOrder.sort(Arrays.asList(DESKTOP_ID, XBOX_ID, MIRROR_ID), order));
    }

    @Test
    public void movingLeftSwapsWithTheShownNeighbour() {
        // Big Picture is not shown: Xbox moves past Desktop and Big Picture keeps its slot
        List<Integer> shown = Arrays.asList(DESKTOP_ID, XBOX_ID, MIRROR_ID);
        assertEquals(Arrays.asList(XBOX_ID, DESKTOP_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID, MIRROR_ID),
                ModeOrder.move(DEFAULT, shown, XBOX_ID, -1));
    }

    @Test
    public void movingSkipsModesThePcDoesNotShow() {
        // Mirror's right neighbour on screen is nothing; its left one is Desktop (Xbox, Big Picture
        // and Second screen are not shown): one step left puts it before Desktop
        List<Integer> shown = Arrays.asList(DESKTOP_ID, MIRROR_ID);
        assertEquals(Arrays.asList(MIRROR_ID, XBOX_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID, DESKTOP_ID),
                ModeOrder.move(DEFAULT, shown, MIRROR_ID, -1));
    }

    @Test
    public void makingAModeTheMainOneMovesItFirst() {
        List<Integer> shown = DEFAULT;
        assertEquals(Arrays.asList(MIRROR_ID, DESKTOP_ID, XBOX_ID, BIG_PICTURE_ID, SECOND_SCREEN_ID),
                ModeOrder.move(DEFAULT, shown, MIRROR_ID, -shown.indexOf(MIRROR_ID)));
    }

    @Test
    public void movesStopAtTheEnds() {
        assertEquals(DEFAULT, ModeOrder.move(DEFAULT, DEFAULT, DESKTOP_ID, -1));
        assertEquals(DEFAULT, ModeOrder.move(DEFAULT, DEFAULT, MIRROR_ID, 1));
    }

    @Test
    public void aModeNotShownDoesNotMove() {
        assertEquals(DEFAULT, ModeOrder.move(DEFAULT, Arrays.asList(DESKTOP_ID, XBOX_ID), MIRROR_ID, -1));
    }
}
