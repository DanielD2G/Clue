package com.clue.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.view.ActionProvider;
import android.view.ContextMenu;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;

/**
 * CLUE: a plain menu item for {@link ClueContextMenu}. It only keeps what the launcher's context
 * menus use (id, order, title, checkable/checked, visible, enabled) and hands back the menu info,
 * so upstream onContextItemSelected code works unchanged.
 */
final class ClueMenuItem implements MenuItem {
    private final Context context;
    private final int group, id, order;
    private final ContextMenu.ContextMenuInfo info;
    private CharSequence title;
    private boolean checkable, checked, visible = true, enabled = true;
    private OnMenuItemClickListener click;
    private Intent intent;

    ClueMenuItem(Context context, int group, int id, int order, CharSequence title, ContextMenu.ContextMenuInfo info) {
        this.context = context;
        this.group = group;
        this.id = id;
        this.order = order;
        this.title = title;
        this.info = info;
    }

    boolean performClick() {
        return click != null && click.onMenuItemClick(this);
    }

    @Override public int getItemId() { return id; }
    @Override public int getGroupId() { return group; }
    @Override public int getOrder() { return order; }
    @Override public MenuItem setTitle(CharSequence t) { title = t; return this; }
    @Override public MenuItem setTitle(int t) { title = context.getString(t); return this; }
    @Override public CharSequence getTitle() { return title; }
    @Override public MenuItem setTitleCondensed(CharSequence t) { return this; }
    @Override public CharSequence getTitleCondensed() { return title; }
    @Override public MenuItem setIcon(Drawable icon) { return this; }
    @Override public MenuItem setIcon(int iconRes) { return this; }
    @Override public Drawable getIcon() { return null; }
    @Override public MenuItem setIntent(Intent i) { intent = i; return this; }
    @Override public Intent getIntent() { return intent; }
    @Override public MenuItem setShortcut(char numericChar, char alphaChar) { return this; }
    @Override public MenuItem setNumericShortcut(char numericChar) { return this; }
    @Override public char getNumericShortcut() { return 0; }
    @Override public MenuItem setAlphabeticShortcut(char alphaChar) { return this; }
    @Override public char getAlphabeticShortcut() { return 0; }
    @Override public MenuItem setCheckable(boolean c) { checkable = c; return this; }
    @Override public boolean isCheckable() { return checkable; }
    @Override public MenuItem setChecked(boolean c) { checked = c; return this; }
    @Override public boolean isChecked() { return checked; }
    @Override public MenuItem setVisible(boolean v) { visible = v; return this; }
    @Override public boolean isVisible() { return visible; }
    @Override public MenuItem setEnabled(boolean e) { enabled = e; return this; }
    @Override public boolean isEnabled() { return enabled; }
    @Override public boolean hasSubMenu() { return false; }
    @Override public SubMenu getSubMenu() { return null; }
    @Override public MenuItem setOnMenuItemClickListener(OnMenuItemClickListener l) { click = l; return this; }
    @Override public ContextMenu.ContextMenuInfo getMenuInfo() { return info; }
    @Override public void setShowAsAction(int actionEnum) { }
    @Override public MenuItem setShowAsActionFlags(int actionEnum) { return this; }
    @Override public MenuItem setActionView(View view) { return this; }
    @Override public MenuItem setActionView(int resId) { return this; }
    @Override public View getActionView() { return null; }
    @Override public MenuItem setActionProvider(ActionProvider actionProvider) { return this; }
    @Override public ActionProvider getActionProvider() { return null; }
    @Override public boolean expandActionView() { return false; }
    @Override public boolean collapseActionView() { return false; }
    @Override public boolean isActionViewExpanded() { return false; }
    @Override public MenuItem setOnActionExpandListener(OnActionExpandListener listener) { return this; }
}
