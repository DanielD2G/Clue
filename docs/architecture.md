# Clue architecture

This page maps Clue's source to what each part does. It is for contributors. Paths are relative to `ClueClient/app/src/main/`.

Clue is a fork of moonlight-android 12.2. Two kinds of code live side by side:

- **Upstream code** in `java/com/limelight/`, edited where Clue needs a hook. Each edit carries a `// CLUE:` comment.
- **Clue's own code** in `java/com/clue/` and in the `clue_*` files under `jni/moonlight-core/`.

Every Java class that Clue wrote or copied from Artemis is in `com.clue`.

## The stream path

One stream, from the tap on a tile to a frame on the panel:

1. **Launcher.** `PcView` picks the PC and `AppView` hosts the launcher, described [below](#the-launcher). `ServerHelper` builds the intent that starts `Game`, and `Game` lays the game's own settings from `GameOverrides` over the main settings before it configures the stream.
2. **Connection.** `Game` builds a `StreamConfiguration` and starts an `NvConnection`. `NvConnection` asks the host over HTTPS to launch or resume the app (`NvHTTP`), then calls `MoonBridge.startConnection()`.
3. **Protocol.** `MoonBridge` is the JNI boundary to moonlight-common-c, the C protocol library in `jni/moonlight-core/moonlight-common-c` (a submodule, fork `DanielD2G/moonlight-common-c`, branch `clue/main`). It runs RTSP, the control stream, video and audio reassembly, FEC and input sending. `callbacks.c` turns its callbacks into calls to the Java renderers.
4. **Video.** `MediaCodecDecoderRenderer.submitDecodeUnit()` queues each frame into a hardware MediaCodec decoder. `MediaCodecHelper` holds the per-decoder quirks and the low-latency keys. Decoded frames leave through the renderer thread, or through the async codec callback when the `clue_async_decode` knob is on.
5. **Presentation.** On Android 13 and newer, `CluePresenter` starts every supported full-screen 8-bit SDR stream on the [linear front buffer](../ClueClient/docs/measurements/front-buffer.md) in both builds. `FrontBufferSink` draws the decoder texture immediately, independent of the pacing preset. `FrontBufferFrames` admits one pending texture. `LinearFrontBuffer` attaches one HardwareBuffer to a child layer and `clue_front_buffer.c` imports it into GL at setup. `FrontBufferTrace` records submissions separately from display events. Direct output retains the selected pacing preset for unsupported streams and recovery. With Clue pacing on direct output, `PresentPolicy` picks a vsync from the host capture time and the Choreographer timelines provided by `ClueVsyncSource`. Upstream's Balanced pacer is the fallback below Android 13.
6. **Audio.** `clue_aaudio.c` decodes Opus straight into a lock-free ring (`clue_audio_ring.c`) that an AAudio stream plays, with no JVM call per packet. `ClueAudio` opens the stream and reads its counters. Upstream's `AndroidAudioRenderer` (AudioTrack) is the fallback.
7. **Input.** `Game` receives touch, mouse and keyboard events; `ControllerHandler` receives gamepads. Both send through `NvConnection` to `MoonBridge`. In moonlight-common-c, `ClueRedundancy.c` repeats each controller state packet so one lost datagram does not wait for a resend.

## Packages

### Clue's own code, `com.clue`

| Package | Responsibility |
|---|---|
| `com.clue.video` | The Clue presenter: `CluePresenter` (what the decoder renderer calls to release each frame and to feed the phase lock and the trace), `HostTimeMap` (the host capture time of the last 32 frames, by PTS), `PresentPolicy` (which vsync a frame targets), `ClueVsyncSource` (Choreographer timelines), `InputIndexRing` (async decode). Rubylight phase lock: `SlackWindow` and `PhaseLockReporter` (control message 0x5530). |
| `com.clue.net` | `HostCapabilities` (what the host advertised, see below), `HostExtensions` (turns on what it lists for each stream and keeps the latest link notice), `LinkNotice` (0x5538), `Reconnector` (automatic reconnect into the running game, with `Game` as its host), `ReconnectPolicy` (its attempt budget), `LanPath` (shortest-path host address for multi-homed PCs), `PowerActions` (what the host's power actions allow this client), `PcSleep` (the sleep request: discovery, an optional wait while the host is busy, then one request), `HostUpdate` (whether the host offers this device an update of its streaming app, and the per-PC answer), `HostUpdateFollower` (installs it and follows it to its outcome), `HostUpdateSimulation` (the debug-only knob below), `LaunchModes` (the fixed IDs and reserved UUIDs of the host's launch modes), `RemoteSessionTiles` (the remote-session entries a host mixes into its app list, which are not apps), `ReplaceConfirmation` (asking the user before a launch closes the game another device plays), `HostDisplayChoice` (a game's display arrangement and Windows scale on the PC, as launch parameters, see below), `NativeLibrary` (Rubylight's native library, read by `NvHTTP.getNativeLibrary()`), `NativeCovers` (the covers it names, for the upstream asset loaders), `HostSession` (Rubylight's native session: its state, End session, Close game and Continue here, and the host's reason for a failed stream), `SessionProbe` (asks once per stream, on a worker thread 5 s after it starts, whether the host offers End session), `LiveBitrate` (Rubylight's live `/bitrate`: its gate, the menu's steps and the answer), `HostMetrics` (Rubylight's hardware metrics: the gate, one sample and when to ask again or stop), `HostMetricsPoller` (polls them on a background thread of its own while the full frame meter is on screen), `ServerInfoXml` (reads one host field out of the serverinfo answer `NvConnection.serverInfo()` keeps, so a feature gates on it without a new `NvHTTP` getter). |
| `com.clue.trace` | Per-frame and per-input timing in preallocated rings: `FrameTrace` (the video pipeline's stages per frame), `InputTrace` (the time from each input event to its send), `PresenterTrace` (the presenter's raw inputs, which `tools/PresenterSim.java` replays) and `SessionCounters` (audio health). `TraceSession` owns one session's buffers, upstream hooks reach them through its static accessors, and `TraceWriter` writes the CSV files when the session ends. `TraceSetup` starts a stream's session: it applies the controller loss knob and lists the stream settings as the session's metadata. |
| `com.clue.audio` | `ClueAudio`: chooses the AAudio path and polls its counters. |
| `com.clue.input` | `TouchMode` (Artemis touchscreen modes, with the flags each sets and the touch context it uses), `TrackpadContext` (the Artemis trackpad touch mode), `MouseModeOption` (mouse mode choices in the game menu), `PhotonTest` (button-to-frame latency test, started by `tools/photon.sh`). |
| `com.clue.menu` | The game menu ported from Artemis: `GameMenu` (the entries and their actions; `com.clue.ui.QuickMenuPanel` draws them), `QuickMenuBridge` (what the menu reads and changes in the stream: the frame meter, touch mode, cursor, face buttons and what is streaming; `Game` builds it), `ControllerMenuCombo` (Start tap then hold), `CustomShortcuts` (importing a shortcut file from Settings and parsing it), `ClipboardResponse` (Apollo clipboard replies), `SessionLine` (the header's live line: PC, resolution, frame rate, codec and session clock), `StreamBitrate` (the PC tab's live bitrate: the rate in force and one change at a time on its own background thread), `GameInputDevice` (what an input device adds to the menu). From Artemis, for the shortcut import: `KeyConfigHelper` (the file's format), `KeyMapper` (the VK_ names), `FileUriUtils` (reads the picked file). |
| `com.clue.launcher` | The launcher's views and helpers. `LauncherRoute` decides where `PcView` sends the user: a paired PC's library, or the PCs page. `LauncherStore` keeps what the launcher stores for one PC: favourites, play history, recent searches and hidden apps. `AppIdMoves` moves that state, and the game page's overrides (`GameOverrides`), to a game's new app id when the host renumbers it: per PC it remembers each app UUID's last id, and a known UUID with another id moves what was saved under the old one. Rubylight derives the id of an app with a UUID from the UUID and its cover, so a new cover changes the id; apps and hosts without UUIDs are left alone. `LauncherItems` builds the Home and Library lists from the host's app list. Pages: `LauncherHome` (Home and Library, with `HomeViews`), `GamePage`, `PcsPage`, `TopBar`, `PageKit` (shared overlay parts). PCs: `HostPicker` (the current PC and the shared Wake-on-LAN), `PcPriority` (the PC order and which PC to connect to), `PcPower` (runs `PcSleep` for the PCs page and the Library, off the UI thread), `HostUpdateDialogs` (asks for and offers the host update on the PCs page and Home). Views: `CoverImageView`, `LauncherStatusView`, `BatteryIconView`, `ClueScreen`. |
| `com.clue.ui` | Clue's shared views and the stream's. In the stream: `QuickMenuPanel`, `FrameMeterView` and `FrameMeterStats`, `FrameMeterHud` (the meter's level, corner and codec for one stream, and when the host's readings are polled), `StreamOverlays` (the meter and the notification line, which picture-in-picture hides; `NotificationLine` holds the line's decisions), `ConnectingScreen` (with `ConnectingTilesDrawable` behind it and `SegmentedProgressView` for the stages). Shared: `ClueUi` (design tokens), the `StepOut` popover (`StepOutPlacement` places it), `ClueToast`, `GlidePill`, `ClueSwitchView`, `ClueLegend` (the controller hints at the bottom right of each launcher page), `AppNames` (app titles as displayed, without the padding some hosts add), `ClueOscStyle` (the DroidDeck look of the on-screen controls). |
| `com.clue.settings` | The Settings screen. `ClueSettingsPage` draws it from `ClueSettingsSpec` (sections and rows), with `SettingsCard`, `SettingsScroll`, `SettingsSlider` and `Backdrop`. `RowText` formats the row values and the Stream summary line, and `HiddenApps` holds the hidden games of the current PC. The `StreamSettings` activity in `com.limelight.preferences` hosts the page and builds the preference tree it reads and writes. |
| `com.clue.defaults` | `ClueDefaults`: default settings for the reference tablets, applied only to preferences the user has not set. `FrameRateChoices`: which frame rates the Settings screen hides for a panel, and where a hidden choice falls back to. `PreferenceMigrations`: the first-run defaults (native resolution, bitrate) and the one-shot moves of stored settings (Clue presenter, native frame rate, touchscreen mode), run at startup before the XML defaults. Its rules are JUnit-tested through small `Prefs`, `Editor` and `Display` interfaces. `GameOverrides`: per-game resolution, frame rate, bitrate, display arrangement and scale on the PC, and "quit the game when I leave", kept per PC and app. |
| `com.clue.measure` | `MeasurementKnobs`: the launch extras of the measurement scripts, the values each accepts, and the reads of the stored choices. See [Measurement knobs](#measurement-knobs). |

Native code in `jni/moonlight-core/`:

| File | Responsibility |
|---|---|
| `clue_aaudio.c`, `clue_audio_ring.c` | AAudio output and its ring. |
| `clue_input_trace.c` | Input-to-wire timing for the trace. |
| `callbacks.c`, `simplejni.c` | Upstream JNI glue, with Clue hooks (AAudio, host control messages). |
| `moonlight-common-c/src/ClueRedundancy.c` | Controller state redundancy. |
| `moonlight-common-c/src/RlFecReport.c` | Rubylight FEC loss report (0x5539), translated from Nightjar (see `ClueClient/NOTICE`). |
| `test/` | Native unit tests, run on a device by `tools/native-test.sh`. |

### Upstream code, `com.limelight`

| Package | Responsibility | Clue changes |
|---|---|---|
| `com.limelight` | Activities: `PcView` (picks the PC, hosts the PCs page), `AppView` (the launcher for one PC), `Game` (the stream), `ShortcutTrampoline`, `HelpActivity`. | `Game` holds most hooks: presenter fallback, the hosts for `Reconnector` and `HostExtensions`, touchscreen modes, the touch mode and cursor that `QuickMenuBridge` reads, stream overlays, tracing, per-game settings. `AppView` runs the launcher's actions; `LauncherItems` builds its lists and `LauncherStore` keeps its stored state. |
| `com.limelight.binding.video` | `MediaCodecDecoderRenderer`, `MediaCodecHelper`. | Presenter calls, async decode, trace hooks, the frame meter's numbers (upstream's performance overlay text is removed). |
| `com.limelight.binding.input` | `ControllerHandler`, `KeyboardTranslator`, USB drivers, pointer capture, touch contexts, the on-screen controller. | Input trace, the Start tap-then-hold combo and device options for the game menu, the on-screen controls drawn with `com.clue.ui.ClueOscStyle`. |
| `com.limelight.binding.audio` | `AndroidAudioRenderer`. | Opens the AAudio path first and keeps AudioTrack as the fallback; audio counters for the trace. |
| `com.limelight.nvstream` | `NvConnection`, `StreamConfiguration`, `ConnectionContext`. | Reconnect, `readHostCapabilities()`, `serverInfo()` (the paired serverinfo answer read before the launch), input trace hooks, Apollo server commands. |
| `com.limelight.nvstream.http` | `NvHTTP` (serverinfo, app list, launch, pairing), `PairingManager`, `ComputerDetails`. | Power actions, Apollo extras, `FecControlVersion`, `getNativeLibrary()` (Rubylight's native library, parsed by `com.clue.net.NativeLibrary`), and `hostRequest()`: one GET or POST to a paired-client HTTPS route, returning the status and body for a `com.clue.net` class to parse (`nativeApi()` goes through it). New host calls use it instead of adding an `NvHTTP` method. |
| `com.limelight.nvstream.jni` | `MoonBridge`, the JNI boundary. | Host control messages, FEC reports, server commands. |
| `com.limelight.nvstream.mdns`, `.wol` | Host discovery and Wake-on-LAN. | None of note. |
| `com.limelight.computers` | `ComputerManagerService`: polls hosts, keeps their state and the database. | Shortest-path address choice (`LanPath`) and a probe of the local subnet for the PC. |
| `com.limelight.preferences` | `PreferenceConfiguration` (reads settings; its first-run hook calls `com.clue.defaults.PreferenceMigrations`), `StreamSettings` (the Settings screen). | Clue settings, tabs and cards, the first-run hook. |
| `com.limelight.ui` | `StreamView` and `GameGestures`. | `GameGestures` adds the game menu entry point for input devices. |
| `com.limelight.grid`, `.utils` | App grid adapters, box art loading, helpers. | The asset loaders fetch a Rubylight app's own cover (`com.clue.net.NativeCovers`) instead of `/appasset`. |

## The launcher

`AppView` is the launcher for one PC. It fetches the host's app list and runs the actions. `LauncherItems` turns that list into the mode cards, the library and the Continue shelf, and `LauncherStore` keeps what the launcher stores per PC. The other `com.clue.launcher` classes only lay out, animate and move the focus.

- `LauncherHome` draws the Home tab (a hero for the focused item, the Modes shelf, the Continue shelf) and the Library tab (filter pills over a grid of covers). `TopBar` floats over every page.
- `GamePage` opens for one game, app or launch mode. Its stream settings card writes `GameOverrides`, and `Game` applies them when the stream starts. On a PC that takes a display choice it also offers "Display on the PC" and "Text and interface size" for games and apps (never for launch modes); both default to the PC's own setting.
- `PcsPage`, opened from `PcView`, lists the PCs in the order `PcPriority` keeps. Clue connects to the first PC in that order that is online. `PcPower` puts a PC to sleep.
- `ClueSettingsPage` draws Settings from `ClueSettingsSpec`. Each row reads and writes the preference that `StreamSettings` builds, so the preference logic stays in `StreamSettings`.
- Play history: `LauncherStore` records each launch per PC. `LauncherItems` orders the Continue shelf by the later of that record and the last-played time from Rubylight's native library, and keeps the newest 10.
- Renumbered games: the state above stays keyed by app id. `AppView` passes each app list through `AppIdMoves` first, so a game the host renumbered (Rubylight, when a game's cover changes) keeps its hidden mark, favourite, history and overrides.

None of this code runs while a stream is producing frames.

## Host protocol extensions and how they are gated

Clue streams from Rubylight and from ClueHost. Both speak the Moonlight protocol, and each adds extensions. Clue turns an extension on only when the host advertises it, never because of the host's name.

**Stream extensions** are gated in one class, `com.clue.net.HostCapabilities`. `NvConnection.readHostCapabilities()` builds it when the stream starts, and `com.clue.net.HostExtensions` turns on each extension it lists. The capabilities come from:

- the `a=x-rl-control:` ids in the RTSP DESCRIBE answer, which moonlight-common-c parses;
- `FecControlVersion` from serverinfo;
- `x-ss-video.captureTiming` in the DESCRIBE answer.

| Extension | Host | Gate | Clue code |
|---|---|---|---|
| Phase lock report, 0x5530 | Rubylight | id listed, and "Sync PC frame timing to this display" on (off by default) | `HostExtensions`, `PhaseLockReporter`, `SlackWindow` |
| Link notice, 0x5538 | Rubylight | id listed | `HostExtensions`, `LinkNotice` |
| FEC loss report, 0x5539 | Rubylight | id listed and `FecControlVersion >= 1` | `HostExtensions`, `RlFecReport.c`, `MoonBridge` |
| Capture timing | ClueHost | `captureTiming` advertised | moonlight-common-c `ControlStream.c`, `FrameTrace` |

A host that sends neither (Sunshine, for example) gets every check false, and the stream runs as upstream Moonlight.

**HTTP extensions** are found by asking each endpoint, in `NvHTTP`:

| Extension | Host | How Clue finds it |
|---|---|---|
| Power actions (sleep the PC) | ClueHost | `GET /power-actions/v1`. `NvHTTP.getPowerActions()` returns null or fails on a host without it, and `PcPower.querySleep` then reports no sleep action. |
| Server commands, clipboard | Apollo family (ClueHost) | `ServerCommand` entries in serverinfo; the clipboard endpoint, where a 404 or a status document means unsupported (`ClipboardResponse`). |
| Launch modes | both | `LaunchModes.modeOf()`. ClueHost publishes the modes with the fixed app ids 2147483620 to 2147483623. Rubylight derives every app id itself, so there an app is a mode when its UUID is one of the reserved UUIDs: the mode id in hex, then `-0000-4000-8000-00000000c1e0`. |
| Remote-session entries | both | `RemoteSessionTiles.isTile()`. Rubylight and ClueHost add entries to `/applist` that are commands, not apps: Remote Monitor, Remote Input, the two Disconnect entries and, while another device plays, that game, Resume and Terminate. They have the UUIDs `9a1c5a25-58fe-40e0-b9aa-7d3f0000000N` (N from 1 to 7) and app ids 2147483501 to 2147483507, 2147483511, 2147483514, 2147483515, 2147483516 and 2147483601 to 2147483607. `LauncherItems.split()` drops them, so the launcher never lists or launches one. |
| Confirm closing another device's game | Rubylight | serverinfo `NativeApiVersion` 1 or higher. Every `/launch` then carries `rlConfirmReplace=0`, so a retry never closes anything; on the host's 410 `NvConnection` stops, `Game` asks, and a yes launches again with `rlConfirmReplace=1` (`ReplaceConfirmation`). Without the field (ClueHost, Sunshine) nothing is sent and a 410 is a failure, as before. |
| Display arrangement and scale for one launch | Rubylight | serverinfo `VirtualDisplayCapable` true, `VirtualDisplayDriverReady` not false and `DisplayScaleVersion` >= 1 (`NvHTTP.hostDisplayAdvertised`, kept in `ComputerDetails.hostDisplayChoice` for the game page). Only then, and only when the game page set one, `/launch` and `/resume` carry `hostDisplay` (`exclusive`, `extended_primary`, `extended` or `physical`) and `rlDisplayScale` (a Windows scale in percent, never sent with `physical`), built by `HostDisplayChoice.launchParameters`. ClueHost lists `VirtualDisplayCapable` but not `DisplayScaleVersion`, so it gets neither. |
| Native library: store, installed state, cover, last played | Rubylight | `GET /api/native/v1/library` over HTTPS with the paired certificate. `getNativeLibrary()` returns null on a host without it, and the launcher falls back to `/applist` and `/appasset`. |
| Update the PC's streaming app | Rubylight | `GET /api/native/v1/capabilities` must list `update` (the host installs its own updates) with `permissions.host_control` true for this device; only then does Clue read `GET /update`, and it offers Install while that answer has a newer version and nothing under way. Any missing or failed answer shows nothing. Asked once per PC per launch, after the library shows, and again when the PCs page opens (`HostUpdate`, `HostUpdateDialogs`). ClueHost lists no `update`. |
| Session actions: End session, Close game, Continue here | Rubylight | `GET /api/native/v1/capabilities` lists `session` (End session), `session.close_game` and `session.continue_here`, and `GET /session` must allow each action for this device (`HostSession`). The game page asks once when it opens and offers them under Options; the game menu offers End session (after the stream stops, `POST /session/end`). Quit uses `POST /session/close-game` only where the host lists it, grants this device Host control and the session allows it; everywhere else, ClueHost included, Quit stays Moonlight's `/cancel`. |
| The host's reason for a failed stream | Rubylight | serverinfo `RustHostLastFailure` (`NvHTTP.getHostLastFailure`). Only when the serverinfo read at the stream's start listed the field: when the stream fails to start or ends with an error, `Game` asks serverinfo once, off the UI thread, and waits at most 1 s (`HostSession.failureWithin`) before showing the error dialog with the reason. Other hosts are never asked, so their dialog is neither later nor different. |
| Live bitrate (quick menu, PC tab) | Rubylight | serverinfo carries both `RustHostEncoderBitrateKbps` and `RustHostInitialEncoderBitrateKbps` (the host's live encoder bitrate; Nightjar's own gate for Rubylight). Then `GET /bitrate?bitrate=<kbps>` over HTTPS; the answer's `<bitrate>` is the rate the host applied, 0 when it refused. The host stops lowering the bitrate for the network for the rest of that stream. ClueHost also serves `/bitrate` but sends neither field, so it shows no row (`LiveBitrate`, `StreamBitrate`). |
| Host CPU and GPU readings (full frame meter) | Rubylight | serverinfo `HardwareMetricsVersion` is `1` (the host offers them to this device: View permission and the setting on). Then `GET /api/hardware-metrics` over HTTPS, only while the full meter is on screen, at most once a second (or the host's `interval_ms`, if longer), on the `Clue host metrics` thread. 503 or no answer backs off; 403, 404 and 409 stop it until the next stream. The meter shows CPU, then the busiest GPU's usage, temperature and encoder load, a dash for any the host did not send (`HostMetrics`, `HostMetricsPoller`, `FrameMeterHud`). ClueHost sends no such field. |

## Measurement knobs

Measurement scripts in `ClueClient/tools/` change a few settings through `am start` extras on `PcView`: `clue_present` (presenter variant), `clue_pacing`, `clue_async_decode`, `clue_aaudio`, `clue_bitrate_kbps`, `clue_video_format`, `clue_fps`, `clue_drop_every` and `clue_photon_test`. `com.clue.measure.MeasurementKnobs` owns the extra names, the values each one accepts and the preferences they are stored in. `PcView.onCreate` calls `MeasurementKnobs.storeFromIntent` once, and `Game` and `MediaCodecDecoderRenderer` read the knobs through it. The Settings screen does not show them. `ClueClient/docs/measurements/README.md` describes the protocol.

One more extra is for checking the host-update UI, not for measuring: `clue_simulate_host_update <version>` (`--es`, `off` turns it off) makes every online, paired PC look like it offers this device that version. `com.clue.net.HostUpdateSimulation` reads it in `PcView.onCreate`, only in debug builds (behind `BuildConfig.DEBUG`), and keeps it in memory, never in preferences. While it is on, Install sends nothing to any host, and the dialogs say "Simulated".

## Tests

- JVM unit tests: `ClueClient/app/src/test/`, run with `./gradlew :app:testDebugUnitTest` from `ClueClient/`. Most cover `com.clue` classes.
- Native unit tests: `jni/moonlight-core/test/`, run on a device with `tools/native-test.sh`.
- `tools/PresenterSim.java` replays a recorded presenter trace against a model of SurfaceFlinger, to compare presenter policies on the PC.
