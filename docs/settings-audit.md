# Settings audit: Clue and ClueHost

December 2026 inventory of every setting in the Clue client and in the ClueHost desktop app: what it does today according to the code, whether it still makes sense, and what to do with it.

- **Client:** base `origin/main` at `88e41407`. Paths are relative to `ClueClient/app/src/main/` and line numbers are those of that base.
- **Host:** `DanielD2G/ClueHost`, branch `master` at `6d5cef54a`. Paths are relative to the root of that repo.

## Classification

| Class | What it means |
|---|---|
| No effect | It is saved, but nothing reads it anymore, or the code that used it was removed or replaced. |
| Fixed | The app always forces a value, or the option is disabled, and it changes nothing. |
| Not applicable | It does not work or makes no sense on the reference tablets (Lenovo Legion Tab TB323FU, POCO Pad), depends on something that no longer exists (NVIDIA GameStream, Android TV, portrait orientation) or duplicates another option. |
| Redundant with the host | ClueHost decides it (virtual display, HDR, launch modes). |
| Active | It does something real and it makes sense to keep it. |

## Summary

- **Client:** 53 visible rows in 11 categories, plus 8 hidden keys (experiments switched on through `adb` and migration markers).
- **Removed in this change:** 7 rows (*Unlock all possible frame rates*, *Use small box art*, *Optimize game settings*, *Video frame pacing*, *Allow refresh rate reduction*, *Enable system equalizer support* and *Show latency message after streaming*), the 360p and 480p resolutions, the SHIELD TV HDR patch, the commented-out Help category and the strings left orphaned, in every language. 46 visible rows remain. The seven Quick Menu entries that only said "Coming soon" were removed.
- **Decisions:** Daniel resolved all 9; the details are in [Decisions made](#decisions-made). One item is left pending for another change.
- **Host:** 131 keys (the 130 in the schema plus `adapter_pnp_id`, which is saved without being shown). 83 are active, 10 redundant with the launch modes, 2 fixed, 24 not applicable and 12 have no effect. I recommend removing 31 and fixing and hiding another 3. Details in the [second part](#cluehost-desktop-app).

## Clue client

The settings screen is `StreamSettings`, which inflates `res/xml/preferences.xml` and splits the categories into tabs (`StreamSettings.tabFor()`, `java/com/limelight/preferences/StreamSettings.java:214`). The values are read in `PreferenceConfiguration.readPreferences()` (`java/com/limelight/preferences/PreferenceConfiguration.java:642`).

### Video and Audio

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Video resolution (`list_resolution`) | Resolution requested from the host, in `Game.java:552` (`setResolution`). The first time, the panel's native one is set (`PreferenceConfiguration.java:371`). The list adds the native one and hides 1440p and 4K if the decoder can't handle them (`StreamSettings.java:945`). | Active | Keep. **No 360p or 480p** (decision 3). |
| Video frame rate (`list_fps`) | fps requested from the host, in `Game.java:526`. The list hides what the panel can't display (`StreamSettings.java:992`). The default is the panel's fastest mode (`PreferenceConfiguration.java:408`). | Active | Keep. |
| Video bitrate (`seekbar_bitrate_kbps`) | Bitrate requested from the host, in `Game.java:556`. Ranges from 0.5 to 300 Mbps. | Active | Keep. |
| Video frame pacing (`frame_pacing`) | `clue` turns on Clue's own presenter (`MediaCodecDecoderRenderer.java:1096`). `latency`, `balanced`, `cap-fps` and `smoothness` are the Moonlight modes, and they are still alive in `MediaCodecDecoderRenderer.java:1116` and `:1260`. The measurement scripts use them (`PreferenceConfiguration.applyCluePacingExtra`) and they are the fallback for tablets below API 33 (`Game.java:528`). | Fixed (`clue`) | **Removed** (decision 1). The Moonlight modes stay in the code and are forced only through `adb` for measuring (`ClueClient/docs/measurements/README.md`). |
| Stretch video to full-screen (`checkbox_stretch_video`) | Stretches the video and ignores the insets, in `Game.java:292` and `:1033`. | Active | Keep. |
| Surround sound configuration (`list_audio_config`) | Channels requested from the host, in `Game.java:564`. AAudio opens 5.1 and 7.1 only from `MIN_SDK_SURROUND` on, and otherwise falls back to AudioTrack (`java/com/clue/audio/ClueAudio.java:55`). | Active | Keep. |
| Enable system equalizer support (`checkbox_enable_audiofx`) | Opens an audio effects session, which forces AudioTrack instead of AAudio (`ClueAudio.java:56`, `AndroidAudioRenderer.java`). In other words, it adds audio latency. | Active, but against the rules | **Removed** (decision 2). AAudio stays fixed; AudioTrack remains as the fallback. |

### Controller

All of them follow Moonlight's input path, which Clue did not replace.

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Deadzone (`seekbar_deadzone`) | Stick deadzone, in `ControllerHandler.java:161`. | Active | Keep. |
| Multiple controller support (`checkbox_multi_controller`) | One controller number per device, in `ControllerHandler.java:470`, `:537` and `:1078`, and the controller mask in `Game.java:508`. | Active | Keep. |
| Xbox 360/One USB driver (`checkbox_usb_driver`) | Starts `UsbDriverService` (`Game.java:594`). Hidden without USB host. | Active | Keep. |
| Override native Xbox support (`checkbox_usb_bind_all`) | `UsbDriverService.java:141` and `:305`. | Active | Keep. |
| Mouse emulation via gamepad (`checkbox_mouse_emulation`) | Long-pressing Start toggles mouse mode (`ControllerHandler.java:2403`). | Active | Keep. |
| Analog stick for scrolling (`analog_scrolling`) | `ControllerHandler.java:2937`. | Active | Keep. |
| Emulate rumble with vibration (`checkbox_vibrate_fallback`) | Vibrates the tablet if the controller has no motor (`ControllerHandler.java:2131`). | Active | Keep. |
| Rumble strength (`seekbar_vibrate_fallback_strength`) | `ControllerHandler.java:2139`. Hidden without amplitude control. | Active | Keep. |
| Swap face buttons (`checkbox_flip_face_buttons`) | `ControllerHandler.java:2361` and `:2607`, and in the on-screen controls `VirtualControllerConfigurationLoader.java:216`. | Active | Keep. |
| Touchpad as mouse (`checkbox_gamepad_touchpad_as_mouse`) | `ControllerHandler.java:1749` and `:1806`. | Active | Keep. |
| Gamepad motion sensors (`checkbox_gamepad_motion_sensors`) | `ControllerHandler.java:774`. | Active | Keep. |
| Emulate gamepad motion sensors (`checkbox_gamepad_motion_fallback`) | Uses the tablet's gyroscope as controller 1's (`ControllerHandler.java:532`). | Active | Keep. |

### Input

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Touchscreen mode (`mouse_mode_list`) | Artemis touch modes (`java/com/clue/input/TouchMode.java`), read in `PreferenceConfiguration.java:793`. It replaced `checkbox_touchscreen_trackpad`. | Active | Keep. |
| Remember mouse mode (`checkbox_remember_mouse_mode`) | `Game.java:2368`. | Active | Keep. |
| Multi-touch gestures (`checkbox_multi_touch_gestures`) | `Game.java:2121`. | Active | Keep. |
| Mouse back/forward buttons (`checkbox_mouse_nav_buttons`) | `Game.java:1455`, `:1537` and `:2045`. | Active | Keep. |
| Remote desktop mouse mode (`checkbox_absolute_mouse_mode`) | `Game.java:1965` and `RelativeTouchContext.java:274`. | Active | Keep. |
| On-screen controls (`checkbox_show_onscreen_controls` and its 4 options: `checkbox_vibrate_osc`, `checkbox_only_show_L3R3`, `checkbox_show_guide_button`, `seekbar_osc_opacity`) | `Game.java:514` and `:585`, `ControllerHandler.java:2128`, `VirtualControllerConfigurationLoader.java:205`, `:340` and `:352`. | Active | Keep. |
| Reset on-screen controls layout (no key) | `ConfirmDeleteOscPreference`. | Active | Keep. |

### Host

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Optimize game settings (`checkbox_enable_sops`) | Sends `sops=1` in the launch (`nvhttp/NvHTTP.java:905`). In ClueHost it is only copied into the `SUNSHINE_CLIENT_ENABLE_SOPS` and `APOLLO_CLIENT_ENABLE_SOPS` variables of the launched app (`src/process.cpp:1869` and `:1886` in the host); nothing else reads it. It was GeForce Experience's game optimization. | No effect | **Removed.** The launch still sends `sops=1`, the `StreamConfiguration` default. |
| Play audio on PC (`checkbox_host_audio`) | `localAudioPlayMode` in the launch (`Game.java:558`). The host honors it (`src/audio.cpp:397`). | Active | Keep. |

### Interface

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Picture-in-Picture observer mode (`checkbox_enable_pip`) | `Game.java:741`. | Active | Keep. |
| Language (`list_languages`) | From Android 13 on, it opens the system's per-app language (`LanguagePreference.java:31`); the saved value is migrated to the system and goes back to "default" (`UiHelper.java:71`). The summary said "Language to use for Moonlight". | Active | Keep. **Summary fixed** to "Language to use for Clue" (decision 6). |
| Use small box art (`checkbox_small_icon_mode`) | The Library always uses the cover card (`grid/AppGridAdapter.java:80`, with a Clue `if (true)`), so the value changed nothing. | No effect | **Removed**, along with `SmallIconCheckboxPreference` and the `app_grid_item*` layouts. |
| Back Menu (`checkbox_enable_quit_dialog`) | Artemis's in-game menu when pressing back (`Game.java:2195`, `:2289` and `:3065`, `ControllerHandler.java:2400`). | Active | Keep. |
| Smart Clipboard Sync (`checkbox_smart_clipboard_sync`) | `Game.java:3114` and `:3156`. The summary said "(requires Apollo)". | Active | Keep. **Summary fixed**, without the mention (decision 9). |
| Clipboard Sync Toast (`checkbox_smart_clipboard_sync_toast`) | `Game.java:3245`. | Active | Keep. |
| Hide clipboard content (`checkbox_hide_clipboard_content`) | `Game.java:3298`. | Active | Keep. |
| Disable default Special Keys (`checkbox_enable_clear_default_special_button`) | `GameMenu.java:167`. | Active | Keep. |
| Import special keys (`import_special_button_file`) | Imports a JSON with shortcuts for the in-game menu (`StreamSettings.java:1162`). | Active | Keep. |
| Custom Keys help (`option_help_custom_keys`) | Opens the wiki of the Artemis fork (ClassicOldSong). | Active, but external | Keep (decision 7). Pending: document the JSON format in `docs/`. |

### Advanced

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Unlock all possible frame rates (`checkbox_unlock_fps`) | It only changed the fps list: with the option on, it also showed the values the panel can't display (`StreamSettings.java:992`). Clue already offers 120, 144 and 165 depending on the panel. | Fixed (off) | **Removed.** The fps the panel can't display are always hidden. |
| Allow refresh rate reduction (`checkbox_reduce_refresh_rate`) | Only matters with `balanced` pacing (`Game.java:867`). With the Clue presenter, which is the default, it does nothing. | No effect with the default | **Removed** (decision 1). When Balanced with FPS limit or Prefer smoothest video is forced through `adb`, the tablet may lower the panel's refresh rate, as those modes did with the option on. |
| Disable warning messages (`checkbox_disable_warnings`) | `Game.java:2704` and `:2795`. | Active | Keep. |
| Change codec settings (`video_format`) | Forces AV1, HEVC or H.264 (`MediaCodecDecoderRenderer.java:250`, `:265` and `:293`). The measurement scripts change it through `adb`. | Active | Keep, with "Always H.264" included (decision 5). |
| Enable HDR (`checkbox_enable_hdr`) | `Game.java:426`. Hidden on screens without HDR10: on the POCO Pad, which only has Dolby Vision, it doesn't appear; on the Legion it does. | Active | Keep (decision 8). |
| Force full range video (`checkbox_full_range`) | `MediaCodecDecoderRenderer.java:479`. | Active | Keep. |
| Show performance stats (`checkbox_enable_perf_overlay`) | Clue's frame meter (`Game.java:3326` and `:3353`) and the text overlay (`MediaCodecDecoderRenderer.java:1615`). | Active | Keep. |
| Show latency message after streaming (`checkbox_enable_post_stream_toast`) | Toast with Moonlight's latency averages (`Game.java:1175`). According to `AGENTS.md`, those numbers are not reliable. | Active, but misleading | **Removed** (decision 4). The overlay and Clue's traces already show latency; the averages are still in the details of the crash reports. |
| SHIELD TV HDR patch (no key) | Disabled the HDR toggle on one SHIELD Android TV firmware (`StreamSettings.java:1093`, `PreferenceConfiguration.java:635`). | Not applicable | **Removed.** |

### Clue

| Setting (key) | What it does today | Class | Recommendation |
|---|---|---|---|
| Clue performance traces (`clue_trace_enabled`) | `Game.java:2867`. | Active | Keep. |
| About Clue (`clue_about`) | Link to the README. The summary has the version written by hand ("Clue 0.1.0"). | Active | Later, take the version from `BuildConfig`. |
| Privacy policy (`clue_privacy`) | Link to `docs/privacy.md`. | Active | Keep. |

### Categories, values and strings

| Item | Status | Recommendation |
|---|---|---|
| Commented-out Help category in `preferences.xml:329` (setup guide, troubleshooting, privacy) and its commented-out Fire TV check in `StreamSettings.java:798` | No effect | **Removed.** The guide opens from Help in the rail and privacy is in the Clue tab. |
| Orphaned strings: `title_/summary_checkbox_touchscreen_trackpad`, `title_/summary_disable_frame_drop`, `title_osc_opacity`, `category_help`, `title_/summary_setup_guide`, `title_/summary_troubleshooting`, `summary_privacy_policy`, plus those of the 3 removed rows | No effect | **Removed** from all 26 languages. |
| 360p and 480p resolutions (`resolution_values`) | Active, but useless on panels of 1600p or more | **Removed** (decision 3). An install that had one saved switches to the native resolution on startup (`ClueDefaults.isRemovedResolution`). |
| Texts that named Moonlight, Apollo or Sunshine as the product: Language summary, Smart Clipboard Sync, network test, pairing, PC search, decoder error, permissions, "Server Command", clipboard sync and help for adding a PC | Active | **Fixed** in English and Spanish (decision 9): they now say Clue or ClueHost. Attribution, credits and license were not touched. In the other 24 languages, "Moonlight" became "Clue" where it named the app. |
| Native portrait entry on nearly square screens (`StreamSettings.addNativeResolutionEntries`) | Not applicable | `DanielD2G/Clue#11` removes it; not touched here. |
| Other orphaned strings outside settings: `applist_details_id`, `applist_menu_cancel`, `applist_menu_tv_channel`, `applist_refresh_error_*`, `clue_qm_advanced_summary`, `clue_qm_end_session_title`, `launcher_tab_computers`, `local_network_rationale`, `pcview_menu_unpair_pc`, `wol_waking_pc` | No effect | Another change. This one only covers the settings ones. |

### Hidden keys

They have no row on the screen. They stay as they are.

| Key | What it is for |
|---|---|
| `clue_async_decode` | A/B experiment for asynchronous decode (`PreferenceConfiguration.java:471`). Switched on with an `adb` extra. |
| `clue_aaudio` | A/B between AAudio and AudioTrack (`ClueAudio.PREF`). |
| `clue_present`, `clue_drop_every` | Presenter variant and forced dropping for measuring (`Game.java:2858` and `:2861`, `MediaCodecDecoderRenderer.java:338`). |
| `clue_photon_test` | Button-to-photon test (`PcView.java:169`). |
| `clue_pacing_v3`, `clue_fps_native_v1`, `clue_touch_mode_v1` | Markers for migrations that run only once (`PreferenceConfiguration.applyClueFirstRunDefaults`). `clue_pacing_v3` replaces `clue_pacing_v2`, which stays saved and nobody reads. |
| `frame_pacing` | No row since this change. It is `clue` unless a measurement script passes another mode with `--es clue_pacing`. |

## What changed in this PR

One commit per group:

1. **Unlock all possible frame rates.** Removed. Its default value (off) stays as fixed behavior: the fps list hides what the panel can't display.
2. **Use small box art.** Removed, with its own preference and the two Moonlight grid layouts that only it selected.
3. **Optimize game settings (SOPS).** Removed. The launch still sends `sops=1`, so the host sees the same as before.
4. **SHIELD TV HDR patch.** Removed.
5. **Commented-out Help category and orphaned strings.** Removed.
6. **Video frame pacing and Allow refresh rate reduction.** Removed. Pacing stays fixed on the Clue presenter. The Moonlight modes are forced only through `adb` for measuring; how to do it is in `ClueClient/docs/measurements/README.md`.
7. **Enable system equalizer support.** Removed. AAudio stays fixed, with AudioTrack as the fallback when AAudio doesn't open.
8. **360p and 480p resolutions.** Removed from the list.
9. **Show latency message after streaming.** Removed, with its toast and its strings.
10. **Texts.** English and Spanish name Clue or ClueHost where they said Moonlight, Apollo or Sunshine as the product. The other 24 languages say Clue where they said Moonlight. The network test warning about unreachable servers still names Moonlight, because those servers belong to Moonlight, and the paragraph recommending the Moonlight Internet Hosting Tool was removed. The privacy policy summary became translatable, with a Spanish version.
11. **Quick Menu.** Removed the seven entries that only showed "Coming soon": pan/zoom, rotate screen, touch sensitivity, on-screen special keys, full on-screen keyboard, floating button and the pan/zoom card with its Display tab, which was left empty. The `Game.java` stubs and their strings went too. The four-finger tap, which opened the full keyboard stub, is still consumed but does nothing.

None of this touches the video, audio or input pipeline. An install that had any of the removed keys saved starts the same: the key stays in the preferences file and nobody reads it. *Reset streaming settings* still deletes `checkbox_unlock_fps`.

Edge cases:

- **Unlock FPS:** if someone had it on and chose, for example, 165 fps on a 120 Hz panel, the saved value is kept until they open Settings. There the list lowers it to the highest the panel supports, as already happened with the option off.
- **Pacing:** the `clue_pacing_v3` migration moves every install to `clue` once, even someone who had picked a Moonlight mode by hand. From then on only the measurement scripts change it, and their choice lasts until the next run.
- **Resolution:** an install with 360p or 480p saved switches to the panel's native resolution on the next startup. Tested on the Legion: `854x480` became `3040x1904`.
- **Equalizer and latency message:** whoever had them on loses the effect; there is nothing to migrate.

**Tested:** it builds, the 108 JVM tests pass and the Legion TB323FU shows the Video & Audio, Interface, Advanced and Clue tabs correctly, without crashes, also with the app in Spanish and German. The Quick Menu was checked with the debug preview (`UiPreviewActivity`), which builds the same panel. **Not tested:** the POCO Pad, a real stream and the Quick Menu inside a stream.

## Decisions made

Daniel resolved the audit's 9 decisions on 2026-12-04.

| # | Item | Decision | Status |
|---|---|---|---|
| 1 | Moonlight frame pacing modes and *Allow refresh rate reduction* | Remove them from the screen. The Clue presenter stays fixed and the modes are forced through `adb` for measuring. | Done. |
| 2 | *Enable system equalizer support* | Remove it; AAudio stays fixed. | Done. |
| 3 | 360p and 480p resolutions | Remove them. A saved one falls back to the default resolution. | Done; it falls back to the panel's native one. |
| 4 | *Show latency message after streaming* | Remove it. | Done. |
| 5 | "Always H.264" codec | Keep it. | No changes. |
| 6 | Language | Keep it and fix the "for Moonlight". | Done. |
| 7 | Custom Keys help | Keep the link to the Artemis wiki. | No changes. **Pending:** document the JSON format in `docs/`. |
| 8 | Enable HDR | Keep it. | No changes. |
| 9 | Texts with Moonlight or Apollo | Fix them in English and Spanish, without touching attribution, credits or license. | Done, in English and Spanish; in the other 24 languages, "Moonlight" became "Clue". |

## ClueHost desktop app

Inventory only: this change does not touch the host repo. Base: `origin/master` of `DanielD2G/ClueHost` at `6d5cef54a`. Paths are relative to the root of that repo.

**Where the settings come from.** The app does not define any setting of its own. Every field comes from the schema the host serves (`settings.schema`), which is read from `src_assets/common/assets/clue/settings_schema.json` (`src/control/control_host_backend.cpp:111`). That file was not in the extracted snapshot and I read it from `origin/master` with `git show`. There are 130 keys: Video 3, Display 9, Input 8, Audio 5 and Advanced 105. `settings.set` rejects any key that is not in the schema (`src/control/control_settings.cpp:83`), and no other page writes `sunshine.conf`: Apps writes `apps.json`, while Pairing, Logs and Maintenance only read. The only key the app writes without showing it is `adapter_pnp_id`: the host adds it every time `adapter_name` is saved (`src/control/control_host_backend.cpp:123-127`).

**About the launch modes.** The code for Desktop, Second screen, Mirror and Xbox mode **is not in `origin/master`**. It lives in the branch `feat/wonderful-napier-76784f` (commits `1a162093d`, `42e12a593` and `1e1aa1b86`, function `apply_builtin_virtual_display` in `src/session_display_policy.h` of that branch). What this audit marks as "Redundant with Clue/launch modes" holds once that branch lands in master. In the snapshot, `apply_builtin_virtual_display` (`src/session_display_policy.h:18-29`) only handles the old "Virtual Display" entry.

**Values ClueHost already fixes and the app doesn't show**, for context (`src/config.cpp`):
- `capture = ddx` (`:934`).
- `nvenc_twopass = disabled` and `nvenc_split_encode = enabled` (`:868-869`).
- `dd_use_sunshine_virtual_display_driver = true` (`:973`).
- `frame_limiter_enable = false` (`:1074`).

### Video

| Setting | Key | What it does today (file:line) | Classification | Recommendation |
|---|---|---|---|---|
| HEVC support | `hevc_mode` | Read in `src/config.cpp:1810`. Decides which HEVC profiles (8-bit or 10-bit HDR) are probed and advertised to the client (`src/video.cpp:7826-7830`, `src/nvhttp.cpp:4661-4673`). | Active | keep |
| AV1 support | `av1_mode` | Read in `src/config.cpp:1811`. Same for AV1 (`src/video.cpp:7827-7832`, `src/nvhttp.cpp:4679-4685`). | Active | keep |
| Maximum bitrate | `max_bitrate` | Read in `src/config.cpp:2086`. Caps the bitrate the client requests (`src/rtsp.cpp:2480-2483`). | Active | keep |

### Display

| Setting | Key | What it does today (file:line) | Classification | Recommendation |
|---|---|---|---|---|
| Device configuration | `dd_configuration_option` | Read in `src/config.cpp:2000`. Prepares the physical display (activate it, make it primary or leave it as the only one) in `src/display_device_policy.cpp:177`. With a virtual display, the layout decides the preparation and overrides this value (`src/platform/windows/display_helper_request_helpers.cpp:486` and `:559-563`; `src/session_display_policy.h:156-161` raises `verify_only` to `ensure_active`). In the launch modes branch, Desktop, Second screen and Xbox mode force it. It only still has an effect in Mirror and with the physical display. | Redundant with Clue/launch modes | fix and hide (`verify_only`) |
| Display ID | `output_name` | Read in `src/config.cpp:1967`. Chooses which physical monitor is captured (`src/nvhttp.cpp:2259-2262`, `src/display_device_policy.cpp:179`). Virtual displays ignore it because they use `sunshine:virtual_display`. Useful for Mirror. | Active | keep (could be called "Monitor for Mirror") |
| Adapter name | `adapter_name` | Read in `src/config.cpp:1961`. Chooses the capture and encode GPU (`src/platform/windows/display_base.cpp:854-863`, `src/main.cpp:936`). Matters on laptops with an iGPU and NVIDIA. | Active | keep |
| (hidden) | `adapter_pnp_id` | Written by the host when saving `adapter_name` (`src/control/control_host_backend.cpp:123-127`). Read in `src/config.cpp:1962` and used together with the name (`src/platform/windows/display_base.cpp:860`, `src/nvhttp.cpp:1088`). | Active | keep hidden |
| Screen resolution | `dd_resolution_option` | Read in `src/config.cpp:2001`. Changes the target's resolution (`src/display_device_policy.cpp:95`, `src/platform/windows/display_helper_request_helpers.cpp:495`). In Mirror it also changes the physical monitor's. | Active | keep |
| Manual resolution | `dd_manual_resolution` | Read in `src/config.cpp:2002`. Used with `manual` (`src/display_device_policy.cpp:101`). | Active | keep |
| Screen refresh rate | `dd_refresh_rate_option` | Read in `src/config.cpp:2003`. Changes the target's refresh rate (`src/display_device_policy.cpp:118`, `src/platform/windows/display_helper_request_helpers.cpp:496`). | Active | keep |
| Manual refresh rate | `dd_manual_refresh_rate` | Read in `src/config.cpp:2004`. Used with `manual` (`src/display_device_policy.cpp:128`). | Active | keep |
| HDR | `dd_hdr_option` | Read in `src/config.cpp:2005`. Turns the target's HDR on or off according to what the client asks for (`src/display_device_policy.cpp:182`). | Active | keep |
| Restore as soon as the client disconnects | `dd_config_revert_on_disconnect` | Read in `src/config.cpp:2015`. Restores the displays as soon as the client drops, without waiting for the pause timeout (`src/nvhttp.cpp:1173`, `src/stream.cpp:4009`). | Active | keep |

### Input

| Setting | Key | What it does today (file:line) | Classification | Recommendation |
|---|---|---|---|---|
| Enable keyboard input | `keyboard` | Read in `src/config.cpp:2310`. Discards incoming keys (`src/input.cpp:1131`, `:1237`). | Active | keep |
| Enable mouse input | `mouse` | Read in `src/config.cpp:2309`. Discards the mouse (`src/input.cpp:669`, `:823`). | Active | keep |
| Enable gamepad input | `controller` | Read in `src/config.cpp:2312`. Discards the gamepads (`src/input.cpp:1266`, `:1347`). | Active | keep |
| Emulated gamepad type | `gamepad` | Read in `src/config.cpp:2302`. Chooses the backend and model of the virtual gamepad (ViGEm or VHF) in `src/platform/windows/input.cpp:537-543` and `:1577-1582`. The `usbip_ds5` option ("DualSense with waveform haptics") exists for PCM haptics, and Clue doesn't negotiate them (see the next row). | Active | keep, removing the `usbip_ds5` option |
| Forward controller rumble | `forward_rumble` | Read in `src/config.cpp:2328`. Cuts or forwards vibration (`src/platform/windows/input.cpp:387`, `src/platform/windows/vhf_gamepad.cpp:621`). | Active | keep |
| DualSense haptics strength | `dualsense_haptics_gain` | Read in `src/config.cpp:2306`. Scales PCM haptics (`src/stream.cpp:1448`), but only if the client negotiated `ML_FF_HAPTICS_PCM`. Otherwise the packet is discarded (`src/stream.cpp:1427-1433`). Clue's `moonlight-common-c` doesn't declare that flag: only `ML_FF_FEC_STATUS` and `ML_FF_SESSION_ID_V1`. | Not applicable | remove |
| Native pen/touch support | `native_pen_touch` | Read in `src/config.cpp:2317`. Advertises native pen and touch (`src/platform/windows/input.cpp:2328`). | Active | keep |
| High resolution scrolling support | `high_resolution_scrolling` | Read in `src/config.cpp:2316`. Allows fine scrolling instead of full steps (`src/input.cpp:1200`, `:1223`). | Active | keep |

### Audio

| Setting | Key | What it does today (file:line) | Classification | Recommendation |
|---|---|---|---|---|
| Stream audio | `stream_audio` | Read in `src/config.cpp:2184`. If off, no audio is captured (`src/audio.cpp:337`). | Active | keep |
| Audio sink | `audio_sink` | Read in `src/config.cpp:2182`. It is the device that gets captured (`src/audio.cpp:382`, `:563`). | Active | keep |
| Virtual sink | `virtual_sink` | Read in `src/config.cpp:2183`. It is the virtual sink the audio is redirected to. If left empty it uses Steam Streaming Speakers (`src/platform/windows/audio.cpp:1166-1185`). | Active | keep |
| Keep audio sink as default | `keep_sink_default` | Read in `src/config.cpp:2189`. If Windows changes the default device, it puts it back on the virtual sink (`src/platform/windows/audio.cpp:1230-1238`). | Active | keep |
| High quality audio | `high_quality_audio` | Read in `src/config.cpp:2186`. Only raises the AC-3 and E-AC-3 bitrate: "ignored for Opus" (`src/audio.h:70`, `src/audio.cpp:509-543`, `src/rtsp.cpp:2559`). Clue only uses Opus (see `audio_format`). | Not applicable | remove |

### Advanced

| Setting | Key | What it does today (file:line) | Classification | Recommendation |
|---|---|---|---|---|
| Streaming display | `virtual_display_mode` | Read in `src/config.cpp:1972`. Chooses between the physical display, one virtual display per client or a shared virtual display (`src/nvhttp.cpp:1640`, `:1659`, `src/main.cpp:934`). On Windows 10 it is forced to `disabled` if not configured (`src/config.cpp:1977`). In the launch modes branch, Mirror forces `disabled` and the virtual modes force `per_client`. It only still decides for regular apps. | Redundant with Clue/launch modes | fix and hide (`per_client`), see open questions |
| How it joins the desktop | `virtual_display_layout` | Read in `src/config.cpp:1991`. Defines the virtual display layout: exclusive, extended and variants (`src/nvhttp.cpp:2061`). In the launch modes branch it is always overridden: apps and Desktop stay on `exclusive`, Second screen on `extended` and Mirror without a virtual display. | Redundant with Clue/launch modes | remove (when the branch lands) |
| Virtual display scale | `dd_virtual_display_scale` | Read in `src/config.cpp:2027`. It is the Windows scaling on the virtual display (`src/platform/windows/virtual_display_sunshine.cpp:7234`). | Active | keep |
| HDR requested by the client | `dd_hdr_request_override` | Read in `src/config.cpp:2006`. Forces HDR on or off regardless of what the client asks for (`src/nvhttp.cpp:3726`, `src/hdr_request_policy.h:32-43`). | Active | keep |
| Virtual screen limit | `virtual_display_max_clients` | Read in `src/config.cpp:1993`. It is the quota of virtual displays (`src/nvhttp.cpp:644`). Only matters with several windows or Remote Monitor clients (`docs/configuration.md:1600-1606`). | Redundant with Clue/launch modes | remove (doubtful) |
| Confirm before replacing a running app | `remote_monitor_confirm_app_replacement` | Read in `src/config.cpp:1998`. Asks for confirmation before replacing an app that is running (`src/nvhttp.cpp:4734`, `:5744`). | Redundant with Clue/launch modes | remove (doubtful) |
| Mute audio on Remote Monitor | `remote_monitor_mute_audio` | Read in `src/config.cpp:1994`. Mutes the Remote Monitor stream (`src/stream.cpp:4768`). Remote Monitor is for opening several Moonlight windows on one PC (`docs/configuration.md:1645-1656`). In Clue, Second screen covers that case. | Redundant with Clue/launch modes | remove (doubtful) |
| Remove it when the Remote Monitor stream ends | `remote_monitor_disconnect_on_stream_end` | Read in `src/config.cpp:1995`. Releases the Remote Monitor display (`src/stream.cpp:4314`). | Redundant with Clue/launch modes | remove (doubtful) |
| Remove it when the client disconnects | `remote_monitor_disconnect_on_client_disconnect` | Read in `src/config.cpp:1996`. Same as the previous one, but when the client disconnects (`src/nvhttp.cpp:8213`, `src/stream.cpp:4315`). | Redundant with Clue/launch modes | remove (doubtful) |
| Terminate on the first request | `remote_monitor_terminate_on_first_request` | Read in `src/config.cpp:1997`. Changes how Remote Monitor closes (`src/nvhttp.cpp:5249`). | Redundant with Clue/launch modes | remove (doubtful) |
| Auto-activate ClueHost virtual display | `dd_activate_virtual_display` | Read in `src/config.cpp:2024`. Only checked if `virtual_display_mode` is neither `per_client` nor `shared` (`src/video.cpp:194-197`). Duplicates `virtual_display_mode`. | Not applicable (duplicates another option) | remove |
| Always-available virtual displays | `dd_virtual_display_permanent_count` | Read in `src/config.cpp:2038-2047`. Keeps fixed virtual displays even when there is no stream (`src/platform/windows/virtual_display_sunshine.cpp:5823`, `:9047`). | Active | doubtful (remove) |
| Display restore engine | `dd_display_helper_engine` | Read in `src/config.cpp:2022`. With `auto` it uses v2 in pre-release and legacy in release (`src/platform/windows/display_helper_integration.cpp:903-913`). It is a technical detail. | Active | fix and hide (`auto`) |
| Vulkan HDR layer for virtual displays | `vulkan_hdr_layer` | Read in `src/config.cpp:2035`. Registers the Vulkan HDR layer (`src/main.cpp:884`, `src/config_store.cpp:80-92`). | Active | fix and hide (`enabled`) |
| HDR 10-bit workaround for physical dummy plugs | `dd_wa_dummy_plug_hdr10` | Read in `src/config.cpp:2084`. It is for physical dummy plugs (`src/display_device_policy.cpp:181`, `src/platform/windows/display_helper_request_helpers.cpp:531`) and also forces `frame_limiter_disable_vsync` (`src/config.cpp:2156-2158`). Clue uses the virtual display. | Not applicable | remove |
| Fallback display mode | `fallback_mode` | Read in `src/config.cpp:2089`. Only used if `/launch` arrives without `mode` (`src/nvhttp.cpp:3537`). Clue always sends it (`ClueClient/.../NvHTTP.java:904`). | Redundant with Clue/launch modes | remove |
| Remove virtual display after final restore | `dd_remove_virtual_display_after_restore` | Read in `src/config.cpp:2014`. Decides whether the virtual display is deleted or kept on restore (`src/stream.cpp:4045`). It is a technical detail. | Active | fix and hide |
| Display restore delay | `dd_config_revert_delay` | Read in `src/config.cpp:2009`. Waits before restoring the displays (`src/process.cpp:3589`, `src/stream.cpp:4087`). | Active | keep |
| Always restore from snapshot | `dd_always_restore_from_golden` | Read in `src/config.cpp:2021`. Uses the golden-first strategy on restore (`src/platform/windows/display_helper_integration.cpp:2237`, `src/platform/windows/display_helper_v2/operations.cpp:1040`). It is a technical detail. | Active | fix and hide (`enabled`) |
| Keep a disconnected virtual display for | `dd_paused_virtual_display_timeout_secs` | Read in `src/config.cpp:2018`. Keeps the display paused (`src/stream.cpp:4012`) and also **ends the session left without a stream** (`src/clue_idle_session.cpp:26`). The host default is **600** (`src/config.cpp:962`), but the schema says **7200** (`settings_schema.json:743`). The app shows 7200 when the key is missing, and "reset to default" deletes the key, which leaves it at 600. | Active | rename ("End an abandoned session after") and fix the schema default to 600 |
| Restore snapshot hotkey | `dd_snapshot_restore_hotkey` | Read in `src/config.cpp:2052-2056` and registered in `src/config.cpp:2474` and `src/platform/windows/hotkey_manager.cpp:121`. | Active | keep |
| Restore hotkey modifiers | `dd_snapshot_restore_hotkey_modifiers` | Read in `src/config.cpp:2059-2063`. Uses the same consumer as the previous one. | Active | keep |
| End all streams hotkey | `end_stream_hotkey` | Read in `src/config.cpp:2065` and registered in `src/config.cpp:2470` and `src/platform/windows/end_stream_hotkey.cpp:278`. | Active | keep |
| End all streams hotkey modifiers | `end_stream_hotkey_modifiers` | Read in `src/config.cpp:2067-2071`. Uses the same consumer as the previous one. | Active | keep |
| Smooth Windows capture cadence | `wgc_pacing_smoothing` | Read in `src/config.cpp:1951`. Used by the common `display_base_t::capture` loop (`src/platform/windows/display_base.cpp:405`, `:605`), so it **also applies to DDA**, which is the fixed capture. The name "WGC" is misleading. | Active | rename ("Smooth capture cadence") |
| Direct Windows capture input | `wgc_direct_encoder_input` | Read in `src/config.cpp:1952`. Only exists in WGC (`src/platform/windows/display_wgc.cpp:293`). Capture is fixed at `ddx` (`src/config.cpp:934`) and with `ddx` WGC is never chosen (`src/platform/windows/display_base.cpp:1681`, `:1716`, `src/framegen_policy.h:182-187`). | Fixed | remove |
| Frame limiter provider | `frame_limiter_provider` | Read in `src/config.cpp:2094`. Chooses RTSS or the NVIDIA Control Panel for the automatic cap on virtual displays (`src/platform/windows/frame_limiter.cpp:363-374`). | Active | keep |
| Frame limiter FPS limit | `frame_limiter_fps_limit` | Read in `src/config.cpp:2098`. Replaces the default cap (`src/platform/windows/frame_limiter.cpp:335-337`). | Active | keep |
| Capture timing (virtual screen refresh) | `frame_limiter_auto_virtual_framegen` | Read in `src/config.cpp:2123-2151`. Defines the virtual display's refresh rate (4x, 2x or 1000 Hz) and the automatic cap (`src/nvhttp.cpp:1291-1292`, `src/config.h:405-418`). | Active | keep |
| Disable VSYNC during streams | `frame_limiter_disable_vsync` | Read in `src/config.cpp:2121`. Turns VSYNC off through NVCP (`src/platform/windows/frame_limiter.cpp:322`, `src/platform/windows/display_helper_request_helpers.cpp:540`). | Active | keep |
| Limit frame rate | `limit_framerate` | Read in `src/config.cpp:1808`. Uses the `/launch` fps as the encode fps and, if there is "warp" (2x or more), multiplies the bitrate (`src/rtsp.cpp:2450-2452`, `:2490-2493`). It only changes something when the `/launch` fps and `maxFPS` differ, and Clue can send them different (`ClueClient/.../Game.java:553-554`). | Active | doubtful (keep) |
| Allow non-Reflex RTSS modes on virtual displays | `rtss_allow_virtual_display_override` | Read in `src/config.cpp:2155`. If off, on a virtual display with an NVIDIA GPU Reflex is forced (`src/platform/windows/frame_limiter.cpp:258-266`, `src/framegen_policy.h:80-101`). | Active | fix and hide together with the next one (doubtful) |
| RTSS SyncLimiter mode | `rtss_frame_limit_type` | Read in `src/config.cpp:2154` and used in `src/platform/windows/rtss_integration.cpp:2398`. On a virtual display with NVIDIA it is overridden with `"nvidia reflex"` on every stream (`src/platform/windows/frame_limiter.cpp:191-192`, `:295`), unless the previous option is on. With the physical display there is no limiter, because `frame_limiter_enable` is fixed at `false` (`src/config.cpp:1074`). | Fixed | fix and hide |
| Use legacy Lossless Scaling detection | `lossless_scaling_legacy_auto_detect` | Read in `src/config.cpp:2161`. Only applies to apps with Lossless Scaling turned on (`src/process.cpp:1235`), and the native app doesn't edit that per-app option. | Not applicable | remove |
| Keyboard and mouse input backend | `keyboard_mouse_backend` | Read in `src/config.cpp:2311`. Chooses between VHF and SendInput (`src/platform/windows/input.cpp:583-585`, `src/platform/windows/vhf_gamepad.cpp:992`). | Active | keep |
| Enable input-only mode | `enable_input_only_mode` | Read in `src/config.cpp:2318`. Enables the Remote Input system app, which provides input without video (`src/nvhttp.cpp:5685`, `src/process.cpp:5069`). | Active | doubtful |
| App ordering for legacy clients | `legacy_ordering` | Read in `src/config.cpp:2327`. Prepends invisible padding so that a client that sorts by name respects the host's order (`src/nvhttp.cpp:5034-5038`). Clue sorts alphabetically (`ClueClient/.../AppGridAdapter.java:156-160`), so it applies to it. | Active | rename ("Keep the host's app order in Clue") |
| Emulate a DS4 gamepad if motion sensors… | `motion_as_ds4` | Read in `src/config.cpp:2304`. Only with `gamepad=auto` (`src/platform/windows/input.cpp:1589`, `src/platform/windows/vhf_gamepad_policy.cpp:113`). | Active | keep (show only with `gamepad=auto`) |
| Emulate a DS4 gamepad if a touchpad… | `touchpad_as_ds4` | Read in `src/config.cpp:2307`. Only with `gamepad=auto` (`src/platform/windows/input.cpp:1592`, `src/platform/windows/vhf_gamepad_policy.cpp:116`). | Active | keep (show only with `gamepad=auto`) |
| Map Back/Select to touchpad click | `ds4_back_as_touchpad_click` | Read in `src/config.cpp:2303`. Only with `gamepad == "ds4"` (`src/platform/windows/input.cpp:1829`). | Active | keep (show only with `gamepad=ds4`) |
| Always send scancodes | `always_send_scancodes` | Read in `src/config.cpp:2314`. Only on the SendInput path (`src/platform/windows/input.cpp:848`). With VHF, the key is resolved earlier (`:803-829`). | Active | doubtful |
| Home/Guide button emulation timeout | `back_button_timeout` | Read in `src/config.cpp:2283`. Holding Back emulates Guide (`src/input.cpp:1743-1771`). | Active | keep |
| Keyboard key for Home/Guide | `guide_button_key` | Read in `src/config.cpp:2270`. Uses a key as Guide (`src/input.cpp:1083`). | Active | keep |
| Home/Guide target controller slot | `guide_button_controller` | Read in `src/config.cpp:2271`. Chooses the gamepad that receives that Guide (`src/input.cpp:1092-1095`). | Active | keep |
| Map right Alt key to Windows key | `key_rightalt_to_key_win` | Read in `src/config.cpp:2276-2280`. Adds a keybinding (`src/input.cpp:945`). | Active | keep |
| Key repeat delay | `key_repeat_delay` | Read in `src/config.cpp:2297`. Used by the host's auto-repeat (`src/input.cpp:1185`), which doesn't run with the VHF keyboard because Windows already repeats (`src/input.cpp:1178-1185`, `src/platform/windows/input.cpp:789-796`). | Active | doubtful |
| Key repeat frequency | `key_repeat_frequency` | Read in `src/config.cpp:2290`. Same as the previous one (`src/input.cpp:1079`). | Active | doubtful |
| Automatically select audio capture sink | `auto_capture_sink` | Read in `src/config.cpp:2190`. Restarts capture if the device changes (`src/audio.cpp:442`). | Active | fix and hide (`enabled`) |
| Audio stream format | `audio_format` | Read in `src/config.cpp:2185`. Offers AC-3 or E-AC-3 with `x-ss-audio-codec-offer` (`src/rtsp.cpp:2158-2164`). If the client doesn't accept it, it falls back to Opus (`src/rtsp.cpp:2561-2566`), and Clue's `moonlight-common-c` doesn't accept it. | Not applicable | remove |
| Capture audio sink only | `audio_sink_capture_only` | Read in `src/config.cpp:2187`. Captures the sink without redirecting the audio (`src/audio.cpp:392`). | Active | keep |
| Install Steam audio drivers | `install_steam_audio_drivers` | Read in `src/config.cpp:2188`. Installs Steam Streaming Speakers if they are missing (`src/platform/windows/audio.cpp:3236-3239`). | Active | fix and hide (`enabled`) |
| RTX HDR | `rtx_hdr` | Read in `src/config.cpp:1942`. Only turns on if **in addition** an app has the `rtx_hdr` override (`src/rtsp.h:246-249`, `src/rtsp.cpp:191-192`, `src/platform/windows/rtx_hdr_policy.cpp:44`). The native app doesn't edit per-app overrides: only name, command, folder and cover. | Not applicable | remove (or turn it into a per-app setting) |
| Force SDR source for RTX HDR | `rtx_hdr_force_sdr` | Read in `src/config.cpp:1943` and nobody uses it ("Legacy compatibility setting", `src/config.h:150`). | No effect | remove |
| Peak brightness (nits) | `rtx_hdr_peak_brightness` | Read in `src/config.cpp:1948`. Besides RTX HDR, it defines the **maximum HDR brightness (EDID) of every virtual display** (`src/platform/windows/virtual_display_sunshine.cpp:7258-7260`) and the stream's peak (`src/rtsp.cpp:199`). | Active | rename and move ("Virtual display HDR peak brightness") |
| SDR brightness | `rtx_hdr_sdr_brightness` | Read in `src/config.cpp:1944`. Only matters with RTX HDR active (`src/platform/windows/rtx_hdr_runtime.cpp:55`). | Not applicable | remove |
| Middle gray | `rtx_hdr_middle_gray` | Read in `src/config.cpp:1947`. Same as the previous one (`src/platform/windows/rtx_hdr_runtime.cpp:54`). | Not applicable | remove |
| Contrast | `rtx_hdr_contrast` | Read in `src/config.cpp:1945`. Same as the previous one (`src/platform/windows/rtx_hdr_runtime.cpp:52`). | Not applicable | remove |
| Saturation | `rtx_hdr_saturation` | Read in `src/config.cpp:1946`. Same as the previous one (`src/platform/windows/rtx_hdr_runtime.cpp:53`). | Not applicable | remove |
| Video encoder | `encoder` | Read in `src/config.cpp:1953`. Chooses the encoder (`src/video.cpp:7865-7871`, list in `src/video.cpp:2754-2779`). With NVIDIA, `Automatic` already picks NVENC. QuickSync, AMF, Media Foundation and Software don't apply. | Not applicable | fix and hide (`""`, or `nvenc`) |
| Ignore encoder probe failure | `ignore_encoder_probe_failure` | Read in `src/config.cpp:2090` and has no consumer. | No effect | remove |
| PyroWave support | `pyrowave` | Read in `src/config.cpp:1812`. Probes the PyroWave codec at startup (`src/video.cpp:7748`). Clue has no PyroWave (it doesn't appear in `ClueClient`). | Not applicable | fix at `disabled` and hide (saves the probe) |
| Minimum FPS target | `minimum_fps_target` | Read in `src/config.cpp:2087`. Resends frames when the image is still (`src/video.cpp:5541-5545`). | Active | keep |
| Minimum CPU thread count | `min_threads` | Read in `src/config.cpp:1813`. Only used by the software scaler and the software encoder's slices (`src/video.cpp:1137`, `:4512`). | Not applicable | remove |
| Quantization parameter | `qp` | Read in `src/config.cpp:1809` and has no consumer (only `src/config.h:65`). | No effect | remove |
| Network recovery (FEC) | `fec_percentage` | Read in `src/config.cpp:2253`. FEC percentage (`src/stream.cpp:2600`, `src/rtsp.cpp:2693-2694`). | Active | keep |
| Max video batch size | `video_max_batch_size_kb` | Read in `src/config.cpp:2258`. Size of the send batch (`src/stream.cpp:2949`). | Active | keep |
| PyroWave critical FEC percentage | `pyrowave_critical_fec_percentage` | Read in `src/config.cpp:2257`. Only for PyroWave (`src/stream.cpp:901`, `:2638`). | Not applicable | remove |
| Performance preset | `nvenc_preset` | Read in `src/config.cpp:1820`. NVENC preset (`src/nvenc/nvenc_base.cpp:390`). | Active | keep |
| Intra refresh | `nvenc_intra_refresh` | Read in `src/config.cpp:1827` and nobody uses it. NVENC uses what the client asks for (`client_config.enableIntraRefresh`, `src/nvenc/nvenc_base.cpp:618`, `src/rtsp.cpp:2447`). | No effect | remove |
| Spatial AQ | `nvenc_spatial_aq` | Read in `src/config.cpp:1822`. Turns on `enableAQ` (`src/nvenc/nvenc_base.cpp:499`). | Active | keep |
| Single-frame VBV/HRD percentage increase | `nvenc_vbv_increase` | Read in `src/config.cpp:1821`. Enlarges the VBV (`src/nvenc/nvenc_base.cpp:505-506`). | Active | keep |
| Use realtime priority in HAGS | `nvenc_realtime_hags` | Read in `src/config.cpp:1843`. Sets REALTIME or HIGH GPU priority with HAGS (`src/platform/windows/display_base.cpp:1186`). | Active | keep |
| Prefer lower encoding latency over power savings | `nvenc_latency_over_power` | Read in `src/config.cpp:1845`. Applied in the NVIDIA driver profile (`src/platform/windows/nvprefs/nvprefs_common.cpp:33`). | Active | fix and hide (`enabled`) |
| Present OpenGL/Vulkan on top of DXGI | `nvenc_opengl_vulkan_on_dxgi` | Read in `src/config.cpp:1844`. Also goes into the NVIDIA driver profile (`src/platform/windows/nvprefs/nvprefs_common.cpp:32`). DDA needs it for OpenGL or Vulkan games. | Active | fix and hide (`enabled`) |
| Prefer CAVLC over CABAC in H.264 | `nvenc_h264_cavlc` | Read in `src/config.cpp:1826`. Only applies to H.264 (`src/nvenc/nvenc_base.cpp:604`). | Active | fix and hide (`disabled`) |
| Software preset | `sw_preset` | Read in `src/config.cpp:1814`. Only for x264, x265 and SVT-AV1 (`src/video.cpp:2487`, `:2512`, `:2525`). | Not applicable | remove |
| Software tune | `sw_tune` | Read in `src/config.cpp:1818`. Only for software encoders (`src/video.cpp:2513`, `:2526`). | Not applicable | remove |
| UPnP | `upnp` | Read in `src/config.cpp:2338-2342`. Opens the ports on the router (`src/upnp.cpp:394`). | Active | keep |
| Enable network discovery | `enable_discovery` | Read in `src/config.cpp:2324`. Publishes the host over mDNS so Clue can find it (`src/main.cpp:1124`). | Active | keep |
| Address family | `address_family` | Read in `src/config.cpp:2334`. Chooses between IPv4 and IPv4+IPv6 (`src/nvhttp.cpp:7642`, `src/rtsp.cpp:2938`). | Active | keep |
| Port | `port` | Read in `src/config.cpp:2331`. It is the base port (`src/network.cpp:185`). | Active | keep |
| Bind address | `bind_address` | Read in `src/config.cpp:2335`. It is the IP the host listens on (`src/network.cpp:97`). | Active | keep |
| External IP | `external_ip` | Read in `src/config.cpp:2174` and nobody uses it (only `src/config.h:324`). | No effect | remove |
| Ping timeout | `ping_timeout` | Read in `src/config.cpp:2221`. It is how long the client is waited for at startup (`src/rtsp.cpp:964`, `src/stream.cpp:1226`, `:3725`). | Active | keep |
| Control peer timeout | `control_peer_timeout` | Read in `src/config.cpp:2228`. It is the control channel timeout (`src/stream.cpp:1251`). | Active | keep |
| Enable client pairing | `enable_pairing` | Read in `src/config.cpp:2323`. Blocks new pairings (`src/nvhttp.cpp:4295`). | Active | keep |
| LAN encryption mode | `lan_encryption_mode` | Read in `src/config.cpp:2237`. Encryption on the LAN (`src/network.cpp:138`). | Active | keep |
| WAN encryption mode | `wan_encryption_mode` | Read in `src/config.cpp:2238`. Encryption on the WAN (`src/network.cpp:140`). | Active | keep |
| ClueHost name | `sunshine_name` | Read in `src/config.cpp:2165`. It is the name Clue sees (`src/nvhttp.cpp:1271`, `src/control/control_host_backend.cpp:40`). | Active | keep |
| Environment variable compatibility mode | `envvar_compatibility_mode` | Read in `src/config.cpp:2325`. Defines the format of `SUNSHINE_CLIENT_FPS` for app commands (`src/process.cpp:1826`). | Active | keep |
| Log level | `min_log_level` | Read in `src/config.cpp:2370-2393`. It is the log level (`src/main.cpp:411`, `:435-436`). | Active | keep |
| Enable realtime stats | `realtime_stats_enabled` | Read in `src/config.cpp:2452`. Samples CPU and GPU "for the web UI" (`src/config.h:534`, `src/host_stats.cpp:38-41`). The native app doesn't show it. | Not applicable | remove (doubtful: web UI) |
| Update frequency (ms) | `realtime_stats_poll_interval_ms` | Read in `src/config.cpp:2453`. It is the interval of that sampling (`src/host_stats.cpp:44`, `:51`). | Not applicable | remove (doubtful: web UI) |
| Chart retention | `realtime_stats_history_retention_seconds` | The host deletes it without reading it because it is a web UI preference (`src/config.cpp:2455-2467`). | No effect | remove |
| Max chart points | `realtime_stats_max_history_points` | Same as the previous one (`src/config.cpp:2459`). | No effect | remove |
| Pause when tab hidden | `realtime_stats_pause_when_hidden` | Same as the previous one (`src/config.cpp:2460`). | No effect | remove |
| Show active sessions card | `realtime_stats_show_active_sessions` | Same as the previous one (`src/config.cpp:2461`). | No effect | remove |
| Show host stats card | `realtime_stats_show_host_stats` | Same as the previous one (`src/config.cpp:2462`). | No effect | remove |
| Show history charts card | `realtime_stats_show_host_charts` | Same as the previous one (`src/config.cpp:2463`). | No effect | remove |
| Show session history card | `realtime_stats_show_session_history` | Same as the previous one (`src/config.cpp:2464`). | No effect | remove |
| Persist session history | `session_history_enabled` | Read in `src/config.cpp:2180`. Saves sessions in a database (`src/session_history.cpp:36`) that only the web UI reads (`src/confighttp.cpp`). | Not applicable | remove (doubtful: web UI) |
| Session history retention (days) | `session_history_ttl_days` | Read in `src/config.cpp:2437`. Same as the previous one (`src/session_history.cpp:37`). | Not applicable | remove (doubtful: web UI) |
| Session history DB size limit (MiB) | `session_history_db_size_limit_mb` | Read in `src/config.cpp:2444`. Same as the previous one (`src/session_history.cpp:39`). | Not applicable | remove (doubtful: web UI) |
| Send hardware metrics to streaming clients | `hardware_metrics` | Read in `src/config.cpp:2450`. Opens `GET /api/hardware-metrics` (`src/nvhttp.cpp:4093`, `docs/hardware-metrics.md`). Clue doesn't query that route: it doesn't appear in `ClueClient`. | Not applicable | remove |
| Client hardware metrics interval | `hardware_metrics_interval` | Read in `src/config.cpp:2451`. Same as the previous one. | Not applicable | remove |

### Enum options that don't apply

- `encoder`: `quicksync`, `amdvce_ffmpeg`, `amdvce_experimental`, `mediafoundation` and `software`. Only `""` (Automatic) and `nvenc` are useful.
- `gamepad`: `usbip_ds5`, because Clue doesn't negotiate PCM haptics. `x360` and `ds4` depend on ViGEm being installed, while the `vhf_*` family uses its own driver.
- `audio_format`: `ac3` and `eac3`, because Clue doesn't accept the Dolby offer.
- `virtual_display_layout`: with the launch modes branch, all values are ignored. Without that branch, `extended_isolated` and `extended_primary_isolated` are variants Clue doesn't offer.
- `virtual_display_mode`: `disabled` only makes sense for regular apps, because Mirror already does it on its own.
- `rtss_frame_limit_type`: on a virtual display with NVIDIA it always ends up as `nvidia reflex`, unless the override is on.
- `sw_preset` and `sw_tune`: none of their options apply.
- `dd_display_helper_engine`: `legacy` and `v2` are debugging options.
- Capture: the `capture` key is not in the app, and that is fine because it stays fixed at `ddx`. What is in the app and is WGC-only is `wgc_direct_encoder_input`.

### Sections that are or become empty

- No group in the current schema is empty.
- If the recommendations are applied, these Advanced groups become empty:
  - "Software encoding"
  - "Encoder selection"
  - "Codec capability"
  - "Pacing integrations"
  - "Remote Monitor"
  - almost all of "History and live diagnostics"
- "RTX HDR" is left with a single setting, which should be moved to Display.
- "Capture method" is left with only `wgc_pacing_smoothing`.
- The "Keyboard repeat" group mixes the Guide keys with key repeat: it should be renamed or split.
- Video is left with 3 settings and Advanced with about 55.

### I recommend removing from the ClueHost app

- **No effect:** `qp`, `ignore_encoder_probe_failure`, `nvenc_intra_refresh`, `external_ip`, `rtx_hdr_force_sdr`, `realtime_stats_history_retention_seconds`, `realtime_stats_max_history_points`, `realtime_stats_pause_when_hidden`, `realtime_stats_show_active_sessions`, `realtime_stats_show_host_stats`, `realtime_stats_show_host_charts` and `realtime_stats_show_session_history`.
- **Fixed:** `wgc_direct_encoder_input`.
- **Software, PyroWave or Dolby:** `sw_preset`, `sw_tune`, `min_threads`, `pyrowave_critical_fec_percentage`, `audio_format` and `high_quality_audio`. `pyrowave` should be fixed at `disabled` and hidden.
- **Features Clue doesn't use:** `dualsense_haptics_gain`, `hardware_metrics` and `hardware_metrics_interval`.
- **Displays:** `dd_wa_dummy_plug_hdr10`, `dd_activate_virtual_display` and `fallback_mode`.
- **Integrations not exposed:** `lossless_scaling_legacy_auto_detect`, `rtx_hdr`, `rtx_hdr_sdr_brightness`, `rtx_hdr_middle_gray`, `rtx_hdr_contrast` and `rtx_hdr_saturation`, unless RTX HDR is added as a per-app setting.
- **Fix and hide:** `encoder` (Automatic) and `rtss_frame_limit_type`.
- **When the launch modes branch lands:** `virtual_display_layout`.
- **Separate fix, not a removal:** fix the default of `dd_paused_virtual_display_timeout_secs` in the schema from 7200 to 600 and rename it, rename `wgc_pacing_smoothing`, and move and rename `rtx_hdr_peak_brightness`.

### Open questions

- `dd_configuration_option`: in Mirror, do you want the host to be able to activate the monitor, make it primary or leave it as the only one, or always `verify_only` ("as is")?
- `dd_resolution_option`, `dd_refresh_rate_option` and `dd_hdr_option`: should Mirror force "keep the current resolution, refresh rate and HDR" instead of following the client?
- `virtual_display_mode`: do regular apps ever need to go to the physical display? If not, fix `per_client` and hide it.
- `virtual_display_max_clients` and the five `remote_monitor_*`: is the Remote Monitor system app kept now that Second screen exists?
- `enable_input_only_mode`: is Remote Input (input without video) used from Clue?
- `dd_virtual_display_permanent_count`: is it necessary to have fixed virtual displays even when there is no stream?
- `key_repeat_delay`, `key_repeat_frequency` and `always_send_scancodes`: does VHF always come installed with ClueHost? If so, these settings only matter in the SendInput fallback.
- `limit_framerate`: does Clue ever send different fps in `/launch` and in `maxFPS` (`Game.java:553-554`)? If it never happens, it can be removed.
- `rtss_allow_virtual_display_override` and `rtss_frame_limit_type`: do you want to be able to leave Reflex on virtual displays? If not, fix both and hide them.
- `realtime_stats_enabled`, `realtime_stats_poll_interval_ms` and the three `session_history_*`: is the web UI still a supported surface of ClueHost? If not, remove them and turn off the history.
- `legacy_ordering`: in Clue, do you want the host's order or alphabetical? If the host's, it should be fixed at `enabled`.
- `usbip_ds5` option of `gamepad`: will Clue negotiate PCM haptics at some point? If not, remove the option.
