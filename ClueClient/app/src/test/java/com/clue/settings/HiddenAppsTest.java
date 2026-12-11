package com.clue.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
}
