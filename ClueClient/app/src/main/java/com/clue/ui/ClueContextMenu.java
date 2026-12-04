package com.clue.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CLUE: a context menu that only collects items, so an activity's upstream onCreateContextMenu can
 * fill it and {@link ClueMenus} can show the result as a DroidDeck step-out instead of the
 * platform's context-menu dialog.
 */
final class ClueContextMenu implements ContextMenu {
    private final Context context;
    private final ContextMenuInfo info;
    final List<ClueMenuItem> items = new ArrayList<>();
    CharSequence header;

    ClueContextMenu(Context context, ContextMenuInfo info) {
        this.context = context;
        this.info = info;
    }

    List<ClueMenuItem> visibleItems() {
        List<ClueMenuItem> out = new ArrayList<>();
        for (ClueMenuItem i : items) {
            if (i.isVisible()) {
                out.add(i);
            }
        }
        Collections.sort(out, (a, b) -> Integer.compare(a.getOrder(), b.getOrder()));
        return out;
    }

    @Override public ContextMenu setHeaderTitle(int titleRes) { header = context.getString(titleRes); return this; }
    @Override public ContextMenu setHeaderTitle(CharSequence title) { header = title; return this; }
    @Override public ContextMenu setHeaderIcon(int iconRes) { return this; }
    @Override public ContextMenu setHeaderIcon(Drawable icon) { return this; }
    @Override public ContextMenu setHeaderView(View view) { return this; }
    @Override public void clearHeader() { header = null; }

    @Override public MenuItem add(CharSequence title) { return add(0, 0, 0, title); }
    @Override public MenuItem add(int titleRes) { return add(0, 0, 0, titleRes); }
    @Override public MenuItem add(int groupId, int itemId, int order, int titleRes) { return add(groupId, itemId, order, context.getString(titleRes)); }
    @Override public MenuItem add(int groupId, int itemId, int order, CharSequence title) {
        ClueMenuItem item = new ClueMenuItem(context, groupId, itemId, order, title, info);
        items.add(item);
        return item;
    }
    @Override public SubMenu addSubMenu(CharSequence title) { throw new UnsupportedOperationException(); }
    @Override public SubMenu addSubMenu(int titleRes) { throw new UnsupportedOperationException(); }
    @Override public SubMenu addSubMenu(int groupId, int itemId, int order, CharSequence title) { throw new UnsupportedOperationException(); }
    @Override public SubMenu addSubMenu(int groupId, int itemId, int order, int titleRes) { throw new UnsupportedOperationException(); }
    @Override public int addIntentOptions(int groupId, int itemId, int order, ComponentName caller, Intent[] specifics, Intent intent, int flags, MenuItem[] outSpecificItems) { return 0; }
    @Override public void removeItem(int id) { items.removeIf(i -> i.getItemId() == id); }
    @Override public void removeGroup(int groupId) { items.removeIf(i -> i.getGroupId() == groupId); }
    @Override public void clear() { items.clear(); }
    @Override public void setGroupCheckable(int group, boolean checkable, boolean exclusive) { for (ClueMenuItem i : items) if (i.getGroupId() == group) i.setCheckable(checkable); }
    @Override public void setGroupVisible(int group, boolean visible) { for (ClueMenuItem i : items) if (i.getGroupId() == group) i.setVisible(visible); }
    @Override public void setGroupEnabled(int group, boolean enabled) { for (ClueMenuItem i : items) if (i.getGroupId() == group) i.setEnabled(enabled); }
    @Override public boolean hasVisibleItems() { return !visibleItems().isEmpty(); }
    @Override public MenuItem findItem(int id) { for (ClueMenuItem i : items) if (i.getItemId() == id) return i; return null; }
    @Override public int size() { return items.size(); }
    @Override public MenuItem getItem(int index) { return items.get(index); }
    @Override public void close() { }
    @Override public boolean performShortcut(int keyCode, KeyEvent event, int flags) { return false; }
    @Override public boolean isShortcutKey(int keyCode, KeyEvent event) { return false; }
    @Override public boolean performIdentifierAction(int id, int flags) { return false; }
    @Override public void setQwertyMode(boolean isQwerty) { }
}
