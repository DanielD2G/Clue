# The nightjar-base branch

**Date:** 2026-12-10. **Status:** first milestone. The Clue app is rebuilt on Nightjar's code, renamed and recoloured, and builds to a debug APK. None of Clue's own features from `main` are ported yet; section 6 lists them and proposes an order.

**Why.** Nightjar is the Android client of the Rubylight host. The owner uses the pair on the Legion Tab and finds it works very well, and the Rubylight/Nightjar study (`docs/clue/rubylight-nightjar-study.md` in ClueHost) found that Nightjar has things Clue lacks: phase lock with the host, automatic reconnection, client-side ABR, async MediaCodec by default, a cleaner engine. This branch tries the other direction from `main`: start from Nightjar and bring Clue's features to it.

**Paths.** `NJ/` = `ClueClient/` on this branch (Nightjar's tree). `CL/` = `ClueClient/` on `main` (`origin/main` at `a2f05d85` when this was written).

---

## 1. What the base is

| | |
|---|---|
| Upstream | [`RamazanKara/nightjar`](https://github.com/RamazanKara/nightjar), the public mirror of the `client/` folder of [`RamazanKara/Rubylight`](https://github.com/RamazanKara/Rubylight) |
| Release | **Nightjar 7.8.1**, tag `v7.8.1`, commit **`22065a162a661323e7e4b3eee3f2bfbe825bde76`** (2026-12-09), the newest GitHub release on 2026-12-10 ("Latest", not a pre-release) |
| Licence | GPL-3.0 (`NJ/LICENSE.txt`); Nightjar is by Ramazan Kara and contributors (`NJ/CONTRIBUTORS.md`) |
| How it was imported | `git subtree add --prefix=ClueClient` of that commit, **with full history** (8,687 commits back to moonlight-android's first commit in 2013), on a branch cut from `main` after removing `main`'s `ClueClient/` |
| Remote | `nightjar-upstream` → `https://github.com/RamazanKara/nightjar.git` (local remote, tags not fetched by default) |

**Why the Nightjar mirror and not the Rubylight monorepo.** Rubylight's repository holds the host (about 664k lines of Rust, drivers, a web console) and the client in `client/`. Nightjar's own repository is the same `client/` folder, mirrored by its author, with its own release tags. It is exactly what an Android client needs, it has the release tags, and its history is the client's. Bringing the monorepo would add a host we do not build, and splitting the client out of it ourselves would give commits that do not match upstream's mirror.

**Why the whole Nightjar tree and not only the Android parts.** Nightjar's tree also carries its desktop client (`NJ/protocol/desktop*`, about 279k lines of Rust), a webOS app, a Decky plugin, a site and docs. The Android build reads only `app/` and some crates in `protocol/` (`app/build.gradle`, `androidRustSources`), but all of `protocol/` is one Cargo workspace with one `Cargo.lock`, and dropping folders would turn every upstream merge into conflicts on files we deleted. The unused parts cost disk, not build time.

**Why full history.** Nightjar releases several times a day. With its history in the branch, a new release merges with an ordinary three-way merge against the last imported tag (section 4); a snapshot would make each update a manual diff. The cost: Nightjar's history adds about **415 MiB** of objects to this repository (its pack went from 143 MiB to 559 MiB; much of it is upstream's site videos and screenshots). It is a one-time download for a full clone or fetch of all branches. CI uses a shallow checkout and is not affected. If that cost turns out to matter, the branch can be re-made as a squashed import (`git subtree add --squash`), giving up easy merges.

**Why `ClueClient/` and a branch from `main`.** It keeps the repository's layout and its working parts: the root README, `docs/`, `site/`, `AGENTS.md`, `.github/workflows/`, and the same `git subtree` workflow `main` uses for moonlight-android. Nightjar's own `.github/` lands in `ClueClient/.github/`, where GitHub does not run it, so none of upstream's release, Play Store or pages workflows can run in this repository. `main`'s client code stays in this branch's history and on `main`, ready to port.

**Upstream's build fetches nothing unusual.** Before building, the build scripts were read for downloads or binaries from non-standard hosts:
- Gradle 9.7.1 from `services.gradle.org`; dependencies from Maven Central, Google and JitPack (`com.github.cgutman:ShieldControllerExtensions`, as moonlight-android).
- Cargo: all 366 crates in `NJ/protocol/Cargo.lock` come from crates.io; no git dependencies. The only `build.rs` the Android crate runs (`NJ/protocol/android/build.rs`) links the app's `libopus.a`. The SDL submodule and its `build.rs` belong to the desktop client and are not built for Android.
- No script downloads or runs a binary during the build. Upstream does **commit** some prebuilt libraries that go into the APK: `app/src/main/jni/moonlight-core/opus/*/libopus.a` (as moonlight-android), `app/src/main/jni/protocol/prebuilt/*/librubylight_protocol.a` (their own Rust crate, rebuilt by `protocol/build-android.sh`) and `app/src/main/jni/pyrowave-renderer/prebuilt/*/libpyrowave-shared.so` (PyroWave). They were not rebuilt from source here.
- At run time Nightjar contacts GitHub for its in-app updater (switched off here, section 2), Moonlight's STUN server and Moonlight's Android connection-test server (`NJ/README.md`, privacy section), and fetches game artwork if the user enables it.

---

## 2. What was changed to make it Clue

Everything specific to Clue is in a few places, so merges from upstream touch few upstream files:

| Change | Where | Upstream file touched? |
|---|---|---|
| App name **Clue** (launcher label, `app_name`, `BuildConfig.BRAND_NAME`; debug builds are "Clue (Debug)") | `NJ/gradle.properties`: `brandName=Clue` | Yes, one line (upstream made it a property for this) |
| In-app updater **off**. Nightjar's updater downloads and installs `RamazanKara/nightjar` releases, which are not this app. `githubUpdates=false` is upstream's own switch for store builds: it hides the updater and drops `REQUEST_INSTALL_PACKAGES` from release builds | `NJ/gradle.properties` | Yes, one line |
| **applicationId `com.clue.nightjar`** (`com.clue.nightjar.debug` for debug builds). Different from Nightjar's `com.butterpollo.client` and current Clue's `com.clue.client`, so all three install side by side | `NJ/app/clue.gradle` | No |
| Resource overlay `src/clue/res`, added to the debug and release source sets, which take precedence over `main` | `NJ/app/clue.gradle` | No |
| `apply from: 'clue.gradle'` | end of `NJ/app/build.gradle` | Yes, two lines at the end |
| Second-screen activity's task affinity: was hard-coded `com.butterpollo.client.screen2`, which would group Clue's window with Nightjar's task when both are installed; now `${applicationId}.screen2` | `NJ/app/src/main/AndroidManifest.xml` | Yes, one line |
| **Launcher icon**: Clue's monogram (`ic_clue_foreground` on `main`) on Clue's `#0F1720`, replacing Nightjar's moon. Same resource names, so upstream's adaptive icon is reused | `NJ/app/src/clue/res/drawable/ic_nightjar_{foreground,monochrome}.xml`, `mipmap-anydpi/ic_launcher.xml`, `values/clue_brand_colors.xml` | No |
| **Colours**: Nightjar's accent is a ruby red (`nj_color_moon #CE1E49` and 30 tokens derived from it); Clue's is the blue of its launcher, `clue_accent #1A9FFF` (`CL/app/src/main/res/values/clue_theme.xml`). The accent family of Nightjar's design tokens is overridden by name, in the night and day themes, with Clue's dark ink on the blue (`#03111F`, as `CluePrimaryButton`). Danger, error and rating colours keep their meaning; neutral surfaces stay upstream's | `NJ/app/src/clue/res/values/clue_brand_colors.xml` | No |
| **Strings**: every upstream `<string>` that names the app "Nightjar" is overridden with the same text saying "Clue", in all 15 languages (885 strings). Strings about *desktop* Nightjar (the separate desktop app) keep their text. Generated by a script; run it again after each upstream merge | `NJ/app/src/clue/res/values*/clue_brand_strings.xml`, `NJ/app/src/clue/generate-brand-strings.ps1` | No |
| Rust toolchain pinned to **1.98.1** with the four Android targets: the version Rubylight's root `rust-toolchain.toml` pins. In upstream's monorepo that file sits one level above the client, which is where `NJ/app/build.gradle` looks for it (`../rust-toolchain.toml`) | `rust-toolchain.toml` (repository root) | No |
| SDL submodule mapped at the root (git does not read `ClueClient/.gitmodules` inside a subtree); `main`'s `moonlight-common-c` submodule removed | `.gitmodules` | — |
| CI for this branch | `.github/workflows/build-apk.yml` | — |
| Credits | `NOTICE`, `README.md` (branch banner, build, credits), `AGENTS.md` (branch rules) | — |

**Not changed, on purpose.**
- **The streaming engine and the protocol.** `NJ/protocol/` and the JNI bridge are untouched, so the app talks to Rubylight exactly as Nightjar 7.8.1 does. The HTTP user agent stays `Nightjar/7.8.1` (`NvHTTP.USER_AGENT`) and the version name stays `7.8.1`, in case a host keys anything on them.
- **Licence headers and notices.** Every upstream file, `LICENSE.txt`, `CONTRIBUTORS.md` and the credits in `NJ/README.md` and `NJ/docs/index.md` are kept. `NOTICE` at the root credits Nightjar, Rubylight and Moonlight and points to them.
- **Upstream's `ClueClient/AGENTS.md`.** Its "never change applicationId `com.butterpollo.client`" and "user-facing text says Nightjar" rules are for Nightjar itself; the root `AGENTS.md` says so.

**Left for later** (small, cosmetic): a handful of hard-coded ruby colours in Java views (`RadialQuickWheelView`, `StickCalibrationView`, `OverlaySnapGuideView`, `StickCalibrationActivity`) and `drawable/bg_widget_ruby_cta.xml`; five Rust-side strings that say "Nightjar" (invite links in `protocol/policy/src/hosts/invite.rs`, a fallback device name); two layout preview labels ("Nightjar Controls Preview", "Nightjar overlay preview"); the TV banner (`atv_banner`); the game category in the manifest (it did not hold the first stream at 120 Hz; section 6, row 11); the raster `ic_launcher.png` files, unused while the vector icons exist; the in-app "About", help links and issue links, which still point to Nightjar's repository and docs. Clue's own settings defaults, layouts and the DroidDeck look are not applied: that is porting work (section 6).

---

## 3. Build

Requirements: JDK 21, the Android SDK with platform 37, build-tools 37 and NDK `29.0.14206865`, and rustup. The first build installs Rust 1.98.1 and its four Android targets from `rust-toolchain.toml` (rustup does it on first use; `rustup toolchain install` at the repository root does it up front).

```bash
cd ClueClient
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew :app:assembleDebug
```

The APK is `ClueClient/app/build/outputs/apk/debug/app-debug.apk`: `com.clue.nightjar.debug`, "Clue (Debug)", four ABIs, signed with the local debug key. `-PabiFilters=arm64-v8a` builds a smaller arm64-only APK for the tablet; `-PrustProfile=android-dev` a faster, unoptimised engine (not for measurements).

**On Windows.** Cargo builds its build scripts for the host with the MSVC toolchain, so the Visual Studio 2022 Build Tools with the C++ workload are needed. Two traps found on the owner's PC:
- Do not run Gradle from Git Bash: its `/usr/bin/link.exe` (coreutils `link`) shadows MSVC's linker and every build script fails with `link: extra operand`.
- From a plain PowerShell, rustc did not find MSVC on its own (`linker link.exe not found`). Build from an "x64 Native Tools Command Prompt for VS 2022", or call `vcvars64.bat` first:

  ```bat
  call "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat"
  cd ClueClient
  gradlew.bat :app:assembleDebug
  ```

**Release builds** need a keystore through upstream's variables (`BP_KEYSTORE`, `BP_KEYSTORE_PASSWORD`, `BP_KEY_ALIAS`, `BP_KEY_PASSWORD`, or `keystore.properties`); `verifyReleaseSigning` refuses the debug key. Not set up on this branch yet.

**Tests.** Upstream's JVM suite (`./gradlew :app:testDebugUnitTest`, Robolectric, about 5 minutes on their CI) also builds the engine for the host (`buildHostNightjarCore`). It was not run for this milestone; tests that assert Nightjar's name or colours may need the overlay taken into account.

**CI.** `.github/workflows/build-apk.yml` on this branch builds `:app:assembleDebug` on every push to `nightjar-base` and on manual runs, checks the package name, label and the four engine libraries, and uploads the artifact `clue-nightjar-debug`. It replaces `main`'s release workflow on this branch only.

---

## 4. Pulling upstream changes

```bash
git remote add nightjar-upstream https://github.com/RamazanKara/nightjar.git   # once per clone
git subtree pull --prefix=ClueClient nightjar-upstream v7.9.0 -m "Merge Nightjar 7.9.0"   # any newer release tag
```

Then:
1. Run `ClueClient/app/src/clue/generate-brand-strings.ps1` and commit its output, so new upstream strings that say "Nightjar" say "Clue".
2. Check `ClueClient/app/src/main/res/values/design_tokens.xml` for new accent-derived tokens (a new ruby colour) and add them to `clue_brand_colors.xml`.
3. Compare Rubylight's `rust-toolchain.toml` at the matching Rubylight release and update the root `rust-toolchain.toml` if the channel moved.
4. Expect conflicts only in the few upstream lines Clue edits (section 2): `gradle.properties`, the end of `app/build.gradle`, one manifest line.
5. Build and install side by side as above.

Release tags are listed with `git ls-remote --tags nightjar-upstream`; only tags with a GitHub release (not pre-releases) should be merged.

---

## 5. Where it was tried

- **Build on the owner's PC (2026-12-10)**: `:app:assembleDebug` succeeded in 7 min 17 s from a clean tree (Rust 1.98.1, NDK r29, JDK 21, VS 2022 Build Tools 14.44; Gradle run under `vcvars64.bat`). The APK is 55 MB: `com.clue.nightjar.debug`, version 7.8.1 (code 440), label "Clue (Debug)" in every locale, the adaptive icon from the overlay, `BuildConfig.GITHUB_UPDATES = false`, `libnightjar_core.so` for arm64-v8a, armeabi-v7a, x86 and x86_64. Its string pool has 17 strings left that say "Nightjar": the 15 translations of the desktop wake-relay string, kept on purpose, and two preview labels in layouts.
- **Tablet (TB323FU, 2026-12-10)**: installed over wireless adb as a new package beside `com.clue.client` and `com.butterpollo.client`, which were not touched. No stream was running. After the owner unlocked the tablet, the app opened on Nightjar's console home (`ConsoleHomeActivity`) with no error or crash in logcat; `libnightjar_core.so` loaded. The home showed the owner's PC online with its app list (Desktop, Steam, Xbox mode and games) without any pairing step from this session. The tablet was in its light theme. No stream was started and nothing was paired.
- **First stream (TB323FU against Rubylight, 2026-12-10)**: one short Desktop stream with the stored settings (3040 × 1904, 165 fps, AV1 on `c2.qti.av1.decoder.low_latency`, 97 Mbps), then Disconnect from the in-stream Control Center; the host logged a clean `CLIENT DISCONNECTED` and restored the PC's displays. During the stream SurfaceFlinger's active mode was **165 Hz** (`peak_refresh_rate` 165) although the app declares the game category and Lenovo's game mode was on: the 120 Hz cap that Clue measured did not hold the stream here (the console home stayed at 120 Hz). The host reported 3–4 ms RTT, about 2.4 ms encode, no loss and phase lock active. The PC's desktop was nearly still, so the host sent only 30–65 fps, and the stream layer presented what arrived (about 37 fps over 3.3 s). This is a smoke test, not a cadence measurement: a sustained 165 fps source (a game or Clue's photon test) is still needed for that.
- **Not run**: upstream's JVM test suite, a release build, a cadence or latency measurement with a moving source, ClueHost as the host.

---

## 6. What current Clue has that this base lacks

Each of Clue's features on `main` was read in Clue's code and looked up in Nightjar's. **Nightjar?**: yes (an equivalent exists), partial, or no. **Effort** to port onto this base: XS under 1 h, S a few hours, M 1–3 days, L 1–2 weeks, XL more than 2 weeks. **Host**: whether it needs ClueHost rather than working with Rubylight.

### 6.1 Clue's features

| # | Clue feature (on `main`) | Nightjar? | Effort | Host |
|---|---|---|---|---|
| 1 | **Console-style launcher and Library**: cover carousel, rail, host chip picker, opens into the last host's library, one-tap wake, controller-first context menus (`CL/.../PcView.java`, `AppView.java`, `ui/CoverCarousel.java`, `ui/HostPicker.java`, `com/clue/ui/StepOut.java`, `ClueMenus.java`) | **Yes, richer**: a console home across all PCs with a hero stage, game pages, wake and play (`NJ/app/src/main/java/com/limelight/console/ConsoleHomeActivity.java`, `HomeHero*.java`, `HostChooser.java`, `GameDetailActivity.java`). Clue's code sits on moonlight's `PcView`/`AppView`, which Nightjar replaced | L to make Nightjar's ~50-class `console/` look and behave like Clue's; XS to use it as it is | Either |
| 2 | **Launch modes** Desktop, Xbox mode, Second screen, Mirror as tiles above the apps, recognised by ClueHost's fixed app IDs 2147483620–2147483623 (`CL/.../ui/LaunchModes.java`, ClueHost `src/launch_modes.h`) | **Partial**: a per-PC "Display arrangement" (Virtual, Exclusive ≈ Desktop, Extended ≈ Second screen, Physical ≈ Mirror; `NJ/.../nvstream/http/NvHttpLaunch.java`, `NJ/docs/controls.md`), only for **Rubylight ≥ 2.2.1** (`NJ/protocol/policy/src/http/capabilities.rs`, `capabilities/availability.rs:90`). No Xbox mode. With ClueHost the four modes would show as ordinary app tiles [inference] | S–M: recognise the IDs and draw a mode row on Home | **ClueHost** (fixed IDs, Xbox mode) |
| 3 | **In-stream menu**: Artemis' game menu plus Clue's Quick Menu side sheet (Input, Performance, Keys, Clipboard, More, stop popover), opened with Back, a five-finger tap or Start tap-then-hold (`CL/.../GameMenu.java`, `com/clue/ui/QuickMenuPanel.java`, `com/clue/menu/ControllerMenuCombo.java`, `CustomShortcuts.java`) | **Yes**: the Control Center, with server commands, Apollo clipboard, a held-Guide or chord opener and the performance overlay (`NJ/.../ui/StreamMenu.java`, `ControlCenterDock.java`, `GameMenuActions.java`) | XS to use; M to restyle and add Clue's openers | Either |
| 4 | **Vsync-aligned "Clue" presenter**: target vsync from the host timestamp plus a smoothed offset, a high-percentile margin and 1.5 ms safety, with hysteresis; a frame decoded in time keeps its vsync; at most one frame queued ("ready-margin", default). Measured on the TB323FU at 165 Hz: 99.8% of frames one vsync apart, 0.17% irregular (`CL/.../com/clue/video/PresentPolicy.java`, `ClueVsyncSource.java`; `CL/docs/measurements/2026-11-13-presenter-keep-if-ready.md`) | **Mostly**: the same idea in `NJ/.../binding/video/HostFrameClock.java`, `PresentScheduler.java`, `ScheduledRelease.java`, `NJ/protocol/core/src/present_clock.rs`, but it runs only with the VRR setting on (default pacing is "Lowest latency", immediate release). Phase lock (`MediaCodecVsyncPacer.java`) needs a host that takes its reports: Rubylight. Nothing in Nightjar was measured at 165 Hz | S to measure Nightjar's paths on the tablet first; M to add `PresentPolicy` as a mode inside `MediaCodecFramePresenter` | Either (uses the RTP timestamp every host sends) |
| 5 | **Redundant controller state**: on Sunshine-family hosts controller packets go over the unreliable channel, two copies on a button change, then the last state every 4 ms for 500 ms (`CL/app/src/main/jni/moonlight-core/moonlight-common-c/src/ClueRedundancy.h`) | **No**: button changes and returns to neutral go reliable over ENet; pure analog moves go over direct UDP only when the host offers `a=x-rl-direct-input:1` (Rubylight) (`NJ/protocol/client/src/input/packets.rs:528`, `input/queue/send.rs`, `control/driver/direct_input.rs`) | M: a Rust policy in the input queue plus a resend timer, against tested queue rules | Either (any Sunshine ≥ 5 host) |
| 6 | **Bitrate tuner** (a search for the best bitrate) | Not on `main`: it is on the unmerged branch `clue/bitrate-tuner`. Nightjar has automatic bitrate, a connection test, a live bitrate card and Stream Doctor, and calls `GET /bitrate` (`NJ/protocol/client/src/http/client_ops.rs`) | M, and mostly covered | The search needs a host-side test page |
| 7 | **Landscape lock**: every activity `userLandscape` (`CL/app/src/main/AndroidManifest.xml`, `Game.java`) | **Partial**: a `stream_orientation` setting for the stream only; the rest of the app rotates | XS–S, tied to row 11 | Either |
| 8 | **Settings clean-up**: seven rows removed, pacing and AAudio fixed, 360p/480p dropped; first-run defaults native resolution, the panel's top refresh rate, 80 Mbps (`docs/settings-audit.md` on `main`, `CL/.../com/clue/defaults/ClueDefaults.java`) | **Partial**: Nightjar follows a similar "fewer settings" rule (presets, a Recommended layer, retired keys in `NJ/protocol/policy/settings.toml`) but has far more settings and defaults to 720p at 60 fps | M: every change goes through `settings.toml`, the generator, a migration and `SettingsKeysTest` | Either |
| 9 | **DroidDeck look**: Graphite palette, motion, settings cards, frame meter and menu styling (`CL/docs/superpowers/specs/2026-12-03-clue-droiddeck-look.md`, `clue_theme.xml`, ~100 `clue_*` layouts and drawables) | **No**: Nightjar has its own design system ("Obsidian Ruby", generated tokens in `NJ/design/tokens.json` → `design_tokens.xml`). This branch already swaps its accent for Clue's blue | S done for colours; L for a full re-skin | Either |
| 10 | **AAudio output** from a lock-free ring with drift control (`CL/app/src/main/jni/moonlight-core/clue_aaudio.c`) | **Yes**: AAudio low-latency output, exclusive first (`NJ/app/src/main/jni/moonlight-core/aaudio_output.c`, `AndroidAudioRenderer`) | None; A/B only if a problem shows | Either |
| 11 | **165 Hz on the Legion Tab**: no `android:isGame` / `appCategory="game"`, because Lenovo caps game-category apps at 120 Hz on the TB323FU, plus the Android 16 orientation opt-out that then keeps the landscape lock; default fps follows `peak_refresh_rate` to avoid the 60 Hz trap (`CL/docs/measurements/2026-11-08-tb323fu-165hz.md`) | **Conflicts**: Nightjar declares both (`NJ/app/src/main/AndroidManifest.xml`, `<application>`), and reads `peak_refresh_rate` only for diagnosis. Kept as upstream on this branch. On the first stream (section 5) the panel ran at 165 Hz anyway, so the cap may not apply to the stream activity; the landscape lock and the defaults still differ | XS (two manifest lines plus the `PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` property), then a cadence check at 165 Hz | Either |
| 12 | **Async decode switch and Qualcomm decoder keys** (`CL/.../MediaCodecHelper.java`) | **Yes, a superset**: async MediaCodec on by default from API 30, per-chip vendor keys with a hang detector (`NJ/.../binding/video/MediaCodecAsyncMode.java`, `VendorLowLatencyKeys.java`, `MediaCodecLowLatencyOptions.java`) | XS: check on the TB323FU | Either |
| 13 | **Measurement tooling**: per-frame traces to `frames.csv` / `input.csv` / `summary.txt`, the live frame meter, the photon test, launch extras for scripted sweeps (`CL/.../com/clue/trace/*`, `com/clue/ui/FrameMeterView.java`, `com/clue/input/PhotonTest.java`, `CL/tools/`) | **Partial**: performance overlay, latency CSV, a mouse latency probe, decoder benchmark, Stream Doctor (`PerformanceOverlay`, `FrameLatencyStats`, `LatencyProbe`) | M (photon test alone S). Needed before any tuning on this base, because Clue's rules require a measurement against the baseline | Photon test needs the host page |
| 14 | **Shortest-path host address** (routed vs direct address bug, fixed 2026-11-13; `CL/.../com/clue/net/LanPath.java`, `ComputerManagerService.java`) | **Partial**: parallel polling with a fixed precedence and an address pin (`NJ/protocol/client/src/hosts/poll.rs`, `manager_ops.rs`) | M if the bug shows on this base; check first | Either |
| 15 | **Power actions** (sleep the PC from the top bar, `/power-actions/v1`; `CL/.../nvstream/http/NvHTTP.java`) | **Yes**: as Vibepollo serves it, plus restart and shutdown on Rubylight (`NJ/protocol/client/src/http/power.rs`) | None | Either (Vibepollo family) |
| 16 | **Connecting screen** with box-art tiles (`CL/.../com/clue/ui/ConnectingScreen.java`) | **Partial**: its own connecting screen, plus a launch curtain with Rubylight | S | Either |
| 17 | **Pairing with ClueHost** (PIN typed in the ClueHost app; help pages point to Clue's docs) | **Yes, richer**: PIN, plus QR pairing and approval with Rubylight | None for PIN | Either |
| 18 | **Touch modes, multi-finger taps, Artemis shortcuts** | **Yes**: Nightjar's touch modes and Control Center shortcuts | None | Either |
| 19 | **Release pipeline**: `clueVersion`, signed `standard`/`game` APKs, draft releases (`CL/app/build.gradle`, `.github/workflows/build-apk.yml` on `main`) | Nightjar's own release scripts target its repository. This branch builds debug APKs only | S: a release job with Clue's key through upstream's `BP_*` signing variables, and a version scheme | Either |

**Covered or replaced by Nightjar**: the in-stream menu, AAudio output, async decode and the Qualcomm keys, Wi-Fi locks and socket priority, power actions, Apollo clipboard and server commands, touch modes, most of the bitrate tuner's purpose. Nightjar also speaks Vibepollo's capture-timing extension and its clock sync (`0x5510`/`0x5511`, `NJ/protocol/core/src/capture_latency.rs`), so the clock is not a ClueHost-only dependency.

**Still only in Clue**: the four launch modes on ClueHost's fixed IDs, controller redundancy for hosts without Rubylight's direct input, the Legion Tab setup (top-rate default, Android 16 orientation opt-out; 165 Hz itself was reached on the first stream), the DroidDeck look, the landscape-only shell and the measurement harness.

### 6.2 Where Nightjar is ahead of Clue

From the study and the inventory: phase lock with the host (Rubylight only), automatic reconnection into the running game, client-side ABR and Stream Doctor, async MediaCodec by default, per-chip decoder keys with a hang detector, a richer library and Control Center, QR pairing, many more controllers. With ClueHost as the host, the Rubylight-only parts (phase lock, display arrangements, direct input, link notices, QR pairing) stay off: Nightjar gates them on what the host announces or on Rubylight's version.

### 6.3 A choice to make first: which host

Most of the porting order depends on whether this app keeps ClueHost as its host or moves to Rubylight:
- **With Rubylight**, rows 2 (launch modes) and 5 (controller redundancy) become partly moot: Rubylight has display arrangements and direct input, and phase lock works. Xbox mode would have no host side.
- **With ClueHost**, rows 2 and 5 are needed, and the study's host work (phase lock, link-rate controller) has to land in ClueHost for this app to get Nightjar's best features.

The order below assumes ClueHost stays the main host but keeps Rubylight working, because the app is unchanged in what it speaks.

---

## 7. Proposed porting order

1. **Measure before porting** (S). Install this build beside Clue and run Clue's protocol on the TB323FU: cadence from SurfaceFlinger's frame timeline (120 s or more), Nightjar's latency CSV, with ClueHost and with Rubylight, at Clue's reference mode (HEVC, 165 fps). Try Nightjar's VRR/host-frame-times pacing as well as its default. This says how far Nightjar's presenter is from Clue's (row 4) and whether phase lock is worth bringing to ClueHost.
2. **165 Hz on the Legion Tab** (XS, row 11): the first stream already ran the panel at 165 Hz with the game category in place, so first confirm it with a moving source in step 1. Drop the game category only if that check shows a cap; still add the Android 16 orientation property and default the frame rate to the panel's usable top rate.
3. **Clue's defaults and landscape lock** (S, rows 7 and 8): native resolution, top refresh rate, HEVC, Clue's bitrate, landscape-only shell, through Nightjar's `settings.toml` with migrations.
4. **Launch modes with ClueHost** (S–M, row 2): recognise the four fixed IDs and show them as a mode row on Home, with Xbox mode's green button. Map them onto Nightjar's display arrangements when the host is Rubylight, if the owner wants both hosts.
5. **Controller redundancy** (M, row 5): as a policy in Nightjar's Rust input queue, with tests; measure loss robustness as Clue did.
6. **Clue's presenter as a pacing mode** (M, row 4), only if step 1 shows Nightjar's pacing is worse at 165 Hz.
7. **Measurement harness** (M, row 13): frames.csv-compatible traces and the photon test, so later changes can be measured the way Clue's rules require.
8. **Release pipeline** (S, row 19): Clue's signing key, a version scheme, standard APKs, then a decision on the application id if this base is to replace `main`'s app.
9. **The DroidDeck look** (L, rows 1, 3, 9): re-skin Nightjar's console home, Control Center and settings in Clue's style, last because it touches the most upstream files and so costs the most at every merge.

Rows 10, 12, 14–18 need no port: check them on the tablet during step 1.
