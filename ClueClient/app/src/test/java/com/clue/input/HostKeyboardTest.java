package com.clue.input;

import static com.clue.input.HostKeyboard.HIDE;
import static com.clue.input.HostKeyboard.NONE;
import static com.clue.input.HostKeyboard.SHOW;
import static com.clue.input.TextInputNotice.KIND_LOWER;
import static com.clue.input.TextInputNotice.KIND_RAISE;
import static com.clue.input.TextInputNotice.KIND_UPDATE;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class HostKeyboardTest {

    private static final class FakeUi implements HostKeyboard.Ui {
        final List<Runnable> posted = new ArrayList<>();
        boolean visible;
        boolean hardware;
        boolean mayOpen = true;
        int shows;
        int hides;

        @Override public void post(Runnable task) { posted.add(task); }
        @Override public boolean keyboardVisible() { return visible; }
        @Override public boolean hardwareKeyboard() { return hardware; }
        @Override public boolean mayOpen() { return mayOpen; }
        @Override public void showKeyboard() { shows++; visible = true; }
        @Override public void hideKeyboard() { hides++; visible = false; }

        void runPosted() {
            List<Runnable> tasks = new ArrayList<>(posted);
            posted.clear();
            for (Runnable task : tasks) task.run();
        }
    }

    private final HostKeyboard keyboard = new HostKeyboard(new FakeUi());
    private int serial;

    private int notice(int kind, int element, boolean visible) {
        return keyboard.decide(kind, ++serial, element, visible, false, true);
    }

    @Test
    public void raiseOpensAndLowerClosesWhatClueOpened() {
        assertEquals(SHOW, notice(KIND_RAISE, 0, false));
        assertEquals(HIDE, notice(KIND_LOWER, 0, true));
        assertEquals("nothing left to close", NONE, notice(KIND_LOWER, 0, false));
    }

    @Test
    public void aKeyboardTheUserOpenedStaysOpen() {
        assertEquals(NONE, notice(KIND_RAISE, 0, true));
        assertEquals(NONE, notice(KIND_LOWER, 0, true));
    }

    @Test
    public void updateOpensTooAndAnOpenKeyboardStays() {
        assertEquals(SHOW, notice(KIND_UPDATE, 5, false));
        assertEquals("moving to another field keeps it", NONE, notice(KIND_UPDATE, 6, true));
        assertEquals(HIDE, notice(KIND_LOWER, 0, true));
    }

    @Test
    public void staysClosedWithAHardwareKeyboardOrWhenTheStreamCannotTakeIt() {
        assertEquals(NONE, keyboard.decide(KIND_RAISE, 1, 0, false, true, true));
        assertEquals(NONE, keyboard.decide(KIND_RAISE, 2, 0, false, false, false));
        assertEquals(NONE, keyboard.decide(KIND_LOWER, 3, 0, false, false, true));
    }

    @Test
    public void oldOrRepeatedSerialsAreIgnored() {
        assertEquals(SHOW, keyboard.decide(KIND_RAISE, 10, 0, false, false, true));
        assertEquals(NONE, keyboard.decide(KIND_LOWER, 10, 0, true, false, true));
        assertEquals(NONE, keyboard.decide(KIND_LOWER, 9, 0, true, false, true));
        assertEquals(HIDE, keyboard.decide(KIND_LOWER, 11, 0, true, false, true));
    }

    @Test
    public void theFieldTheUserClosedItOnStaysClosed() {
        assertEquals(SHOW, notice(KIND_RAISE, 7, false));
        // The user closes the keyboard; the next notice sees it gone
        assertEquals("focus comes back to the same field", NONE, notice(KIND_RAISE, 7, false));
        assertEquals(NONE, notice(KIND_LOWER, 0, false));
        assertEquals(NONE, notice(KIND_RAISE, 7, false));
        assertEquals("another field opens it", SHOW, notice(KIND_RAISE, 8, false));
    }

    @Test
    public void withoutElementIdsAClosedKeyboardOpensOnTheNextRaise() {
        assertEquals(SHOW, notice(KIND_RAISE, 0, false));
        assertEquals(SHOW, notice(KIND_RAISE, 0, false));
    }

    @Test
    public void aFieldRightAfterALowerOpensItAgainWhileItIsClosing() {
        assertEquals(SHOW, notice(KIND_RAISE, 1, false));
        assertEquals(HIDE, notice(KIND_LOWER, 0, true));
        // The keyboard is still on its way out when the next field takes the focus
        assertEquals(SHOW, notice(KIND_RAISE, 2, true));
    }

    @Test
    public void resetStartsAfresh() {
        assertEquals(SHOW, keyboard.decide(KIND_RAISE, 100, 0, false, false, true));
        keyboard.reset();
        assertEquals("a new stream's serials start low", SHOW, keyboard.decide(KIND_RAISE, 1, 0, false, false, true));
    }

    @Test
    public void noticesWakeTheUiThreadOnceAndTheNewestWins() {
        FakeUi ui = new FakeUi();
        HostKeyboard kb = new HostKeyboard(ui);
        kb.onNotice(TextInputNoticeTest.notice(1, KIND_RAISE, 1, "", 0));
        kb.onNotice(TextInputNoticeTest.notice(1, KIND_LOWER, 2, "", 0));
        kb.onNotice(TextInputNoticeTest.notice(1, KIND_RAISE, 3, "", 0));
        assertEquals(1, ui.posted.size());
        ui.runPosted();
        assertEquals(1, ui.shows);
        assertEquals(0, ui.hides);

        kb.onNotice(TextInputNoticeTest.notice(1, KIND_LOWER, 4, "", 0));
        ui.runPosted();
        assertEquals(1, ui.hides);
    }

    @Test
    public void invalidNoticesAreDropped() {
        FakeUi ui = new FakeUi();
        HostKeyboard kb = new HostKeyboard(ui);
        kb.onNotice(new byte[3]);
        kb.onNotice(null);
        assertEquals(0, ui.posted.size());
    }
}
