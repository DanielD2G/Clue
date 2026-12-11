package com.clue.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.database.DataSetObserver;
import android.util.AttributeSet;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.limelight.R;

import java.util.BitSet;

// CLUE: the launcher's row of tiles (PcView / AppView), in the style of DroidDeck's home row.
//
// It shows the items of a regular BaseAdapter in one row of equal tiles. The row itself is the only
// focusable view: D-pad/stick left and right move the selection (left from the first tile leaves to
// the view in nextFocusLeft, the rail), A (or center/enter) activates it, Y (or menu) asks for its
// options. The selected tile gets DroidDeck's focus: a 2dp accent ring over a 14% accent wash and a
// slight lift in scale (the ring dims when focus is elsewhere). On touch, the row scrolls freely, a
// tap on another tile selects it, a tap on the selected tile activates it and a long press asks for
// its options.
//
// Items are bound lazily (only around the viewport), because CachedAppAssetLoader drops loads when
// too many are queued at once, and big libraries would otherwise inflate and load everything.
// Nothing is allocated while scrolling or drawing.
public class CoverCarousel extends HorizontalScrollView {
    public interface Listener {
        void onSelectionChanged(int position);
        void onItemActivated(int position);
        void onItemOptions(int position);
        // cover is null while the selected item has no cover art (yet)
        void onSelectedCoverChanged(int position, Drawable cover);
        void onMetricsChanged(CoverCarousel carousel);
    }

    // Lets the owner fill parts of a tile the adapter doesn't know about (subtitle, badge)
    public interface TileBinder {
        void bindTile(int position, View tile);
    }

    private static final float FOCUS_SCALE = 1.04f;
    private static final int BIND_MARGIN = 3;
    private static final long SCALE_MS = 220;

    private final Track track;
    private final int gap, inset, focusPad, radius, ring, tileW, tileH;
    private int viewportW;
    private final Interpolator ease;

    private BaseAdapter adapter;
    private boolean observerRegistered;
    private Listener listener;
    private TileBinder tileBinder;
    private final BitSet bound = new BitSet();
    private int selected = -1;
    private Object selectedItem;
    private int pendingScrollX = -1;

    private final Paint washPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF drawRect = new RectF();

    private final DataSetObserver observer = new DataSetObserver() {
        @Override
        public void onChanged() {
            syncWithAdapter(false);
        }

        @Override
        public void onInvalidated() {
            syncWithAdapter(true);
        }
    };

    private final android.animation.ValueAnimator.AnimatorUpdateListener scaleUpdate =
            new android.animation.ValueAnimator.AnimatorUpdateListener() {
        @Override
        public void onAnimationUpdate(android.animation.ValueAnimator animation) {
            track.invalidate();
        }
    };

    private final ViewOutlineProvider cardOutline = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
        }
    };

    private final OnClickListener cardClick = new OnClickListener() {
        @Override
        public void onClick(View v) {
            int i = track.indexOfChild(v);
            if (i < 0) {
                return;
            }
            if (i == selected) {
                if (listener != null) {
                    listener.onItemActivated(i);
                }
            }
            else {
                setSelection(i, true);
            }
        }
    };

    private final OnLongClickListener cardLongClick = new OnLongClickListener() {
        @Override
        public boolean onLongClick(View v) {
            int i = track.indexOfChild(v);
            if (i < 0) {
                return false;
            }
            setSelection(i, true);
            if (listener != null) {
                listener.onItemOptions(i);
            }
            return true;
        }
    };

    private final CoverImageView.Listener coverListener = new CoverImageView.Listener() {
        @Override
        public void onCoverChanged(CoverImageView view) {
            if (selected >= 0 && selected < track.getChildCount() && isInside(view, track.getChildAt(selected))) {
                notifySelectedCover();
            }
        }
    };

    public CoverCarousel(Context context) {
        this(context, null);
    }

    public CoverCarousel(Context context, AttributeSet attrs) {
        super(context, attrs);

        gap = getResources().getDimensionPixelSize(R.dimen.clue_home_tile_gap);
        inset = getResources().getDimensionPixelSize(R.dimen.clue_home_content_start);
        focusPad = getResources().getDimensionPixelSize(R.dimen.clue_home_tile_focus_pad);
        radius = getResources().getDimensionPixelSize(R.dimen.clue_launcher_card_radius);
        tileW = getResources().getDimensionPixelSize(R.dimen.clue_home_tile_width);
        tileH = getResources().getDimensionPixelSize(R.dimen.clue_home_tile_height);
        ring = Math.round(2 * getResources().getDisplayMetrics().density);
        ease = AnimationUtils.loadInterpolator(context, R.interpolator.clue_ease);

        int accent = getResources().getColor(R.color.clue_accent);
        washPaint.setColor(accent);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(ring);
        ringPaint.setColor(accent); // CLUE: DroidDeck focus ring is the accent

        // The scroll math below assumes left-to-right
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setHorizontalScrollBarEnabled(false);
        setFillViewport(false);
        setClipToPadding(false);
        // Tiles never take focus. This also keeps focus here when a key leaves touch mode,
        // instead of ViewRootImpl moving it to the first focusable view of the window.
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

        track = new Track(context);
        track.setPadding(inset, focusPad, inset, focusPad);
        addView(track, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    // Set before setAdapter(), or call notifyDataSetChanged() on the adapter afterwards
    public void setTileBinder(TileBinder binder) {
        this.tileBinder = binder;
    }

    public void setAdapter(BaseAdapter newAdapter) {
        unregisterObserver();
        adapter = newAdapter;
        selected = -1;
        selectedItem = null;
        if (isAttachedToWindow()) {
            registerObserver();
        }
        syncWithAdapter(true);
    }

    public void activateSelection() {
        if (selected >= 0 && listener != null) {
            listener.onItemActivated(selected);
        }
    }

    public int getSelection() {
        return selected;
    }

    public View getSelectedView() {
        if (selected < 0 || selected >= track.getChildCount()) {
            return null;
        }
        bind(selected);
        return track.getChildAt(selected);
    }

    public void setSelection(int index, boolean animate) {
        if (adapter == null || track.getChildCount() == 0) {
            return;
        }
        index = Math.max(0, Math.min(index, track.getChildCount() - 1));

        boolean changed = index != selected;
        int previous = selected;
        selected = index;
        selectedItem = adapter.getItem(index);

        bind(index);
        if (previous >= 0 && previous < track.getChildCount() && previous != index) {
            applyScale(track.getChildAt(previous), false, animate);
        }
        applyScale(track.getChildAt(index), true, animate);
        scrollToShow(index, animate);

        if (changed && listener != null) {
            listener.onSelectionChanged(index);
            notifySelectedCover();
        }
        track.invalidate();
    }

    private static boolean isInside(View view, View ancestor) {
        for (Object p = view.getParent(); p instanceof View; p = ((View) p).getParent()) {
            if (p == ancestor) {
                return true;
            }
        }
        return false;
    }

    private void registerObserver() {
        if (adapter != null && !observerRegistered) {
            adapter.registerDataSetObserver(observer);
            observerRegistered = true;
        }
    }

    private void unregisterObserver() {
        if (adapter != null && observerRegistered) {
            adapter.unregisterDataSetObserver(observer);
            observerRegistered = false;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (adapter != null && !observerRegistered) {
            registerObserver();
            // We may have missed changes while detached
            syncWithAdapter(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        unregisterObserver();
    }

    private void syncWithAdapter(boolean dropViews) {
        if (dropViews) {
            track.removeAllViews();
        }

        int count = adapter != null ? adapter.getCount() : 0;
        while (track.getChildCount() > count) {
            track.removeViewAt(track.getChildCount() - 1);
        }
        while (track.getChildCount() < count) {
            track.addView(new Placeholder(getContext()), newTileParams());
        }
        bound.clear();

        // Keep the same item selected if it is still there
        int newSelection = -1;
        if (count > 0) {
            if (selectedItem != null) {
                for (int i = 0; i < count; i++) {
                    if (adapter.getItem(i) == selectedItem) {
                        newSelection = i;
                        break;
                    }
                }
            }
            if (newSelection < 0) {
                newSelection = Math.max(0, Math.min(selected, count - 1));
            }
        }
        selected = newSelection;
        selectedItem = newSelection >= 0 ? adapter.getItem(newSelection) : null;

        for (int i = 0; i < count; i++) {
            applyScale(track.getChildAt(i), i == selected, false);
        }
        if (selected >= 0) {
            scrollToShow(selected, false);
        }
        track.requestLayout();

        bindWindow();

        if (listener != null) {
            listener.onSelectionChanged(selected);
            notifySelectedCover();
        }
    }

    private LinearLayout.LayoutParams newTileParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
        lp.rightMargin = gap;
        return lp;
    }

    private void notifySelectedCover() {
        if (listener == null) {
            return;
        }
        Drawable cover = null;
        View card = selected >= 0 && selected < track.getChildCount() ? track.getChildAt(selected) : null;
        if (card != null) {
            View image = card.findViewById(R.id.grid_image);
            if (image instanceof CoverImageView) {
                cover = ((CoverImageView) image).getDrawable();
            }
        }
        listener.onSelectedCoverChanged(selected, cover);
    }

    private void applyScale(View child, boolean focused, boolean animate) {
        float target = focused ? FOCUS_SCALE : 1f;
        child.animate().cancel();
        if (animate && isLaidOut() && child.getScaleX() != target) {
            // The ring is drawn by the track, so it redraws along with the scale
            child.animate().scaleX(target).scaleY(target).setDuration(SCALE_MS).setInterpolator(ease)
                    .setUpdateListener(scaleUpdate).start();
        }
        else {
            child.setScaleX(target);
            child.setScaleY(target);
        }
    }

    // Scrolls just enough to show the whole tile (and its focus ring) inside the content insets
    private void scrollToShow(int index, boolean animate) {
        int pitch = tileW + gap;
        int left = inset + index * pitch;
        int right = left + tileW;
        int current = pendingScrollX >= 0 ? pendingScrollX : getScrollX();
        int target = current;
        if (viewportW > 0) {
            if (left - inset < current) {
                target = left - inset;
            }
            else if (right + inset > current + viewportW) {
                target = right + inset - viewportW;
            }
        }
        else {
            target = 0;
        }
        target = Math.max(0, target);
        if (target == getScrollX() && pendingScrollX < 0) {
            return;
        }
        if (animate && isLaidOut()) {
            pendingScrollX = -1;
            smoothScrollTo(target, 0);
        }
        else {
            pendingScrollX = target;
            requestLayout();
        }
    }

    private void bindWindow() {
        if (adapter == null) {
            return;
        }
        int count = track.getChildCount();
        int pitch = tileW + gap;
        if (count == 0 || pitch <= 0) {
            return;
        }

        int scrollX = getScrollX();
        int first = Math.max(0, scrollX / pitch - BIND_MARGIN);
        int last = Math.min(count - 1, (scrollX + Math.max(viewportW, pitch)) / pitch + BIND_MARGIN);
        for (int i = first; i <= last; i++) {
            bind(i);
        }
        if (selected >= 0) {
            bind(selected);
        }
    }

    private void bind(int i) {
        if (adapter == null || bound.get(i) || i >= track.getChildCount()) {
            return;
        }

        View current = track.getChildAt(i);
        View convertView = current instanceof Placeholder ? null : current;
        View view = adapter.getView(i, convertView, track);
        if (view != current) {
            ViewGroup.LayoutParams lp = current.getLayoutParams();
            float scale = current.getScaleX();
            track.removeViewAt(i);
            track.addView(view, i, lp);
            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setOutlineProvider(cardOutline);
            view.setClipToOutline(true);
            view.setOnClickListener(cardClick);
            view.setOnLongClickListener(cardLongClick);
            view.setFocusable(false);
            View image = view.findViewById(R.id.grid_image);
            if (image instanceof CoverImageView) {
                ((CoverImageView) image).setCoverListener(coverListener);
            }
        }
        if (tileBinder != null) {
            tileBinder.bindTile(i, view);
        }
        bound.set(i);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (width != viewportW) {
            viewportW = width;
            post(new Runnable() {
                @Override
                public void run() {
                    bindWindow();
                    if (selected >= 0) {
                        scrollToShow(selected, false);
                    }
                    if (listener != null) {
                        listener.onMetricsChanged(CoverCarousel.this);
                    }
                }
            });
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(tileH + 2 * focusPad, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (pendingScrollX >= 0) {
            scrollTo(pendingScrollX, 0);
            pendingScrollX = -1;
        }
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        bindWindow();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        int count = track.getChildCount();
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (selected > 0) {
                    setSelection(selected - 1, true);
                    return true;
                }
                // From the first tile, let the focus search move on to the rail (nextFocusLeft)
                return false;

            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (selected >= 0 && selected < count - 1) {
                    setSelection(selected + 1, true);
                }
                return true;

            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (event.getRepeatCount() == 0 && selected >= 0 && listener != null) {
                    listener.onItemActivated(selected);
                }
                return true;

            case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0 && selected >= 0 && listener != null) {
                    listener.onItemOptions(selected);
                }
                return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean executeKeyEvent(KeyEvent event) {
        // Selection, not free scrolling, is what moves the row with keys
        return false;
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        track.invalidate();
    }

    // CLUE: for ClueMenus, which shows the menu itself
    public ContextMenu.ContextMenuInfo getSelectedMenuInfo() {
        return getContextMenuInfo();
    }

    @Override
    protected ContextMenu.ContextMenuInfo getContextMenuInfo() {
        View view = getSelectedView();
        if (view == null) {
            return null;
        }
        return new AdapterView.AdapterContextMenuInfo(view, selected, adapter.getItemId(selected));
    }

    private static class Placeholder extends View {
        Placeholder(Context context) {
            super(context);
        }
    }

    private class Track extends LinearLayout {
        Track(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setBaselineAligned(false);
            setClipChildren(false);
            setClipToPadding(false);
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);

            View card = selected >= 0 && selected < getChildCount() ? getChildAt(selected) : null;
            if (card == null) {
                return;
            }
            boolean focused = CoverCarousel.this.hasFocus();

            // Follow the tile's current scale around its centre
            float s = card.getScaleX();
            float cx = (card.getLeft() + card.getRight()) / 2f;
            float cy = (card.getTop() + card.getBottom()) / 2f;
            float hw = card.getWidth() * s / 2f;
            float hh = card.getHeight() * s / 2f;
            float r = radius * s;

            if (focused) {
                drawRect.set(cx - hw, cy - hh, cx + hw, cy + hh);
                washPaint.setAlpha(36); // 14%
                canvas.drawRoundRect(drawRect, r, r, washPaint);
            }

            float half = ring / 2f;
            drawRect.set(cx - hw + half, cy - hh + half, cx + hw - half, cy + hh - half);
            ringPaint.setAlpha(focused ? 255 : 100);
            canvas.drawRoundRect(drawRect, r - half, r - half, ringPaint);
        }
    }
}
