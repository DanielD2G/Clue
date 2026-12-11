package com.clue.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.LinearLayout;

import com.clue.ui.ClueUi;

/**
 * CLUE: a settings card (option-1-v2-topbar.html, {@code .set-card}): radius 14, the surface at 92%
 * with a 1dp hairline, 4dp padding, and 1dp separators between its rows, inset 16dp from each side.
 * A separator next to the focused row is not drawn, so the row's ring stands alone.
 */
public final class SettingsCard extends LinearLayout {
    private final Paint line = new Paint();
    private final float dp;

    public SettingsCard(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        int p = Math.round(4 * dp);
        setPadding(p, p, p, p);
        setBackground(ClueUi.round(0xEB121417, 14 * dp, ClueUi.STROKE, Math.max(1, Math.round(dp))));
        line.setColor(ClueUi.STROKE);
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float h = Math.max(1f, Math.round(dp));
        View prev = null;
        for (int i = 0; i < getChildCount(); i++) {
            View row = getChildAt(i);
            if (row.getVisibility() != VISIBLE) {
                continue;
            }
            if (prev != null && !prev.isFocused() && !row.isFocused()) {
                float y = row.getTop();
                canvas.drawRect(row.getLeft() + 16 * dp, y, row.getRight() - 16 * dp, y + h, line);
            }
            prev = row;
        }
    }
}
