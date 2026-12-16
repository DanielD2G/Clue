package com.clue.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.clue.ui.ClueLegend;
import com.clue.ui.ClueUi;
import com.limelight.R;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CLUE: the PCs page, "Manage PCs" (design/mockups/shared/pcs-page.js): opened from the PC chip's
 * menu over the launcher, it lists the known PCs in the user's priority order with their state
 * (online, asleep with Wake, offline, not paired with Pair) and an Add PC card. A uses the PC (or
 * wakes / pairs it), Y opens its options: Wake, Put PC to sleep, Update the PC's streaming app
 * (when it has an update), Send a file, Get a file and Shared folders (when its host advertises
 * them), Pair, Move up / Move down (the priority order), Details, Remove. It
 * fades in rising 12dp and B fades it out dropping 12dp, giving focus back to the chip.
 *
 * The host activity owns the PC logic: it fills {@link Pc} models, keeps them current with
 * {@link #update}, and runs the {@link Callbacks}. UI only.
 */
public final class PcsPage extends PageKit.Overlay {
    public static final int ONLINE = 0, ASLEEP = 1, WAKING = 2, OFFLINE = 3, CHECKING = 4;

    /** One PC as the page shows it. */
    public static final class Pc {
        public String id;
        public String name;
        public String address;
        public int state = CHECKING;
        public boolean paired = true;
        /** A game or mode is running on it. */
        public boolean inGame;
        /** It accepts "Put PC to sleep" from this device. */
        public boolean canSleep;
        /** Restart, Shut down and Hibernate, where its host offers them to this device (NativePcActions). */
        public java.util.EnumSet<com.clue.net.NativePower.Action> power =
                java.util.EnumSet.noneOf(com.clue.net.NativePower.Action.class);
        /**
         * The PC's streaming-app update as a short line (HostUpdateDialogs.line), null when there is
         * nothing to show; the card shows it instead of Idle / In game, and Y offers the update.
         */
        public String updateLine;
        /** The update entry's sub-line (the version, who it waits for, the host's error). */
        public String updateSub;
        /** The PC advertised file transfer: Send a file and Get a file show in its options. */
        public boolean canSendFiles, canGetFiles;
        /** The PC advertised shared folders: Shared folders shows in its options. */
        public boolean canBrowseFolders;

        public Pc() {
        }

        public Pc(String id, String name, String address, int state, boolean paired) {
            this.id = id;
            this.name = name;
            this.address = address;
            this.state = state;
            this.paired = paired;
        }
    }

    public interface Callbacks {
        /** A on an online, paired PC: it is the current PC now and the page has closed. */
        void onUse(Pc pc);

        /** Wake; the card shows "Waking…" until {@link #update} says otherwise. */
        void onWake(Pc pc);

        void onPair(Pc pc);

        void onSleep(Pc pc);

        /** Restart, Shut down or Hibernate a PC whose {@link Pc#power} lists it; the action confirms first. */
        default void onPower(Pc pc, com.clue.net.NativePower.Action action) {
        }

        /** Send a file to the PC (shown with {@link Pc#canSendFiles}). */
        default void onSendFile(Pc pc) {
        }

        /** Browse the folders the PC shares (shown with {@link Pc#canBrowseFolders}). */
        default void onBrowseFolders(Pc pc) {
        }

        /** Get a file from the PC (shown with {@link Pc#canGetFiles}). */
        default void onGetFile(Pc pc) {
        }

        /** The update entry of a PC with an {@link Pc#updateLine}. */
        default void onUpdate(Pc pc) {
        }

        /** The user confirmed Remove; the card is already gone. */
        void onRemove(Pc pc);

        /** Add PC with what the user typed (an address or a name). */
        void onAdd(String address);

        /** The priority order changed (Move up / Move down): PC ids, first = highest. */
        void onOrderChanged(List<String> ids);

        void onClosed();
    }

    private final Callbacks cb;
    private final List<Pc> pcs = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private String currentId;
    private final Flow grid;
    private final View add;
    private final View back;
    private final PageKit.VTrack vtrack;
    private Runnable backAction;

    /**
     * Opens the page over {@code root}, from {@code from} (the PC chip; focus goes back there).
     * {@code pcs} are in priority order; {@code currentId} is the PC the launcher shows now.
     */
    public static PcsPage open(Activity activity, FrameLayout root, View from, List<Pc> pcs, String currentId, Callbacks callbacks) {
        PcsPage p = new PcsPage(activity, root, from, pcs, currentId, callbacks);
        p.mount();
        return p;
    }

    public static PcsPage find(ViewGroup root) {
        PageKit.Overlay o = PageKit.top(root);
        return o instanceof PcsPage ? (PcsPage) o : null;
    }

    /** See {@link GamePage#dispatchKey}. */
    public static boolean dispatchKey(ViewGroup root, KeyEvent event) {
        return PageKit.dispatchKey(root, event);
    }

    private PcsPage(Activity activity, FrameLayout root, View from, List<Pc> list, String currentId, Callbacks callbacks) {
        super(activity, root, from);
        this.cb = callbacks;
        this.currentId = currentId;
        Context c = activity;
        setBackgroundResource(R.drawable.launcher_bg_default);

        PageKit.Viewport viewport = new PageKit.Viewport(c);
        viewport.setClipChildren(false);
        viewport.setClipToPadding(false);
        addView(viewport, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        wrap.setPadding(ClueUi.dp(c, 44), 0, ClueUi.dp(c, 32), ClueUi.dp(c, 96));
        viewport.addView(wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        vtrack = new PageKit.VTrack(viewport, wrap, 0, ClueUi.dpf(c, 76));

        // pcs-top: back, "PCS", the status cluster
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout b = new FrameLayout(c);
        b.setId(R.id.clue_pcs_back);
        b.setBackground(ClueUi.boxButton(c));
        b.setFocusable(true);
        b.setClickable(true);
        b.setContentDescription(c.getString(R.string.clue_gp_back));
        ClueUi.press(b);
        b.addView(ClueUi.icon(c, R.drawable.clue_ic_back, ClueUi.TEXT, 20),
                new FrameLayout.LayoutParams(ClueUi.dp(c, 20), ClueUi.dp(c, 20), Gravity.CENTER));
        b.setOnClickListener(v -> onBack());
        back = b;
        top.addView(b, new LinearLayout.LayoutParams(ClueUi.dp(c, 44), ClueUi.dp(c, 44)));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = ClueUi.dp(c, 18);
        top.addView(ClueUi.sectionLabel(c, c.getString(R.string.clue_pcs_title)), llp);
        View status = LayoutInflater.from(c).inflate(R.layout.clue_status_cluster, top, false);
        status.setId(View.NO_ID);
        top.addView(status);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 56));
        tlp.topMargin = ClueUi.dp(c, 10);
        wrap.addView(top, tlp);

        TextView title = ClueUi.text(c, 34, ClueUi.TEXT, 700);
        title.setLetterSpacing(-0.02f);
        title.setShadowLayer(ClueUi.dpf(c, 12), 0, 0, 0x99000000);
        title.setText(R.string.clue_pcs_title);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = ClueUi.dp(c, 14);
        wrap.addView(title, hlp);
        TextView line = ClueUi.text(c, 16, ClueUi.TEXT_DIM, 500);
        line.setText(R.string.clue_pcs_line);
        LinearLayout.LayoutParams lnp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lnp.topMargin = ClueUi.dp(c, 6);
        wrap.addView(line, lnp);

        grid = new Flow(c, ClueUi.dp(c, 14));
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = ClueUi.dp(c, 28);
        wrap.addView(grid, glp);

        for (Pc pc : list) {
            pcs.add(pc);
            Card card = new Card(c, pc);
            cards.add(card);
            grid.addView(card.root);
        }
        add = addCard(c);
        grid.addView(add);
        setOnClosed(cb::onClosed);
    }

    // ---------- public state ----------

    /** A PC changed (state, name, pairing...) or appeared. */
    public void update(Pc pc) {
        for (int i = 0; i < pcs.size(); i++) {
            if (pcs.get(i).id.equals(pc.id)) {
                // CLUE: "Waking…" comes from HostPicker.isWaking in the model, which ends when the PC
                // answers, the wake fails or 90 s pass; keeping it here too left a card stuck on it
                pcs.set(i, pc);
                cards.get(i).pc = pc;
                cards.get(i).paint();
                refreshLegend();
                return;
            }
        }
        pcs.add(pc);
        Card card = new Card(activity, pc);
        cards.add(card);
        grid.addView(card.root, grid.getChildCount() - 1);
    }

    /** A PC is gone (removed elsewhere). */
    public void remove(String id) {
        for (int i = 0; i < pcs.size(); i++) {
            if (pcs.get(i).id.equals(id)) {
                removeAt(i);
                return;
            }
        }
    }

    public void setCurrent(String id) {
        currentId = id;
        for (Card card : cards) {
            card.paint();
        }
    }

    /** Closes the page with its motion. */
    public void close() {
        close(null);
    }

    /**
     * What B, Back and the back button do instead of closing: when the page is the screen itself
     * (no PC paired yet), there is nothing under it to go back to.
     */
    public void setOnBack(Runnable action) {
        backAction = action;
    }

    @Override
    protected void onBack() {
        if (backAction != null) {
            backAction.run();
        } else {
            super.onBack();
        }
    }

    // ---------- cards ----------

    /** pcs-card: 216 x 180, the art band with the state badge, then name, address and activity. */
    private final class Card {
        final FrameLayout root;
        final ImageView monitor;
        final TextView badge, cur, name, addr, status;
        Pc pc;
        String aLabel;
        /** What paint() last drew. */
        String painted;

        Card(Context c, Pc pc) {
            this.pc = pc;
            root = cardFrame(c);
            float r = ClueUi.dpf(c, 14);
            FrameLayout art = new FrameLayout(c);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{ClueUi.PC_ART_A, ClueUi.PC_ART_B});
            g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            art.setBackground(g);
            monitor = ClueUi.icon(c, R.drawable.clue_ic_monitor, ClueUi.TEXT, 40);
            art.addView(monitor, new FrameLayout.LayoutParams(ClueUi.dp(c, 40), ClueUi.dp(c, 40), Gravity.CENTER));
            cur = ClueUi.text(c, 13, ClueUi.TEXT, 500);
            cur.setGravity(Gravity.CENTER);
            cur.setText(R.string.clue_pcs_current);
            cur.setPadding(ClueUi.dp(c, 10), 0, ClueUi.dp(c, 10), 0);
            PageKit.styleChip(c, cur, false);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 24), Gravity.TOP | Gravity.START);
            clp.leftMargin = clp.topMargin = ClueUi.dp(c, 10);
            art.addView(cur, clp);
            badge = ClueUi.text(c, 11, ClueUi.TEXT_DIM, 700);
            badge.setGravity(Gravity.CENTER);
            badge.setLetterSpacing(0.06f);
            badge.setAllCaps(true);
            badge.setPadding(ClueUi.dp(c, 10), 0, ClueUi.dp(c, 10), 0);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(c, 24), Gravity.TOP | Gravity.END);
            blp.rightMargin = blp.topMargin = ClueUi.dp(c, 10);
            art.addView(badge, blp);
            root.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 84)));

            LinearLayout meta = new LinearLayout(c);
            meta.setOrientation(LinearLayout.VERTICAL);
            name = ClueUi.text(c, 16, ClueUi.TEXT, 700);
            name.setLetterSpacing(0.02f);
            meta.addView(name);
            addr = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 400);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.topMargin = ClueUi.dp(c, 6);
            meta.addView(addr, alp);
            status = ClueUi.text(c, 13, ClueUi.TEXT, 500);
            status.setSingleLine(true);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 18));
            slp.topMargin = ClueUi.dp(c, 4);
            meta.addView(status, slp);
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.leftMargin = mlp.rightMargin = ClueUi.dp(c, 14);
            mlp.topMargin = ClueUi.dp(c, 96);
            root.addView(meta, mlp);

            root.setOnClickListener(v -> act(this));
            paint();
            monitor.setAlpha(on() ? 0.9f : 0.4f);
        }

        boolean on() {
            return pc.state == ONLINE && pc.paired;
        }

        void paint() {
            Context c = activity;
            boolean on = on();
            // Every poll of an online PC (1.5 s) sends the same model again: no relayout and no
            // fade for nothing
            String sig = pc.name + "|" + pc.address + "|" + pc.state + "|" + pc.paired + "|" + pc.inGame
                    + "|" + pc.updateLine + "|" + pc.id.equals(currentId);
            if (sig.equals(painted)) {
                return;
            }
            painted = sig;
            badge.setText(stateLabel(pc));
            badge.setTextColor(on ? ClueUi.INK : ClueUi.TEXT_DIM);
            badge.setBackground(on ? ClueUi.round(ClueUi.ACCENT, ClueUi.dpf(c, 12), 0, 0)
                    : ClueUi.round(0xE61A1D22, ClueUi.dpf(c, 12), ClueUi.LINE2, ClueUi.dp(c, 1)));
            monitor.animate().alpha(on ? 0.9f : 0.4f).setDuration(220).start();
            cur.setVisibility(pc.id.equals(currentId) ? VISIBLE : GONE);
            name.setText(pc.name);
            addr.setText(pc.address != null ? pc.address : "");
            boolean update = on && pc.updateLine != null;
            status.setText(update ? pc.updateLine : on ? c.getString(pc.inGame ? R.string.clue_pcs_in_game : R.string.clue_pcs_idle) : "");
            status.setTextColor(update ? ClueUi.ACCENT : ClueUi.TEXT);
            aLabel = c.getString(pc.state == WAKING || pc.state == ASLEEP ? R.string.clue_pcs_wake : !pc.paired ? R.string.clue_pcs_pair
                    : on ? (pc.id.equals(currentId) ? R.string.clue_pcs_open : R.string.clue_pcs_use) : R.string.clue_pcs_details);
        }
    }

    private FrameLayout cardFrame(Context c) {
        FrameLayout f = new FrameLayout(c);
        float r = ClueUi.dpf(c, 14);
        f.setBackground(ClueUi.round(ClueUi.SURFACE, r, ClueUi.STROKE, ClueUi.dp(c, 1)));
        f.setForeground(ClueUi.states(null, ClueUi.round(ClueUi.alpha(ClueUi.ACCENT, 0.14f), r, ClueUi.ACCENT, ClueUi.dp(c, 2)), null, 160, 160));
        f.setFocusable(true);
        f.setClickable(true);
        f.setStateListAnimator(PageKit.ringScale());
        f.setLayoutParams(new ViewGroup.LayoutParams(ClueUi.dp(c, 216), ClueUi.dp(c, 180)));
        return f;
    }

    private View addCard(Context c) {
        FrameLayout f = cardFrame(c);
        f.setId(R.id.clue_pcs_add);
        f.setBackground(ClueUi.round(0x99121417, ClueUi.dpf(c, 14), ClueUi.STROKE, ClueUi.dp(c, 1)));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.addView(ClueUi.icon(c, R.drawable.clue_ic_add, ClueUi.ACCENT, 40));
        TextView n = ClueUi.text(c, 16, ClueUi.TEXT, 700);
        n.setLetterSpacing(0.02f);
        n.setText(R.string.clue_pcs_add);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = ClueUi.dp(c, 10); // 6dp under the icon + the 4dp gap
        col.addView(n, nlp);
        TextView s = ClueUi.text(c, 14, ClueUi.TEXT_DIM, 400);
        s.setText(R.string.clue_pcs_add_sub);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = ClueUi.dp(c, 4);
        col.addView(s, slp);
        f.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.setOnClickListener(v -> addDialog());
        return f;
    }

    private String stateLabel(Pc pc) {
        int s = pc.state == WAKING ? R.string.clue_pcs_waking : !pc.paired ? R.string.clue_pcs_unpaired
                : pc.state == ONLINE ? R.string.clue_pcs_online : pc.state == ASLEEP ? R.string.clue_pcs_asleep
                : pc.state == CHECKING ? R.string.clue_pcs_checking : R.string.clue_pcs_offline;
        return activity.getString(s);
    }

    private Card cardOf(View v) {
        for (Card card : cards) {
            if (card.root == v) {
                return card;
            }
        }
        return null;
    }

    // ---------- legend and keys ----------

    @Override
    protected View defaultFocus() {
        for (Card card : cards) {
            if (card.pc.id.equals(currentId)) {
                return card.root;
            }
        }
        return cards.isEmpty() ? add : cards.get(0).root;
    }

    @Override
    protected ClueLegend.Hint[] hintsFor(View f) {
        Card card = cardOf(f);
        if (card != null) {
            return new ClueLegend.Hint[]{hintB(), hintY(), hintA(card.aLabel)};
        }
        String a = f == add ? activity.getString(R.string.clue_pcs_add) : f == back ? activity.getString(R.string.clue_gp_back)
                : activity.getString(R.string.clue_gp_select);
        return new ClueLegend.Hint[]{hintB(), hintA(a)};
    }

    @Override
    protected void onFocusMoved(View focused) {
        vtrack.reveal(focused, true);
    }

    @Override
    protected void onY(View focused) {
        Card card = cardOf(focused);
        if (card != null) {
            menu(card);
        }
    }

    // ---------- actions ----------

    private void act(Card card) {
        Pc pc = card.pc;
        if (pc.state == WAKING) {
            return;
        }
        // CLUE: asleep first, as the legend says: an unpaired PC can only be paired once it answers
        if (pc.state == ASLEEP) {
            wake(card);
        } else if (!pc.paired) {
            cb.onPair(pc);
        } else if (pc.state == ONLINE) {
            setCurrent(pc.id);
            refreshLegend();
            close(() -> cb.onUse(pc));
        } else {
            details(pc);
        }
    }

    private void wake(Card card) {
        card.pc.state = WAKING;
        card.paint();
        refreshLegend();
        cb.onWake(card.pc);
    }

    private void details(Pc pc) {
        Context c = activity;
        StringBuilder sb = new StringBuilder(stateLabel(pc));
        if (pc.address != null) {
            sb.append('\n').append(pc.address);
        }
        if (pc.state == ONLINE && pc.paired) {
            sb.append('\n').append(c.getString(pc.inGame ? R.string.clue_pcs_in_game : R.string.clue_pcs_idle));
        }
        if (pc.state == OFFLINE) {
            sb.append('\n').append(c.getString(R.string.clue_pcs_details_offline));
        }
        PageKit.dialog(activity, pc.name, sb.toString(), null, null, null);
    }

    private void menu(final Card card) {
        Context c = activity;
        final Pc pc = card.pc;
        List<PageKit.Item> items = PageKit.list();
        if (pc.state == ASLEEP) {
            items.add(new PageKit.Item(R.drawable.clue_ic_power, c.getString(R.string.clue_pcs_wake), null, false, () -> wake(card)));
        }
        if (pc.state == ONLINE && pc.paired && pc.canSleep) {
            items.add(new PageKit.Item(R.drawable.clue_ic_sleep, c.getString(R.string.clue_pcs_sleep), null, true, () -> cb.onSleep(pc)));
        }
        if (pc.state == ONLINE && pc.paired) {
            for (com.clue.net.NativePower.Action a : pc.power) {
                items.add(new PageKit.Item(NativePcActions.icon(a), NativePcActions.label(c, a), null, true,
                        () -> cb.onPower(pc, a)));
            }
        }
        if (pc.state == ONLINE && pc.paired && pc.updateLine != null) {
            items.add(new PageKit.Item(R.drawable.clue_ic_download, c.getString(R.string.clue_update_menu), pc.updateSub, false,
                    () -> cb.onUpdate(pc)));
        }
        if (pc.state == ONLINE && pc.paired && pc.canSendFiles) {
            items.add(new PageKit.Item(R.drawable.clue_ic_upload, c.getString(R.string.clue_files_send), null, false,
                    () -> cb.onSendFile(pc)));
        }
        if (pc.state == ONLINE && pc.paired && pc.canGetFiles) {
            items.add(new PageKit.Item(R.drawable.clue_ic_download, c.getString(R.string.clue_files_get), null, false,
                    () -> cb.onGetFile(pc)));
        }
        if (pc.state == ONLINE && pc.paired && pc.canBrowseFolders) {
            items.add(new PageKit.Item(R.drawable.clue_ic_grid, c.getString(R.string.clue_folders), null, false,
                    () -> cb.onBrowseFolders(pc)));
        }
        if (!pc.paired) {
            items.add(new PageKit.Item(R.drawable.clue_ic_pair, c.getString(R.string.clue_pcs_pair), c.getString(R.string.clue_pcs_pair_sub),
                    false, () -> cb.onPair(pc)));
        }
        int i = cards.indexOf(card), n = cards.size();
        if (i > 0) {
            items.add(new PageKit.Item(R.drawable.clue_ic_arrow_up, c.getString(R.string.clue_pcs_move_up),
                    c.getString(R.string.clue_pcs_priority, i, n), false, () -> move(card, -1)));
        }
        if (i < n - 1) {
            items.add(new PageKit.Item(R.drawable.clue_ic_arrow_down, c.getString(R.string.clue_pcs_move_down),
                    c.getString(R.string.clue_pcs_priority, i + 2, n), false, () -> move(card, 1)));
        }
        items.add(new PageKit.Item(R.drawable.clue_ic_info, c.getString(R.string.clue_pcs_details), null, false, () -> details(pc)));
        items.add(new PageKit.Item(R.drawable.clue_ic_close, c.getString(R.string.clue_pcs_remove), null, true, () -> PageKit.dialog(activity,
                c.getString(R.string.clue_pcs_remove_title, pc.name), c.getString(R.string.clue_pcs_remove_text), null,
                new CharSequence[]{c.getString(R.string.clue_gp_cancel), c.getString(R.string.clue_pcs_remove)},
                new Runnable[]{null, () -> {
                    int at = cards.indexOf(card);
                    if (at >= 0) {
                        removeAt(at);
                        cb.onRemove(pc);
                    }
                }})));
        PageKit.menu(activity, root, card.root, 14, items, 270, 0, card.root);
    }

    private void removeAt(int i) {
        Card card = cards.remove(i);
        pcs.remove(i);
        boolean hadFocus = card.root.hasFocus();
        int at = grid.indexOfChild(card.root);
        View next = at + 1 < grid.getChildCount() ? grid.getChildAt(at + 1) : (at > 0 ? grid.getChildAt(at - 1) : null);
        if (hadFocus && next != null) {
            next.requestFocus();
        }
        grid.removeView(card.root);
    }

    /** Move up / Move down: the card swaps places, gliding there, and keeps focus. */
    private void move(Card card, int delta) {
        int i = cards.indexOf(card), j = i + delta;
        if (i < 0 || j < 0 || j >= cards.size()) {
            return;
        }
        final int[][] before = new int[grid.getChildCount()][];
        final View[] views = new View[grid.getChildCount()];
        for (int k = 0; k < views.length; k++) {
            views[k] = grid.getChildAt(k);
            before[k] = new int[]{views[k].getLeft(), views[k].getTop()};
        }
        Collections.swap(cards, i, j);
        Collections.swap(pcs, i, j);
        grid.swap(i, j);
        grid.onLaidOut(() -> {
            for (int k = 0; k < views.length; k++) {
                View v = views[k];
                v.setTranslationX(before[k][0] - v.getLeft());
                v.setTranslationY(before[k][1] - v.getTop());
                v.animate().translationX(0).translationY(0).setDuration(300).setInterpolator(ClueUi.EASE).start();
            }
        });
        card.root.requestFocus();
        List<String> ids = new ArrayList<>();
        for (Pc pc : pcs) {
            ids.add(pc.id);
        }
        cb.onOrderChanged(ids);
    }

    private void addDialog() {
        Context c = activity;
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = ClueUi.dp(c, 24);
        box.setPadding(side, 0, side, 0);
        EditText field = new EditText(c);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setTextSize(18);
        field.setTextColor(ClueUi.TEXT);
        field.setHintTextColor(ClueUi.TEXT_DIM);
        field.setHint("192.168.0.");
        field.setPadding(ClueUi.dp(c, 16), 0, ClueUi.dp(c, 16), 0);
        field.setBackground(ClueUi.round(0xFF0F2236, ClueUi.dpf(c, 10), ClueUi.ACCENT, ClueUi.dp(c, 2)));
        String prefix = subnetPrefix();
        if (prefix != null) {
            field.setText(prefix);
            field.setSelection(prefix.length());
        }
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(c, 52));
        flp.topMargin = ClueUi.dp(c, 16);
        box.addView(field, flp);
        final AlertDialog[] d = new AlertDialog[1];
        Runnable submit = () -> {
            String text = field.getText().toString().trim();
            if (!text.isEmpty()) {
                cb.onAdd(text);
            }
        };
        d[0] = PageKit.dialog(activity, c.getString(R.string.clue_pcs_add), c.getString(R.string.clue_pcs_add_text), box,
                new CharSequence[]{c.getString(R.string.clue_gp_cancel), c.getString(R.string.clue_pcs_add_button)},
                new Runnable[]{null, submit});
        field.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                d[0].dismiss();
                submit.run();
                return true;
            }
            return false;
        });
        field.requestFocus();
    }

    // The first three numbers of this device's IPv4 address on the local network, as a head start
    private static String subnetPrefix() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        String s = a.getHostAddress();
                        return s.substring(0, s.lastIndexOf('.') + 1);
                    }
                }
            }
        } catch (Exception ignored) {
            // no head start
        }
        return null;
    }

    /**
     * The pairing dialog (mockups' "Pair with ..."): the PIN to type on the PC, big. The caller
     * dismisses it when pairing ends.
     */
    public static AlertDialog showPairing(Activity activity, String pcName, String pin) {
        Context c = activity;
        TextView p = ClueUi.text(c, 34, ClueUi.TEXT, 700);
        p.setLetterSpacing(0.18f);
        p.setText(pin);
        int side = ClueUi.dp(c, 24);
        p.setPadding(side, ClueUi.dp(c, 10), side, 0);
        return PageKit.dialog(activity, c.getString(R.string.clue_pcs_pair_title, pcName), c.getString(R.string.clue_pcs_pair_text, pcName), p,
                new CharSequence[]{c.getString(R.string.clue_gp_cancel)}, null);
    }

    // ---------- pcs-grid: cards left to right, wrapping, 14dp apart ----------

    private static final class Flow extends ViewGroup {
        private final int gap;
        private Runnable afterLayout;

        Flow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        void swap(int i, int j) {
            View a = getChildAt(i), b = getChildAt(j);
            int lo = Math.min(i, j), hi = Math.max(i, j);
            View first = lo == i ? a : b, second = lo == i ? b : a;
            View focused = findFocus();
            // detach/attach keeps focus state simple: re-add in the new order
            removeViewAt(hi);
            removeViewAt(lo);
            addView(second, lo);
            addView(first, hi);
            if (focused != null) {
                focused.requestFocus();
            }
        }

        void onLaidOut(Runnable r) {
            afterLayout = r;
            requestLayout();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int width = MeasureSpec.getSize(wSpec);
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                LayoutParams lp = v.getLayoutParams();
                v.measure(MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY));
                if (x > 0 && x + v.getMeasuredWidth() > width) {
                    x = 0;
                    y += rowH + gap;
                    rowH = 0;
                }
                x += v.getMeasuredWidth() + gap;
                rowH = Math.max(rowH, v.getMeasuredHeight());
            }
            setMeasuredDimension(width, y + rowH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += rowH + gap;
                    rowH = 0;
                }
                v.layout(x, y, x + w, y + h);
                x += w + gap;
                rowH = Math.max(rowH, h);
            }
            if (afterLayout != null) {
                // Before the first frame at the new places, so nothing jumps
                Runnable a = afterLayout;
                afterLayout = null;
                a.run();
            }
        }
    }
}
