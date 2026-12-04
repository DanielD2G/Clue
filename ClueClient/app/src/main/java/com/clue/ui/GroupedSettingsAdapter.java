package com.clue.ui;

import android.database.DataSetObservable;
import android.database.DataSetObserver;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.TwoStatePreference;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListAdapter;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.preferences.ConfirmDeleteOscPreference;
import com.limelight.preferences.SeekBarPreference;

/**
 * CLUE: wraps the preference list adapter so the rows between two category headers read as
 * one DroidDeck SettingsGroup card: a 14dp rounded surface with a 1dp line border and 1dp
 * dividers between rows. Each row gets the background for its place in the group (first,
 * middle, last or only).
 *
 * It also filters: a {@link Filter} picks which categories and rows are shown (the current
 * settings tab, or the search matches), without touching the preference tree, so listeners
 * and dependencies keep working. A category header is shown only when one of its rows is.
 * Positions given to the list are mapped back with {@link #toBasePosition(int)}.
 *
 * Rows get DroidDeck's trailing controls: a dropdown box with the current value on list
 * rows, the same box with the value on slider rows, and an "Open"-style button on rows that
 * open something. They are decoration only; the whole row stays the click and focus target.
 */
public class GroupedSettingsAdapter implements ListAdapter {
    public interface Filter {
        boolean showCategory(PreferenceCategory category);
        boolean showPreference(PreferenceCategory category, Preference preference);
    }

    private static final int KIND_DROPDOWN = 1;
    private static final int KIND_VALUE = 2;
    private static final int KIND_BUTTON = 3;

    private final ListAdapter base;
    private final DataSetObservable observers = new DataSetObservable();
    private Filter filter;
    private int[] visible = new int[0];
    private int visibleCount;

    public GroupedSettingsAdapter(ListAdapter base) {
        this.base = base;
        base.registerDataSetObserver(new DataSetObserver() {
            @Override
            public void onChanged() {
                refilter();
            }

            @Override
            public void onInvalidated() {
                recompute();
                observers.notifyInvalidated();
            }
        });
        recompute();
    }

    public ListAdapter getBase() {
        return base;
    }

    public void setFilter(Filter filter) {
        this.filter = filter;
        refilter();
    }

    /** Re-runs the filter (the tab or the search text changed). */
    public void refilter() {
        recompute();
        observers.notifyChanged();
    }

    /** Position in the wrapped adapter of the row shown at {@code position}. */
    public int toBasePosition(int position) {
        return position >= 0 && position < visibleCount ? visible[position] : position;
    }

    private void recompute() {
        int count = base.getCount();
        if (visible.length < count) {
            visible = new int[count];
        }
        int n = 0;
        PreferenceCategory category = null;
        boolean categoryShown = true;
        int pendingHeader = -1;
        for (int i = 0; i < count; i++) {
            Object item = base.getItem(i);
            if (item instanceof PreferenceCategory) {
                category = (PreferenceCategory) item;
                categoryShown = filter == null || filter.showCategory(category);
                pendingHeader = i;
                continue;
            }
            if (!categoryShown) {
                continue;
            }
            if (filter != null && item instanceof Preference
                    && !filter.showPreference(category, (Preference) item)) {
                continue;
            }
            if (pendingHeader >= 0) {
                visible[n++] = pendingHeader;
                pendingHeader = -1;
            }
            visible[n++] = i;
        }
        visibleCount = n;
    }

    static boolean isHeader(Object item) {
        return item instanceof PreferenceCategory;
    }

    /** Background for the row at {@code position} given its neighbours. */
    static int backgroundFor(boolean headerAbove, boolean headerBelow) {
        if (headerAbove && headerBelow) {
            return R.drawable.clue_pref_group_single;
        }
        if (headerAbove) {
            return R.drawable.clue_pref_group_top;
        }
        if (headerBelow) {
            return R.drawable.clue_pref_group_bottom;
        }
        return R.drawable.clue_pref_group_mid;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Object item = getItem(position);
        View view = base.getView(toBasePosition(position), convertView, parent);
        if (view != null && !isHeader(item)) {
            boolean above = position == 0 || isHeader(getItem(position - 1));
            boolean below = position == visibleCount - 1 || isHeader(getItem(position + 1));
            // Layer-list insets would otherwise become the row's padding
            int l = view.getPaddingLeft(), t = view.getPaddingTop();
            int r = view.getPaddingRight(), b = view.getPaddingBottom();
            view.setBackgroundResource(backgroundFor(above, below));
            view.setPadding(l, t, r, b);
            bindControl(view, item);
        }
        return view;
    }

    private static void bindControl(View row, Object item) {
        View frameView = row.findViewById(android.R.id.widget_frame);
        if (!(frameView instanceof ViewGroup) || !(item instanceof Preference)) {
            return;
        }
        Preference pref = (Preference) item;
        int kind;
        CharSequence text;
        if (pref instanceof TwoStatePreference) {
            return; // switch widget
        }
        else if (pref instanceof ListPreference) {
            kind = KIND_DROPDOWN;
            text = ((ListPreference) pref).getEntry();
        }
        else if (pref instanceof SeekBarPreference) {
            kind = KIND_VALUE;
            text = ((SeekBarPreference) pref).getValueText();
        }
        else if (pref.getWidgetLayoutResource() != 0) {
            return; // the preference brings its own widget
        }
        else {
            kind = KIND_BUTTON;
            int label = R.string.clue_set_open;
            if (pref instanceof ConfirmDeleteOscPreference) {
                label = R.string.clue_set_reset;
            }
            else if ("import_special_button_file".equals(pref.getKey())) {
                label = R.string.clue_set_import;
            }
            text = row.getContext().getString(label);
        }

        ViewGroup frame = (ViewGroup) frameView;
        View control = frame.findViewById(R.id.clue_set_control);
        if (control != null && !Integer.valueOf(kind).equals(control.getTag())) {
            frame.removeView(control);
            control = null;
        }
        if (control == null) {
            control = LayoutInflater.from(row.getContext()).inflate(
                    kind == KIND_BUTTON ? R.layout.clue_set_row_button : R.layout.clue_set_row_dropdown,
                    frame, false);
            control.setTag(kind);
            if (kind == KIND_VALUE) {
                control.findViewById(R.id.clue_set_caret).setVisibility(View.GONE);
            }
            frame.addView(control);
        }
        TextView value = kind == KIND_BUTTON ? (TextView) control : control.findViewById(R.id.clue_set_value);
        value.setText(text != null ? text : "");
        control.setEnabled(pref.isEnabled());
        control.setAlpha(pref.isEnabled() ? 1f : 0.45f);
        frame.setVisibility(View.VISIBLE);
    }

    @Override public boolean areAllItemsEnabled() { return false; }
    // Group titles are never a D-pad stop (the base adapter reports categories as selectable)
    @Override public boolean isEnabled(int position) { return !isHeader(getItem(position)) && base.isEnabled(toBasePosition(position)); }
    @Override public void registerDataSetObserver(DataSetObserver observer) { observers.registerObserver(observer); }
    @Override public void unregisterDataSetObserver(DataSetObserver observer) { observers.unregisterObserver(observer); }
    @Override public int getCount() { return visibleCount; }
    @Override public Object getItem(int position) { return base.getItem(toBasePosition(position)); }
    @Override public long getItemId(int position) { return base.getItemId(toBasePosition(position)); }
    @Override public boolean hasStableIds() { return base.hasStableIds(); }
    @Override public int getItemViewType(int position) { return base.getItemViewType(toBasePosition(position)); }
    @Override public int getViewTypeCount() { return base.getViewTypeCount(); }
    @Override public boolean isEmpty() { return visibleCount == 0; }
}
