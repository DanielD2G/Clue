package com.clue.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;

import java.util.List;

/**
 * CLUE: shows an activity's context menu (the long-press / Options menu of a tile) as a DroidDeck
 * step-out grown from the tile, instead of the platform dialog. The activity's own
 * onCreateContextMenu fills it and its onContextItemSelected runs the choice, so upstream menu
 * code stays as it is.
 */
public final class ClueMenus {
    private ClueMenus() {
    }

    /**
     * @param host   the full-screen FrameLayout the menu is drawn over
     * @param anchor the view the menu grows from (the tile)
     * @param info   the menu info the activity's menu code expects
     * @param preferLeft grow left of the anchor (a top-right chip) rather than right (a tile)
     * @param danger ids drawn in coral (delete, quit)
     */
    public static void open(final Activity activity, FrameLayout host, View anchor, float anchorCornerPx,
                            View menuView, ContextMenu.ContextMenuInfo info, boolean preferLeft, int... danger) {
        if (StepOut.isOpen(host) || anchor == null) {
            return;
        }
        ClueContextMenu menu = new ClueContextMenu(activity, info);
        activity.onCreateContextMenu(menu, menuView, info);
        List<ClueMenuItem> entries = menu.visibleItems();
        if (entries.isEmpty()) {
            return;
        }

        float dp = activity.getResources().getDisplayMetrics().density;
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8 * dp);
        panel.setPadding(pad, Math.round(14 * dp), pad, pad);

        int offset = 0;
        View[] items;
        TextView title = null;
        if (menu.header != null && menu.header.length() > 0) {
            title = new TextView(activity);
            title.setText(menu.header);
            title.setTextSize(18);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            title.setTextColor(activity.getColor(R.color.clue_launcher_text));
            title.setPadding(Math.round(10 * dp), 0, Math.round(10 * dp), Math.round(10 * dp));
            panel.addView(title);
            offset = 1;
        }
        items = new View[entries.size() + offset];
        if (title != null) {
            items[0] = title;
        }

        final StepOut[] open = new StepOut[1];
        final ClueMenuItem[] chosen = new ClueMenuItem[1];
        LayoutInflater inflater = LayoutInflater.from(activity);
        View first = null;
        for (int i = 0; i < entries.size(); i++) {
            final ClueMenuItem entry = entries.get(i);
            View row = inflater.inflate(R.layout.clue_menu_row, panel, false);
            TextView label = row.findViewById(R.id.clue_menu_row_label);
            label.setText(entry.getTitle());
            boolean isDanger = false;
            for (int d : danger) {
                isDanger |= d == entry.getItemId();
            }
            label.setTextColor(activity.getColor(isDanger ? R.color.clue_danger : R.color.clue_launcher_text));
            row.findViewById(R.id.clue_menu_row_check).setVisibility(
                    entry.isCheckable() && entry.isChecked() ? View.VISIBLE : View.GONE);
            row.setEnabled(entry.isEnabled());
            row.setAlpha(entry.isEnabled() ? 1f : 0.45f);
            row.setOnClickListener(v -> {
                // Run the choice once the menu has folded back into the tile
                chosen[0] = entry;
                open[0].close();
            });
            panel.addView(row);
            items[i + offset] = row;
            if (first == null && entry.isEnabled()) {
                first = row;
            }
        }

        open[0] = StepOut.open(host, anchor, activity.getColor(R.color.clue_accent), anchorCornerPx,
                panel, Math.round(300 * dp), items, first, () -> {
                    activity.onContextMenuClosed(menu);
                    if (chosen[0] != null && !chosen[0].performClick()) {
                        activity.onContextItemSelected(chosen[0]);
                    }
                    menuView.requestFocus();
                }, preferLeft);
    }
}
