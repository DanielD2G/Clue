# Clue with DroidDeck's visual language

Date: 2026-12-03. Scope: the Android client only (`ClueClient/`).

We take DroidDeck's structure, motion and visual language: navy and graphite surfaces, blue accent, rounded cards, pill tabs, glowing panels, the live frame meter and the micro-animations. We do not take its name, logo or copy: Clue keeps its name, icon and copy (in English in the app).

## Rules

- **None of this may cost frames.** The overlay does not allocate memory per frame, updates text at 5 Hz, draws the sparkline with `drawLines` over a preallocated `float[]`, and caches the glowing frame in a bitmap that is regenerated only when the size changes.
- **Stats move off the decoder thread.** Today `clueFlipStatsWindowIfDue()` builds the overlay text (formatting, percentiles, JNI drain) on the decoder's input thread once per second. The new meter reads the `FrameTrace` from a low-priority `HandlerThread`; the decoder only copies numbers into a preallocated snapshot. The old detailed text is built only when it is visible.
- **Short animations:** 90–220 ms, decelerate interpolator; nothing animates during the stream except the meter (redrawn at 5 Hz) and the panels the user opens.
- The color pipeline and decoder configuration are not touched (another session is looking into them).

## Tokens

Source: DroidDeck's code (https://github.com/Droid-Deck/DroidDeck, Graphite theme in `ui/Theme.kt`, `Motion` in `ui/FrontEndScreen.kt`, widgets in `ui/SettingsWidgets.kt`, HUD in `hud/DroidDeckHudView.kt`, loading in `ui/SessionLoading.kt`, session menu in `ui/SessionOverlay.kt`). Values and behavior are taken, not code or branding.

| Token | Value | Use |
|---|---|---|
| `clue_bg` | `#0A0B0D` | screen background |
| `clue_surface` | `#121417` | cards, panels |
| `clue_surface_raised` | `#1A1D22` | focused rows, buttons |
| `clue_stroke` | `#262A31` | card borders and dividers |
| `clue_accent` | `#1A9FFF` | accent (toggles, focus, primary button) |
| `clue_accent_fill` | `#241A9FFF` (14 %) | selected pill fill |
| `clue_danger` | `#FF8A80` | stop session |
| meter: graph | `#5CB8FF` | sparkline (1.6 dp + 4.5 dp halo at 22 %) and FPS glow |
| meter: HDR | `#FFD54F` | yellow label |
| meter: DISP | `#4DD0E1` | cyan label |

Typography: `sans-serif-medium` for titles, uppercase section headers with `letterSpacing` 0.18 and a thin line to the right.

## Pattern → Clue screen map

| DroidDeck pattern (screenshots) | Clue screen | Implementation |
|---|---|---|
| Frame meter: panel with a glowing blue border, brand + clock, large FPS, frametime sparkline, two columns of stats with colored labels (1–3) | Performance overlay in `Game` (`performanceOverlay`) | `com.clue.ui.FrameMeterView` (custom drawing) + `com.clue.ui.FrameMeterStats` (pure computation, with tests). Presented FPS, 1 % and 0.1 % lows, average frametime, net+assembly, host latency, decode p50, complete→screen p50 (DISP), codec, HDR, loss. The HUD cycles: off → meter → meter + detail. |
| Side quick menu: round buttons (close, more, power with a red ring), collapsible section cards with an uppercase title, summary and chevron, "Stop session?" popover (1–2) | Game menu (`GameMenu`, today an `AlertDialog` with a list) | `com.clue.ui.QuickMenuPanel`: panel on the right that slides in; top-level actions as cards, "Advanced" and "Send keys" as collapsible sections with a rotating chevron; power opens a popover with Disconnect / Quit. Same `MenuOption`s and the same game focus logic. |
| Loading screen: centered logo, title and subtitle, segmented progress bar, hints at the bottom (4) | Connecting to the host (`SpinnerDialog` in `Game`) | `connectingOverlay` layer in `activity_game`: Clue logo, "Connecting to <PC>", current stage, `SegmentedProgressView` that advances with `stageStarting`, "B Cancel" hint. Fades out when the stream starts. |
| Settings: icon rail with a selected pill, large title, pill tabs with underline, section headers with a line, grouped cards with dividers, blue toggles, search box with a blue focus ring (5–11, 14) | `StreamSettings` (category rail + `clue_preference*`) | Tokens and drawables are changed: rail with a navy pill, rows with a border and blue focus, uppercase headers with a line, blue switch with a dark thumb. |
| Home/library: large wordmark, glowing blue primary button, filter chips with colored dots, "More" grid (12, 15, 16, 13) | Launcher (`PcView`/`AppView`, `LauncherUi`) | Glowing blue primary button, pill tabs with a blue outline on focus, PC cards with a thin border and blue focus. No structural redesign in this pass. |

## Micro-animations

| Animation | Where | How |
|---|---|---|
| Scale on press (0.97) and on focus (1.02); primary button 0.955 / 1.02 with a rising blue shadow | buttons, cards, pills | `res/animator/clue_press*.xml` with DroidDeck's `Motion.Ease` curve, cubic-bezier(0.2, 0.8, 0.2, 1) (`res/interpolator/clue_ease.xml`) |
| Focus | cards, rows, pills | like DroidDeck's `glideBorder`: a sharp 2 dp accent ring over a 14 % accent wash, no extra halo |
| Panel slides/appears | quick menu, dialogs | `windowAnimationStyle`: the menu enters from the right edge (380 ms, Ease) and exits in 240 ms, like the session drawer; dialogs scale 0.94→1 + alpha |
| Chevron rotates | quick menu sections | 260 ms with a slight bounce (DroidDeck uses a spring with damping 0.6); the body enters with a 260 ms fade + slide |
| Toggle thumb | settings | framework `Switch` with new colors (the thumb animation already exists) |
| Progress bar | connection screen | `SegmentedProgressView` copies `LoadSegments`: 4 segments of 44×3 dp, 6 dp apart; the active one has a 40 % stretch that sweeps it in 1300 ms |
| Meter enters | overlay | alpha + 160 ms translation when shown |

## Order

1. Frame meter (highest priority).
2. Tokens + micro-animations.
3. Quick menu, connection screen, settings and lists.

## Verification

- `./gradlew :app:testNonRootDebugUnitTest` (includes `FrameMeterStats` tests).
- With the tablet connected: `tools/sweep.sh` with the overlay on and off, comparing decode and complete→screen p50/p99 against the baseline. Screenshots of each screen next to the reference ones.
