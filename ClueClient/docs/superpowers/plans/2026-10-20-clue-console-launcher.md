# Clue — console-style launcher

Branch: `clue/launcher-ui` (from `clue/h0-h1` @ `c0522f4e`).

## Goal

Replace Moonlight's grids (`PcView` and `AppView`) with a console launcher like the one in the
user's reference: full-screen dark background with the focused cover art blurred, a top bar with
tabs and indicators, a horizontal carousel of tall covers where the focused one is bigger and glows,
the game's title and info, and button hints at the bottom right. Controller first, touch too.
Reference hardware: POCO Pad, 2560×1600 at 320 dpi (1280×800 dp), Android 16.

## Decisions (no round of questions: the user asked to start right away)

- Native Views in Java + XML, no new dependencies. None of this is on the streaming hot path; even
  so, the launcher does not allocate per frame and the blur is done by the RenderNode.
- **Carousel** `ui/CoverCarousel` (a custom `HorizontalScrollView`): consumes the same `BaseAdapter`
  (`GenericGridAdapter`), so `PcView`/`AppView` keep using `getItem()` and the upstream routines.
  - The carousel is the only focusable; it handles the selected index. The selected cover stays
    anchored to the left (as in the reference) and grows (width and height animated, top-aligned).
  - Lazy bind: `getView()` is only called for the visible window ± a margin, because the
    `CachedAppAssetLoader` queue drops loads if more than ~40 are requested at once.
  - Glow: a pre-blurred bitmap (BlurMaskFilter on a software canvas, once) drawn behind the
    selected one, plus a white border. It does not depend on theme shadows.
  - Touch: swiping scrolls and on release snaps to the nearest cover; tapping an unselected one
    selects it, tapping the selected one opens it; long press opens the menu.
- **Controller**: D-pad/stick left-right moves; A opens; Y (or Menu) opens the usual context
  menu; X searches (library); B goes back (system fallback); L1/R1 switch tabs;
  up/down moves between the carousel and the top bar.
- **Tabs**: Library (the PC's games) · PCs (list of PCs) · Settings. `PcView` is
  PCs, `AppView` is Library; Settings opens `StreamSettings`. From PCs, going to Library
  opens the selected PC if it is paired and online.
- **Top bar, right side**: search (library), add PC and help (PCs), connected controller
  indicator, clock (`TextClock`), Wi-Fi and battery (custom view). Immersive screen (no system
  bars) on both launcher screens.
- **Info**: title of the selected item and a chip: "In progress" if the game is running; on PCs the
  status (online / offline / not paired / playing). There is no playtime data in the
  protocol, so none is made up.
- **Background**: the selected cover, reduced to a small bitmap and blurred with `RenderEffect`
  (API 31+); on older versions the scaled-up small bitmap already works as a cheap blur. Crossfade
  between two `ImageView`s and a dark scrim.
- Everything from before is still reachable: pairing, add PC, help, settings, PC and game
  context menus (resume, quit, hide, details, shortcuts), WoL, network test, show hidden.
- Strings in English (`values`) and Spanish (`values-es`).

## Steps

1. Resources: colors, dimensions, vector icons, new layouts (`activity_pc_view`,
   `activity_app_view`, shared top bar, cover and PC items).
2. `ui/CoverCarousel`, `ui/CoverImageView`, `ui/LauncherStatusView` (Wi-Fi/controller/battery),
   `ui/LauncherUi` (bar, tabs, background, info, hints, immersive).
3. Adapters: new cover layout and search filter in `AppGridAdapter`.
4. `PcView` / `AppView`: wire up the carousel instead of the `AdapterFragment`, keep the menus.
5. Build release, install on the POCO Pad (ask first whether another session is measuring), test with
   controller and touch, screenshots.
