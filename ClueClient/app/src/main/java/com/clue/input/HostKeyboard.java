package com.clue.input;

/**
 * The on-screen keyboard that follows the PC's text fields (Rubylight's 0x553B notices, setting
 * "Open the keyboard for PC text fields", off by default).
 *
 * <p>A raise or an update opens the keyboard, unless it is already up, a hardware keyboard is
 * attached, the stream cannot take it (menu open, not in front), or the user closed the keyboard
 * that Clue opened for this same field. A lower closes the keyboard only when Clue opened it: a
 * keyboard the user opened stays open. Typed text then reaches the PC as it does with the manual
 * keyboard toggle (Moonlight's key and UTF-8 text input).
 *
 * <p>Threads: {@link #onNotice} runs on the control callback thread. It reads the notice into
 * a few fields under a short lock, allocates nothing and posts one preallocated task to the UI
 * thread; when several notices arrive before the UI thread runs, the newest wins, as each notice
 * carries the whole focus state. Everything else runs on the UI thread.
 */
public final class HostKeyboard {

    /** What the keyboard needs from the stream activity. UI thread unless noted. */
    public interface Ui {
        /** Any thread: runs the task on the UI thread. */
        void post(Runnable task);

        /** The soft keyboard shows now, or false when that cannot be known. */
        boolean keyboardVisible();

        /** A hardware keyboard is attached and in use. */
        boolean hardwareKeyboard();

        /** The stream is in front, connected and has the window's focus (no menu over it). */
        boolean mayOpen();

        void showKeyboard();

        void hideKeyboard();
    }

    public static final int NONE = 0;
    public static final int SHOW = 1;
    public static final int HIDE = 2;

    private final Ui ui;
    private final Runnable drain = this::drain;

    // The newest notice, handed from the control callback thread to the UI thread.
    private final Object mailbox = new Object();
    private boolean queued;
    private int queuedKind;
    private int queuedSerial;
    private int queuedElement;

    // UI thread only.
    private boolean haveSerial;
    private int lastSerial;
    private boolean openedHere;
    private int openedElement;
    private boolean hidingHere; // Clue closed the keyboard and it may still be on its way out
    private boolean dismissed;
    private int dismissedElement;

    public HostKeyboard(Ui ui) {
        this.ui = ui;
    }

    /** Control callback thread: a 0x553B payload from a host we asked. Allocates nothing. */
    public void onNotice(byte[] payload) {
        if (!TextInputNotice.valid(payload)) {
            return;
        }
        int kind = TextInputNotice.kind(payload);
        int serial = TextInputNotice.serial(payload);
        int element = TextInputNotice.element(payload);
        boolean post;
        synchronized (mailbox) {
            queuedKind = kind;
            queuedSerial = serial;
            queuedElement = element;
            post = !queued;
            queued = true;
        }
        if (post) {
            ui.post(drain);
        }
    }

    private void drain() {
        int kind, serial, element;
        synchronized (mailbox) {
            if (!queued) {
                return;
            }
            queued = false;
            kind = queuedKind;
            serial = queuedSerial;
            element = queuedElement;
        }
        int action = decide(kind, serial, element, ui.keyboardVisible(), ui.hardwareKeyboard(), ui.mayOpen());
        if (action == SHOW) {
            ui.showKeyboard();
        } else if (action == HIDE) {
            ui.hideKeyboard();
        }
    }

    /**
     * UI thread: what to do with one notice, and the state it leaves. Exposed for tests.
     *
     * @param keyboardVisible the soft keyboard shows now
     * @return {@link #NONE}, {@link #SHOW} or {@link #HIDE}
     */
    int decide(int kind, int serial, int element, boolean keyboardVisible, boolean hardwareKeyboard,
               boolean mayOpen) {
        if (haveSerial && !TextInputNotice.newer(serial, lastSerial)) {
            return NONE;
        }
        haveSerial = true;
        lastSerial = serial;

        if (!keyboardVisible) {
            hidingHere = false;
        }
        // The keyboard Clue opened is gone without Clue closing it: the user closed it.
        if (openedHere && !keyboardVisible) {
            openedHere = false;
            dismissed = true;
            dismissedElement = openedElement;
        }

        if (kind == TextInputNotice.KIND_LOWER) {
            if (openedHere) {
                openedHere = false;
                hidingHere = true;
                return HIDE;
            }
            return NONE;
        }

        // A raise or an update: a text field has the focus.
        // A keyboard Clue is closing counts as closed, so a field that takes the focus right
        // after a lower opens it again.
        if ((keyboardVisible && !hidingHere) || hardwareKeyboard || !mayOpen) {
            return NONE;
        }
        // Element ids come from a TextInputVersion 2 host; 0 names no element.
        if (dismissed && element != 0 && element == dismissedElement) {
            return NONE;
        }
        openedHere = true;
        openedElement = element;
        hidingHere = false;
        return SHOW;
    }

    /** UI thread, when a stream (re)starts: the host's serials and fields start afresh. */
    public void reset() {
        synchronized (mailbox) {
            queued = false;
        }
        haveSerial = false;
        openedHere = false;
        hidingHere = false;
        dismissed = false;
    }
}
