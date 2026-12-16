package com.clue.settings;

import android.app.Activity;
import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;
import com.limelight.R;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.preferences.SeekBarPreference;

import java.util.Locale;

/**
 * CLUE: Settings > Controller > Test controller. A full page with the controller drawn in the
 * middle ({@link ControllerView}), live, and a compact panel on each side: the stick's x and y,
 * whether it is inside its dead zone, the trigger, and the stick's dead-zone slider, which resizes
 * the circle as it moves.
 *
 * While it tests, every key and stick of an Android gamepad is the pad's own: nothing navigates.
 * Holding B alone for 1.5 s leaves (a ring fills around B), and so do Android's Back and the back
 * button. Holding Start alone for 1.5 s moves to the dead zones: up and down pick a slider, left
 * and right move it, B goes back to testing. The pad still draws meanwhile.
 *
 * Pads on Clue's own USB drivers are not seen here (see {@link PadInput}). UI thread only.
 */
final class ControllerTestPage extends SettingsOverlay implements InputManager.InputDeviceListener {
    private static final long HOLD_MS = 1500;
    private static final long TICK_MS = 16;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final PadInput pad = new PadInput();
    private final ControllerView view;
    private final SeekBarPreference[] prefs;
    private final TextView[] axisX = new TextView[2], axisY = new TextView[2], status = new TextView[2],
            dzValue = new TextView[2], trigger = new TextView[2];
    private final SettingsSlider[] sliders = new SettingsSlider[2];
    private final LinearLayout[] sliderRows = new LinearLayout[2];
    private final InputManager input;

    private boolean adjusting;
    private int selected;     // the slider the D-pad moves: 0 left, 1 right
    private int last;         // the buttons held at the previous event
    private int holdFlag;     // B or Start, held alone; 0: none
    private long holdSince;
    private boolean readoutsDue;

    private final Runnable tick = this::tick;
    private final Runnable readouts = this::updateReadouts;

    ControllerTestPage(Activity a, ClueLegend legend, SeekBarPreference left, SeekBarPreference right) {
        super(a, legend);
        prefs = new SeekBarPreference[]{left, right};
        input = (InputManager) a.getSystemService(Context.INPUT_SERVICE);
        setBackground(new Backdrop());

        // The header: back, the title and what to do
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(a);
        back.setBackground(ClueUi.boxButton(a));
        back.setFocusable(false);
        back.setClickable(true);
        back.setContentDescription(a.getString(R.string.clue_test_back));
        ClueUi.press(back);
        View icon = ClueUi.icon(a, R.drawable.clue_ic_back, ClueUi.TEXT, 22);
        back.addView(icon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        back.setOnClickListener(v -> close(KeyEvent.KEYCODE_UNKNOWN));
        header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = ClueUi.text(a, 24, ClueUi.TEXT, 700);
        title.setText(R.string.clue_test_title);
        titles.addView(title);
        TextView sub = ClueUi.text(a, 14, ClueUi.TEXT_DIM, 400);
        sub.setText(R.string.clue_test_sub);
        titles.addView(sub, margins(0, 4));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(16);
        header.addView(titles, tlp);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(32);
        hlp.topMargin = dp(24);
        addView(header, hlp);

        // The body: a panel, the controller, a panel
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        view = new ControllerView(a);
        body.addView(panel(0), new LinearLayout.LayoutParams(dp(232), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        vlp.leftMargin = vlp.rightMargin = dp(16);
        body.addView(view, vlp);
        body.addView(panel(1), new LinearLayout.LayoutParams(dp(232), ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        blp.leftMargin = blp.rightMargin = dp(32);
        blp.topMargin = dp(96);
        blp.bottomMargin = dp(72);
        addView(body, blp);

        for (int i = 0; i < 2; i++) {
            showDeadzone(i, false);
        }
        updateReadouts();
    }

    // One side's panel: the stick's readouts, its dead zone, its trigger
    private View panel(final int side) {
        LinearLayout p = new LinearLayout(a);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(16), dp(16), dp(16), dp(16));
        p.setBackground(ClueUi.round(0xEB121417, ClueUi.dpf(a, 14), ClueUi.STROKE, Math.max(1, dp(1))));
        p.addView(ClueUi.sectionLabel(a, a.getString(side == 0 ? R.string.clue_test_left : R.string.clue_test_right)));
        axisX[side] = ClueUi.text(a, 15, ClueUi.TEXT, 500);
        p.addView(axisX[side], margins(0, 12));
        axisY[side] = ClueUi.text(a, 15, ClueUi.TEXT, 500);
        p.addView(axisY[side], margins(0, 6));
        status[side] = ClueUi.text(a, 13, ClueUi.TEXT_DIM, 400);
        p.addView(status[side], margins(0, 6));

        // The dead zone: a title, its value, the slider (dragged, or moved by the D-pad in adjust mode)
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(10));
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        TextView name = ClueUi.text(a, 14, ClueUi.TEXT, 500);
        name.setText(R.string.clue_test_deadzone);
        head.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dzValue[side] = ClueUi.text(a, 14, ClueUi.TEXT, 500);
        head.addView(dzValue[side]);
        row.addView(head);
        sliders[side] = new SettingsSlider(a);
        sliders[side].setOnDrag(f -> drag(side, f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        slp.leftMargin = -dp(9);
        row.addView(sliders[side], slp);
        sliderRows[side] = row;
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(14);
        rlp.leftMargin = rlp.rightMargin = -dp(10);
        p.addView(row, rlp);

        trigger[side] = ClueUi.text(a, 15, ClueUi.TEXT, 500);
        p.addView(trigger[side], margins(0, 14));
        return p;
    }

    // ---------- the overlay ----------

    @Override
    void onShown() {
        input.registerInputDeviceListener(this, main);
        updateConnected();
    }

    @Override
    void onClosing() {
        input.unregisterInputDeviceListener(this);
        main.removeCallbacks(tick);
        main.removeCallbacks(readouts);
    }

    @Override
    boolean usesFocus() {
        return false;
    }

    @Override
    boolean dispatchKey(KeyEvent e) {
        if (!pad.onKey(e)) {
            return false;
        }
        changed(e.getEventTime());
        return true;
    }

    @Override
    boolean dispatchMotion(MotionEvent e) {
        if (!pad.onMotion(e)) {
            return false;
        }
        changed(e.getEventTime());
        return true;
    }

    @Override
    void back() {
        close(KeyEvent.KEYCODE_UNKNOWN);
    }

    @Override
    void updateLegend() {
        if (adjusting) {
            legend.set(new ClueLegend.Hint("↕", a.getString(R.string.clue_test_legend_choose), null),
                    new ClueLegend.Hint("↔", a.getString(R.string.clue_settings_legend_adjust), null),
                    new ClueLegend.Hint("B", a.getString(R.string.clue_test_legend_test), () -> setAdjusting(false)));
        } else {
            legend.set(new ClueLegend.Hint("Start", a.getString(R.string.clue_test_legend_adjust), () -> setAdjusting(true)),
                    new ClueLegend.Hint("B", a.getString(R.string.clue_test_legend_leave), this::back));
        }
    }

    // ---------- the pad ----------

    // The pad's state moved: draw it, then B / Start holds, or the adjust mode's D-pad
    private void changed(long now) {
        int m = pad.mask();
        view.setDevice(pad.deviceName);
        view.setState(m, pad.lx, pad.ly, pad.rx, pad.ry, pad.lt, pad.rt);
        if (!readoutsDue) {
            readoutsDue = true;
            postOnAnimation(readouts); // once a frame, however fast the pad reports
        }
        int pressed = m & ~last, released = last & ~m;
        last = m;
        if (adjusting) {
            if ((pressed & ControllerPacket.UP_FLAG) != 0) {
                select(0);
            } else if ((pressed & ControllerPacket.DOWN_FLAG) != 0) {
                select(1);
            }
            if ((pressed & ControllerPacket.LEFT_FLAG) != 0) {
                nudge(selected, -1);
            } else if ((pressed & ControllerPacket.RIGHT_FLAG) != 0) {
                nudge(selected, 1);
            }
            if ((released & ControllerPacket.B_FLAG) != 0) {
                setAdjusting(false);
            }
            return;
        }
        int alone = m == ControllerPacket.B_FLAG || m == ControllerPacket.PLAY_FLAG ? m : 0;
        if (alone != holdFlag) {
            holdFlag = alone;
            holdSince = now;
            main.removeCallbacks(tick);
            if (alone != 0) {
                main.postDelayed(tick, TICK_MS);
            } else {
                view.setHold(0, 0);
            }
        }
    }

    // A B or Start hold grows its ring; at 1.5 s it leaves or moves to the dead zones
    private void tick() {
        if (holdFlag == 0 || isClosing()) {
            return;
        }
        float f = (SystemClock.uptimeMillis() - holdSince) / (float) HOLD_MS;
        if (f < 1f) {
            view.setHold(holdFlag, f);
            main.postDelayed(tick, TICK_MS);
            return;
        }
        int done = holdFlag;
        holdFlag = 0;
        view.setHold(0, 0);
        if (done == ControllerPacket.B_FLAG) {
            close(KeyEvent.KEYCODE_BUTTON_B); // B is still down: its release must not leave Settings' rows too
        } else {
            setAdjusting(true);
        }
    }

    private void setAdjusting(boolean on) {
        if (adjusting == on || isClosing()) {
            return;
        }
        adjusting = on;
        holdFlag = 0;
        main.removeCallbacks(tick);
        view.setHold(0, 0);
        select(selected);
        updateLegend();
    }

    private void select(int side) {
        selected = side;
        for (int i = 0; i < 2; i++) {
            boolean on = adjusting && i == side;
            sliderRows[i].setBackground(on ? ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.08f), ClueUi.dpf(a, 10), ClueUi.ACCENT, dp(2)) : null);
            sliders[i].setActive(on);
        }
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        updateConnected();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        if (deviceId == pad.deviceId) {
            pad.clear();
            last = 0;
            holdFlag = 0;
            view.setHold(0, 0);
            view.setState(0, 0, 0, 0, 0, 0, 0);
            view.setDevice(null);
            updateReadouts();
        }
        updateConnected();
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        updateConnected();
    }

    private void updateConnected() {
        if (PadInput.anyPad()) {
            view.setMessage(null, null);
        } else {
            view.setMessage(a.getString(R.string.clue_test_connect), a.getString(R.string.clue_test_connect_sub));
        }
    }

    // ---------- readouts and dead zones ----------

    private void updateReadouts() {
        readoutsDue = false;
        stick(0, pad.lx, pad.ly);
        stick(1, pad.rx, pad.ry);
        trigger[0].setText(a.getString(R.string.clue_test_trigger, "LT", Math.round(pad.lt * 100)));
        trigger[1].setText(a.getString(R.string.clue_test_trigger, "RT", Math.round(pad.rt * 100)));
    }

    private void stick(int side, float x, float y) {
        axisX[side].setText(a.getString(R.string.clue_test_axis, "X", String.format(Locale.US, "%+.2f", x)));
        axisY[side].setText(a.getString(R.string.clue_test_axis, "Y", String.format(Locale.US, "%+.2f", y)));
        float dz = deadzone(side);
        boolean out = ControllerView.outside(x, y, dz);
        status[side].setText(out ? R.string.clue_test_active
                : x * x + y * y > 0.0004f ? R.string.clue_test_in_deadzone : R.string.clue_test_rest);
        status[side].setTextColor(out ? ClueUi.ACCENT : ClueUi.TEXT_DIM);
    }

    // As ControllerHandler: 1 % is the smallest dead zone a stream uses
    private float deadzone(int side) {
        return prefs[side] == null ? 0.07f : Math.max(1, prefs[side].getValue()) / 100f;
    }

    private void showDeadzone(int side, boolean animate) {
        SeekBarPreference sp = prefs[side];
        if (sp == null) {
            sliderRows[side].setVisibility(View.GONE);
        } else {
            int v = sp.getValue();
            sliders[side].setFraction((v - sp.getMin()) / (float) Math.max(1, sp.getMax() - sp.getMin()), animate);
            dzValue[side].setText(RowText.sliderText(sp, v));
        }
        view.setDeadzones(deadzone(0), deadzone(1));
    }

    private void set(int side, int value) {
        SeekBarPreference sp = prefs[side];
        if (sp == null) {
            return;
        }
        int n = Math.max(sp.getMin(), Math.min(sp.getMax(), value));
        if (n != sp.getValue()) {
            sp.setValueFromUi(n);
            showDeadzone(side, true);
            updateReadouts();
        }
    }

    private void nudge(int side, int d) {
        if (prefs[side] != null) {
            set(side, prefs[side].getValue() + d);
        }
    }

    private void drag(int side, float fraction) {
        SeekBarPreference sp = prefs[side];
        if (sp != null) {
            set(side, Math.round(sp.getMin() + Math.max(0f, Math.min(1f, fraction)) * (sp.getMax() - sp.getMin())));
        }
    }

    // ---------- small builders ----------

    private int dp(float v) {
        return ClueUi.dp(a, v);
    }

    private LinearLayout.LayoutParams margins(int left, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(left);
        lp.topMargin = dp(top);
        return lp;
    }
}
