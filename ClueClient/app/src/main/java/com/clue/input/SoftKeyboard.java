package com.clue.input;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import com.limelight.LimeLog;

/**
 * The Android side of {@link HostKeyboard}: shows and hides the system's on-screen keyboard over
 * the stream view, the same keyboard the stream menu's manual toggle opens.
 *
 * <p>The stream window takes no room from the keyboard ({@code SOFT_INPUT_ADJUST_NOTHING}): the
 * keyboard draws over the video and the video surface keeps its size and position, so nothing
 * here changes the surface the front buffer is attached to. The mode is set once, when the
 * activity is created and before its window is shown, and only while the setting is on; with
 * the setting off the window keeps the mode it always had.
 *
 * <p>Only from Android 11 on, where the window's insets say whether the keyboard shows. Below
 * that {@link #create} returns null and the setting does nothing.
 */
public final class SoftKeyboard implements HostKeyboard.Ui {

    /** Whether the stream activity may open the keyboard right now. */
    public interface Stream {
        boolean mayOpenKeyboard();
    }

    private final Activity activity;
    private final View streamView;
    private final Stream stream;
    private final InputMethodManager inputManager;

    private SoftKeyboard(Activity activity, View streamView, Stream stream) {
        this.activity = activity;
        this.streamView = streamView;
        this.stream = stream;
        this.inputManager = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    /**
     * Call from {@code onCreate}, after the content view is set. Returns null below Android 11,
     * and then changes nothing.
     */
    public static SoftKeyboard create(Activity activity, View streamView, Stream stream) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null;
        }
        activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        return new SoftKeyboard(activity, streamView, stream);
    }

    @Override
    public void post(Runnable task) {
        activity.runOnUiThread(task);
    }

    @Override
    public boolean keyboardVisible() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false; // never: create() makes none below Android 11
        }
        WindowInsets insets = streamView.getRootWindowInsets();
        return insets != null && insets.isVisible(WindowInsets.Type.ime());
    }

    @Override
    public boolean hardwareKeyboard() {
        Configuration config = activity.getResources().getConfiguration();
        return config.keyboard == Configuration.KEYBOARD_QWERTY
                && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO;
    }

    @Override
    public boolean mayOpen() {
        return !activity.isFinishing() && activity.hasWindowFocus() && stream.mayOpenKeyboard();
    }

    @Override
    public void showKeyboard() {
        LimeLog.info("PC text field focused: opening the keyboard");
        streamView.requestFocus();
        if (!inputManager.showSoftInput(streamView, 0)) {
            // The stream view is no text editor; the manual toggle's path opens the keyboard for it
            inputManager.toggleSoftInput(0, 0);
        }
    }

    @Override
    public void hideKeyboard() {
        LimeLog.info("PC text field lost focus: closing the keyboard");
        inputManager.hideSoftInputFromWindow(streamView.getWindowToken(), 0);
    }
}
