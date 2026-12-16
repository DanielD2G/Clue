package com.clue.ui;

/**
 * What the quick menu runs once its closing card is out ({@link QuickMenuPanel}). Plain Java, so
 * the rules are JUnit-tested:
 * <ul>
 *   <li>A second close while the card goes out keeps the first one's action: running both did a
 *   quick double A twice (the keyboard opened and closed, a clipboard send went out twice). A
 *   first close without an action (B, a tap on the dim) takes the second one's.</li>
 *   <li>A confirmed action (Quit, Disconnect, End session) is never dropped: while the card goes
 *   out it runs after that close's own action, once.</li>
 *   <li>{@link #drop} forgets the pending action (the menu went away for picture-in-picture or
 *   stop).</li>
 * </ul>
 * UI thread only.
 */
final class CloseGate {
    private boolean closing;
    private Runnable action;

    /** A close: true when it starts the card's way out, false when one is already running. */
    boolean close(Runnable then) {
        if (closing) {
            if (action == null) {
                action = then;
            }
            return false;
        }
        closing = true;
        action = then;
        return true;
    }

    /** A confirmed action's close: true when it starts the card's way out (as {@link #close}). */
    boolean closeThenRun(final Runnable confirmed) {
        if (!closing) {
            return close(confirmed);
        }
        final Runnable first = action;
        action = first == null ? confirmed : () -> {
            first.run();
            confirmed.run();
        };
        return false;
    }

    boolean closing() {
        return closing;
    }

    void drop() {
        action = null;
    }

    /** The card is out: the action to run now (may be null). The next close starts afresh. */
    Runnable finished() {
        closing = false;
        Runnable r = action;
        action = null;
        return r;
    }
}
