package com.clue.ui;

import android.database.DataSetObserver;
import android.preference.PreferenceCategory;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListAdapter;

import com.limelight.R;

/**
 * CLUE: wraps the preference list adapter so the rows between two category headers read as
 * one DroidDeck SettingsGroup card: a 14dp rounded surface with a 1dp line border and 1dp
 * dividers between rows. Each row gets the background for its place in the group (first,
 * middle, last or only); positions, items and view types are passed through untouched, so
 * PreferenceScreen's click handling and the category column keep working.
 */
public class GroupedSettingsAdapter implements ListAdapter {
    private final ListAdapter base;

    public GroupedSettingsAdapter(ListAdapter base) {
        this.base = base;
    }

    public ListAdapter getBase() {
        return base;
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
        View view = base.getView(position, convertView, parent);
        if (view != null && !isHeader(base.getItem(position))) {
            int count = base.getCount();
            boolean above = position == 0 || isHeader(base.getItem(position - 1));
            boolean below = position == count - 1 || isHeader(base.getItem(position + 1));
            // Layer-list insets would otherwise become the row's padding
            int l = view.getPaddingLeft(), t = view.getPaddingTop();
            int r = view.getPaddingRight(), b = view.getPaddingBottom();
            view.setBackgroundResource(backgroundFor(above, below));
            view.setPadding(l, t, r, b);
        }
        return view;
    }

    @Override public boolean areAllItemsEnabled() { return base.areAllItemsEnabled(); }
    @Override public boolean isEnabled(int position) { return base.isEnabled(position); }
    @Override public void registerDataSetObserver(DataSetObserver observer) { base.registerDataSetObserver(observer); }
    @Override public void unregisterDataSetObserver(DataSetObserver observer) { base.unregisterDataSetObserver(observer); }
    @Override public int getCount() { return base.getCount(); }
    @Override public Object getItem(int position) { return base.getItem(position); }
    @Override public long getItemId(int position) { return base.getItemId(position); }
    @Override public boolean hasStableIds() { return base.hasStableIds(); }
    @Override public int getItemViewType(int position) { return base.getItemViewType(position); }
    @Override public int getViewTypeCount() { return base.getViewTypeCount(); }
    @Override public boolean isEmpty() { return base.isEmpty(); }
}
