package com.clue.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class HiddenAppsTest {

    @Test
    public void sortsByNameIgnoringCase() {
        Map<Integer, String> names = new HashMap<>();
        names.put(1, "zelda");
        names.put(2, "Alan Wake");
        names.put(3, "celeste");
        List<Integer> ids = new ArrayList<>(Arrays.asList(1, 2, 3));
        HiddenApps.sortByName(ids, names);
        assertEquals(Arrays.asList(2, 3, 1), ids);
    }

    @Test
    public void sortsByIdWhileNoNameIsKnown() {
        List<Integer> ids = new ArrayList<>(Arrays.asList(30, 10, 20));
        HiddenApps.sortByName(ids, new HashMap<>());
        assertEquals(Arrays.asList(10, 20, 30), ids);
    }

    @Test
    public void sameNamesFallBackToTheId() {
        Map<Integer, String> names = new HashMap<>();
        names.put(9, "Doom");
        names.put(4, "DOOM");
        List<Integer> ids = new ArrayList<>(Arrays.asList(9, 4));
        HiddenApps.sortByName(ids, names);
        assertEquals(Arrays.asList(4, 9), ids);
    }

    @Test
    public void unnamedIdsGoAfterTheNamedOnes() {
        Map<Integer, String> names = new HashMap<>();
        names.put(50, "Celeste");
        names.put(7, "Hades");
        // 3 and 20 are gone from the cached app list
        List<Integer> ids = new ArrayList<>(Arrays.asList(20, 7, 3, 50));
        HiddenApps.sortByName(ids, names);
        assertEquals(Arrays.asList(50, 7, 3, 20), ids);
    }

    // From 32 entries on, Collections.sort merges runs and checks the comparator's contract. The
    // old comparator threw IllegalArgumentException on some of these lists.
    @Test
    public void longMixedListsSortWithoutThrowing() {
        Random r = new Random(1);
        for (int run = 0; run < 500; run++) {
            Map<Integer, String> names = new HashMap<>();
            List<Integer> named = new ArrayList<>(), unnamed = new ArrayList<>();
            for (int id = 0; id < 64; id++) {
                if (r.nextBoolean()) {
                    names.put(id, String.format("game %03d", r.nextInt(1000)));
                    named.add(id);
                } else {
                    unnamed.add(id);
                }
            }
            Collections.sort(named, (x, y) -> {
                int c = names.get(x).compareTo(names.get(y));
                return c != 0 ? c : Integer.compare(x, y);
            });
            List<Integer> expected = new ArrayList<>(named);
            expected.addAll(unnamed);

            List<Integer> ids = new ArrayList<>(expected);
            Collections.shuffle(ids, r);
            HiddenApps.sortByName(ids, names);
            assertEquals(expected, ids);
        }
    }
}
