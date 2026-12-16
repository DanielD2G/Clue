package com.clue.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HomeSignatureTest {
    private static LauncherHome.Item mode(int id, String name, boolean running) {
        LauncherHome.Item it = new LauncherHome.Item(LauncherHome.KIND_MODE, id, new Object(), name);
        it.line = name + " line";
        it.style = LauncherHome.STYLE_DESKTOP;
        it.icon = 7;
        it.running = running;
        return it;
    }

    private static LauncherHome.Item game(int id, long played) {
        LauncherHome.Item it = new LauncherHome.Item(LauncherHome.KIND_APP, id, new Object(), "g" + id);
        it.lastPlayed = played;
        return it;
    }

    private static String sig(List<LauncherHome.Item> modes, List<LauncherHome.Item> recent, Set<String> favs) {
        return LauncherItems.homeSignature(modes, recent, favs);
    }

    @Test
    public void theSameContentFromANewPollHasTheSameSignature() {
        // Every poll builds new items (and new payloads) for the same host list: Home must not be
        // rebuilt for them, or the focused tile loses focus and the screen flickers
        String a = sig(Arrays.asList(mode(1, "Desktop", false), mode(2, "Xbox", false)),
                Arrays.asList(game(10, 5000)), Collections.<String>emptySet());
        String b = sig(Arrays.asList(mode(1, "Desktop", false), mode(2, "Xbox", false)),
                Arrays.asList(game(10, 5000)), Collections.<String>emptySet());
        assertEquals(a, b);
    }

    @Test
    public void whatHomeShowsChangesTheSignature() {
        List<LauncherHome.Item> recent = Arrays.asList(game(10, 5000));
        Set<String> none = Collections.emptySet();
        String base = sig(Arrays.asList(mode(1, "Desktop", false)), recent, none);

        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", true)), recent, none));
        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", false), mode(2, "Xbox", false)), recent, none));
        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", false)), Arrays.asList(game(10, 6000)), none));
        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", false)), Collections.<LauncherHome.Item>emptyList(), none));
        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", false)), recent,
                new HashSet<>(Collections.singletonList(game(10, 0).key()))));

        LauncherHome.Item newCover = game(10, 5000);
        newCover.art = "v2";
        assertNotEquals(base, sig(Arrays.asList(mode(1, "Desktop", false)), Arrays.asList(newCover), none));
    }

    @Test
    public void aModeMovingToTheContinueShelfIsAChange() {
        // The same items split differently between the two shelves must not collide
        LauncherHome.Item g = game(10, 5000);
        assertNotEquals(sig(Arrays.asList(mode(1, "Desktop", false)), Arrays.asList(g), Collections.<String>emptySet()),
                sig(Arrays.asList(mode(1, "Desktop", false), g), Collections.<LauncherHome.Item>emptyList(),
                        Collections.<String>emptySet()));
    }
}
