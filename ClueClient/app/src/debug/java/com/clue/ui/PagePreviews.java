package com.clue.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.clue.launcher.GamePage;
import com.clue.launcher.PageKit;
import com.clue.launcher.PcsPage;
import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Debug builds only: the game page and the PCs page with the mockups' sample data
 * (design/mockups/shared/data.js) and callbacks that only update the pages, for UiPreviewActivity.
 * The art is generated like the mockups' Clue.art (no real box art).
 */
final class PagePreviews {
    interface RootSink {
        void set(FrameLayout root);
    }

    private PagePreviews() {
    }

    static void show(Activity a, String screen, Handler ui, RootSink sink) {
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundResource(R.drawable.launcher_bg_default);
        a.setContentView(root);
        sink.set(root);
        if ("pcs".equals(screen)) {
            pcs(a, root, ui);
        } else {
            game(a, root, ui);
        }
    }

    // ---------- game ----------

    private static void game(Activity a, FrameLayout root, Handler ui) {
        String kind = a.getIntent().getStringExtra("kind");
        boolean asleep = a.getIntent().getBooleanExtra("asleep", false);
        boolean library = a.getIntent().getBooleanExtra("library", true);
        final GamePage.Item item = new GamePage.Item();
        item.pcUuid = "preview-pc";
        item.pcName = "DanielsPC";
        item.pcState = asleep ? GamePage.PC_ASLEEP : GamePage.PC_ONLINE;
        int hue = 262;
        if ("mode".equals(kind)) {
            String mode = a.getIntent().getStringExtra("mode");
            item.kind = GamePage.KIND_MODE;
            item.appId = 2147483620;
            if ("xbox".equals(mode)) {
                item.title = "Xbox mode";
                item.modeStyle = GamePage.STYLE_XBOX;
                item.modeIcon = R.drawable.clue_ic_xbox;
                item.modeLine = "Your PC as a console, with Windows in Xbox mode";
            } else if ("second".equals(mode)) {
                item.title = "Second screen";
                item.modeStyle = GamePage.STYLE_SECONDARY;
                item.modeIcon = R.drawable.clue_ic_second;
                item.modeLine = "Adds a screen and keeps your monitor on";
            } else if ("mirror".equals(mode)) {
                item.title = "Mirror";
                item.modeStyle = GamePage.STYLE_SECONDARY;
                item.modeIcon = R.drawable.clue_ic_mirror;
                item.modeLine = "Shows your monitor as it is";
            } else {
                item.title = "Desktop";
                item.modeStyle = GamePage.STYLE_DESKTOP;
                item.modeIcon = R.drawable.clue_ic_desktop;
                item.modeLine = "One screen that replaces your monitor";
            }
        } else if ("app".equals(kind)) {
            item.kind = GamePage.KIND_APP;
            item.appId = 104;
            item.title = "Clue Photon";
        } else {
            item.kind = GamePage.KIND_GAME;
            item.appId = 1;
            item.title = "DragonSword: Awakening";
            item.favourite = true;
            item.cover = new BitmapDrawable(a.getResources(), art(400, 600, item.title, hue));
            if (library) {
                item.store = "Steam";
                item.installed = true;
                item.playTime = "14 h";
                item.lastPlayed = "Today";
                item.hero = new BitmapDrawable(a.getResources(), art(1100, 380, item.title + ":hero", hue));
            }
        }

        // A launcher tile to open it from (its cover flies to the page)
        final FrameLayout tile = tile(a, item);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ClueUi.dp(a, 216), ClueUi.dp(a, 248));
        lp.leftMargin = ClueUi.dp(a, 44);
        lp.topMargin = ClueUi.dp(a, 360);
        root.addView(tile, lp);
        final GamePage[] page = new GamePage[1];
        final GamePage.Callbacks cb = new GamePage.Callbacks() {
            @Override
            public void onPlay(GamePage.Item i) {
                ClueToast.show(a, "Play " + i.title);
            }

            @Override
            public void onWake(GamePage.Item i) {
                ui.postDelayed(() -> {
                    if (page[0] != null) page[0].setPcState(GamePage.PC_ONLINE);
                }, 1500);
            }

            @Override
            public void onFavourite(GamePage.Item i, boolean favourite) {
            }

            @Override
            public void onHide(GamePage.Item i) {
                ClueToast.show(a, "Hid " + i.title);
            }

            @Override
            public void onCreateShortcut(GamePage.Item i) {
                ClueToast.show(a, "Shortcut for " + i.title);
            }

            @Override
            public void onStorePage(GamePage.Item i) {
                ClueToast.show(a, "Store page of " + i.title);
            }

            @Override
            public void onControllerSettings(GamePage.Item i) {
                ClueToast.show(a, "Controller settings");
            }

            @Override
            public void onClosed(GamePage.Item i) {
                page[0] = null;
            }
        };
        Runnable open = () -> {
            if (page[0] == null) page[0] = GamePage.open(a, root, tile, item, cb);
        };
        tile.setOnClickListener(v -> open.run());
        tile.setOnKeyListener((v, code, e) -> {
            if (code == KeyEvent.KEYCODE_BUTTON_Y && e.getAction() == KeyEvent.ACTION_DOWN) {
                open.run();
                return true;
            }
            return false;
        });
        tile.requestFocus();
        ui.postDelayed(open, 900);
    }

    private static FrameLayout tile(Activity a, GamePage.Item item) {
        FrameLayout t = new FrameLayout(a);
        float r = ClueUi.dpf(a, 14);
        t.setBackground(ClueUi.round(ClueUi.SURFACE, r, ClueUi.STROKE, ClueUi.dp(a, 1)));
        t.setForeground(PageKit.ringBackground(a, 14));
        t.setStateListAnimator(PageKit.ringScale());
        t.setFocusable(true);
        t.setClickable(true);
        t.setClipToOutline(true);
        t.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        ImageView art = new ImageView(a);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (item.cover != null) {
            art.setImageDrawable(item.cover.getConstantState().newDrawable());
        } else if (item.kind == GamePage.KIND_MODE) {
            art.setBackground(item.modeStyle == GamePage.STYLE_DESKTOP ? ClueUi.gradient(ClueUi.DESKTOP_BLUE, ClueUi.DESKTOP_BLUE_DARK, 0)
                    : item.modeStyle == GamePage.STYLE_XBOX ? ClueUi.gradient(ClueUi.XBOX_A, ClueUi.XBOX_B, 0)
                    : ClueUi.gradient(ClueUi.SURFACE_RAISED, ClueUi.RAIL_BG, 0));
        } else {
            art.setBackgroundColor(ClueUi.SURFACE_RAISED);
        }
        t.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ClueUi.dp(a, 156)));
        TextView name = ClueUi.text(a, 16, ClueUi.TEXT, 700);
        name.setText(item.title);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        nlp.leftMargin = nlp.rightMargin = ClueUi.dp(a, 12);
        nlp.topMargin = ClueUi.dp(a, 168);
        t.addView(name, nlp);
        return t;
    }

    // Clue.art: two radial lights over a dark diagonal, from a hue and a seed
    static Bitmap art(int w, int h, String seed, int hue) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int h2 = (hue + 35) % 360, h3 = (hue + 200) % 360;
        float x = 20 + (hash(seed + "x") % 60), y = 15 + (hash(seed + "y") % 50);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // linear-gradient(160deg, hsl(h2 50% 30%), hsl(h 55% 9%))
        double a = Math.toRadians(160);
        float dx = (float) Math.sin(a), dy = (float) -Math.cos(a), len = Math.abs(w * dx) + Math.abs(h * dy);
        p.setShader(new LinearGradient(w / 2f - dx * len / 2, h / 2f - dy * len / 2, w / 2f + dx * len / 2, h / 2f + dy * len / 2,
                hsl(h2, 0.5f, 0.3f, 1f), hsl(hue, 0.55f, 0.09f, 1f), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        radial(c, p, w, h, w * (100 - x) / 100f, h * 0.92f, hsl(h3, 0.6f, 0.45f, 0.7f), 0.5f);
        radial(c, p, w, h, w * x / 100f, h * y / 100f, hsl(hue, 0.75f, 0.62f, 0.95f), 0.42f);
        return b;
    }

    private static void radial(Canvas c, Paint p, int w, int h, float cx, float cy, int color, float stop) {
        float fx = Math.max(cx, w - cx), fy = Math.max(cy, h - cy);
        float far = (float) Math.sqrt(fx * fx + fy * fy) * stop;
        p.setShader(new RadialGradient(cx, cy, Math.max(1, far), color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
    }

    private static int hsl(float h, float s, float l, float alpha) {
        float c = (1 - Math.abs(2 * l - 1)) * s, hp = h / 60f, x = c * (1 - Math.abs(hp % 2 - 1));
        float r = 0, g = 0, b = 0;
        if (hp < 1) { r = c; g = x; } else if (hp < 2) { r = x; g = c; } else if (hp < 3) { g = c; b = x; }
        else if (hp < 4) { g = x; b = c; } else if (hp < 5) { r = x; b = c; } else { r = c; b = x; }
        float m = l - c / 2;
        return Color.argb(Math.round(alpha * 255), Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255));
    }

    private static long hash(String s) {
        long h = 2166136261L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h = (h * 16777619L) & 0xFFFFFFFFL;
        }
        return h;
    }

    // ---------- PCs ----------

    private static void pcs(Activity a, FrameLayout root, Handler ui) {
        // The PC chip it opens from, top right as in the top bar
        TextView chip = ClueUi.text(a, 15, ClueUi.TEXT, 500);
        chip.setText("DanielsPC");
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(ClueUi.dp(a, 12), 0, ClueUi.dp(a, 12), 0);
        chip.setBackground(ClueUi.boxButton(a));
        chip.setFocusable(true);
        chip.setClickable(true);
        ClueUi.press(chip);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ClueUi.dp(a, 44), Gravity.TOP | Gravity.END);
        clp.topMargin = ClueUi.dp(a, 16);
        clp.rightMargin = ClueUi.dp(a, 200);
        root.addView(chip, clp);

        final PcsPage[] page = new PcsPage[1];
        final PcsPage.Callbacks cb = new PcsPage.Callbacks() {
            @Override
            public void onUse(PcsPage.Pc pc) {
                chip.setText(pc.name);
                ClueToast.show(a, "Using " + pc.name);
            }

            @Override
            public void onWake(PcsPage.Pc pc) {
                ui.postDelayed(() -> {
                    if (page[0] != null) {
                        PcsPage.Pc on = new PcsPage.Pc(pc.id, pc.name, pc.address, PcsPage.ONLINE, true);
                        on.canSleep = true;
                        page[0].update(on);
                    }
                }, 1500);
            }

            @Override
            public void onPair(PcsPage.Pc pc) {
                PcsPage.showPairing(a, pc.name, "4821");
            }

            @Override
            public void onSleep(PcsPage.Pc pc) {
                if (page[0] != null) {
                    page[0].update(new PcsPage.Pc(pc.id, pc.name, pc.address, PcsPage.ASLEEP, true));
                }
            }

            @Override
            public void onRemove(PcsPage.Pc pc) {
                ClueToast.show(a, "Removed " + pc.name);
            }

            @Override
            public void onAdd(String address) {
                ClueToast.show(a, "Adding " + address);
            }

            @Override
            public void onOrderChanged(List<String> ids) {
            }

            @Override
            public void onClosed() {
                page[0] = null;
            }
        };
        Runnable open = () -> {
            if (page[0] != null) return;
            List<PcsPage.Pc> list = new ArrayList<>();
            PcsPage.Pc d = new PcsPage.Pc("danielspc", "DanielsPC", "192.168.137.10", PcsPage.ONLINE, true);
            d.inGame = true;
            d.canSleep = true;
            list.add(d);
            list.add(new PcsPage.Pc("legion", "Legion", "192.168.0.24", PcsPage.ASLEEP, true));
            list.add(new PcsPage.Pc("office", "OFFICE-PC", "10.0.0.31", PcsPage.OFFLINE, false));
            page[0] = PcsPage.open(a, root, chip, list, "danielspc", cb);
        };
        chip.setOnClickListener(v -> open.run());
        chip.requestFocus();
        ui.postDelayed(open, 900);
    }

}
