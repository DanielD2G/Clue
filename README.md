<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/logo-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/readme/logo-light.svg">
  <img src="docs/readme/logo-light.svg" alt="Clue logo" width="120" height="120">
</picture>

<h1>Clue</h1>

<p><strong>Low-latency game streaming from your PC to an Android tablet.</strong></p>

<p>
  <a href="https://github.com/DanielD2G/Clue/releases/latest"><img src="https://img.shields.io/github/v/release/DanielD2G/Clue?style=flat-square&color=1A9FFF&label=version" alt="Latest release"></a>
  <a href="https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/DanielD2G/Clue/build-apk.yml?branch=main&style=flat-square&label=build" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Android-5.0%2B-3DDC97?style=flat-square&logo=android&logoColor=white" alt="Android 5.0+">
  <a href="ClueClient/LICENSE.txt"><img src="https://img.shields.io/badge/license-GPL--3.0-blue?style=flat-square" alt="License: GPL-3.0"></a>
  <a href="https://github.com/DanielD2G/ClueHost"><img src="https://img.shields.io/badge/host-ClueHost-0F1720?style=flat-square" alt="Host: ClueHost"></a>
</p>

<p>
  <a href="https://danield2g.github.io/Clue/">Website</a> ·
  <a href="#install-and-pair">Install</a> ·
  <a href="docs/setup.md">Setup guide</a> ·
  <a href="#measured-latency">Latency</a> ·
  <a href="#documentation">Docs</a> ·
  <a href="https://github.com/DanielD2G/ClueHost">ClueHost</a>
</p>

<img src="docs/readme/screenshots/library.jpg" alt="Clue's Library on a tablet: the ClueHost launch modes Desktop, Xbox mode, Second screen and Mirror above a carousel of apps" width="100%">

</div>

<br>

> [!IMPORTANT]
> **This is the `nightjar-base` branch.** Here `ClueClient/` is not the moonlight-android based Clue described below: it is the Clue app rebuilt on [Nightjar](https://github.com/RamazanKara/nightjar) 7.8.1, the Rust-engine client of the [Rubylight](https://github.com/RamazanKara/Rubylight) host, renamed and recoloured as Clue (`com.clue.nightjar`) and installable beside Clue and Nightjar. Most of the features below are not ported yet. [`docs/nightjar-base.md`](docs/nightjar-base.md) describes the base, how to build it, how to merge upstream releases, and what is still missing compared with `main`. Licence and credits: [`NOTICE`](NOTICE).

Clue is an Android client for streaming games and your desktop from a Windows PC. It is a fork of [moonlight-android](https://github.com/moonlight-stream/moonlight-android) 12.2, rebuilt around one goal: the smoothest picture and the fastest response a tablet can give. No optimization ships without a measurement against the baseline.

> [!TIP]
> **Clue streams from [ClueHost](https://github.com/DanielD2G/ClueHost)**, its companion host for Windows (a fork of Vibepollo, Apollo and Sunshine). Clue is built and tested only against ClueHost, and the two evolve together: features such as the launch modes need both. Set up ClueHost first.

## Highlights

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/presenter.svg" width="44" height="44" alt=""><br>
      <strong>Frames land on the next vsync</strong><br>
      Clue's own presenter (“Clue adaptive” pacing) releases each frame as soon as it is decoded, timed against the panel's vsync: about 4&nbsp;ms less from decoder to screen than Moonlight's Balanced pacer.
    </td>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/cadence.svg" width="44" height="44" alt=""><br>
      <strong>Clean cadence</strong><br>
      A frame that is ready keeps its vsync, with a measured safety margin. On the Legion Tab at 165&nbsp;Hz, 99.8% of frames land one vsync apart, with about 7× fewer irregular frames than before.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/input.svg" width="44" height="44" alt=""><br>
      <strong>Input goes first</strong><br>
      Controller, touch, mouse and keyboard leave the moment they happen: 0.34&nbsp;ms from controller event to packet on the air (p50). Controller state is sent with redundancy, so one lost packet does not wait for a resend.
    </td>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/speed.svg" width="44" height="44" alt=""><br>
      <strong>Up to 165&nbsp;fps and 300&nbsp;Mbps</strong><br>
      The frame rate defaults to your panel's top refresh rate and the resolution to its native one. HEVC by default, with hardware AV1 where the tablet has it.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/launcher.svg" width="44" height="44" alt=""><br>
      <strong>Console-style Library</strong><br>
      Big tiles, full controller navigation and ClueHost's launch modes (Desktop, Xbox mode, Second screen, Mirror) one press away. Wake or sleep the PC from the top bar.
    </td>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/menu.svg" width="44" height="44" alt=""><br>
      <strong>Quick Menu over the stream</strong><br>
      A side sheet with the soft keyboard, special keys, on-screen controls, mouse mode and clipboard sync. Open it with Back, a five-finger tap, or Start tap-then-hold.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/audio.svg" width="44" height="44" alt=""><br>
      <strong>Low-latency audio</strong><br>
      Native AAudio output fed from a lock-free ring with gradual drift control, in place of Android's blocking AudioTrack.
    </td>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/trace.svg" width="44" height="44" alt=""><br>
      <strong>Measured, not guessed</strong><br>
      A live frame meter with p50/p99 latency per stage, and per-frame traces from network to screen that you can export and analyse.
    </td>
  </tr>
</table>

## How it works

<picture>
  <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="docs/readme/how-it-works-narrow-dark.svg">
  <source media="(max-width: 600px)" srcset="docs/readme/how-it-works-narrow-light.svg">
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/how-it-works-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/readme/how-it-works-light.svg">
  <img src="docs/readme/how-it-works-light.svg" alt="ClueHost on a Windows PC captures the screen, encodes it on the GPU and streams it over UDP. Clue on the tablet reassembles the frames, decodes them in hardware and presents them on the vsync. Controller, touch and key input travel back to the PC." width="100%">
</picture>

ClueHost captures a virtual screen (or your monitor), encodes it with the GPU's hardware encoder and streams video and audio to the tablet over your local network. Clue decodes in hardware with the decoder's low-latency settings (including Qualcomm's vendor keys) and hands every frame to Android at the moment it can make the next refresh. Your input travels the other way on its own channel and leaves the moment it happens.

## Install and pair

1. **Install [ClueHost](https://github.com/DanielD2G/ClueHost#readme)** on your Windows PC.
2. **Install Clue** on the tablet. Download `clue-<version>-standard.apk` from the [latest release](https://github.com/DanielD2G/Clue/releases/latest) on the tablet and open it (allow installs from your browser or file manager when Android asks), or from a PC run `adb install -r clue-<version>-standard.apk`. Take the `game` APK instead only if your tablet's game mode needs Clue declared as a game (for example Xiaomi Game Turbo). Both install over each other and over earlier releases without losing pairing or settings; each release lists their SHA-256. Builds of every push to `main` are the `clue-apks` artifact of the [Build APK workflow](https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml).
3. **Pair.** Open Clue and pick **ClueHost** in the host picker at the top right. Clue shows a 4-digit PIN: type it on the **Pair** page of the ClueHost desktop app (`cluehost-app.exe`) with a name for the tablet, and press <kbd>Enter</kbd>.
4. **Play.** Choose a launch mode or an app in the Library.

The [setup guide](docs/setup.md) walks through each step, the launch modes and the in-stream controls.

## Screenshots

<table>
  <tr>
    <td width="50%"><img src="docs/readme/screenshots/options.jpg" alt="An app's options opening below its tile in the Library: Hide App, View Details, Create Shortcut"></td>
    <td width="50%"><img src="docs/readme/screenshots/settings.jpg" alt="Clue's settings: pill tabs for Video and Audio, Controller, Input, Host, Interface, Advanced and Clue, with grouped cards for resolution, frame rate, bitrate and frame pacing"></td>
  </tr>
  <tr>
    <td align="center"><sub>App options open from the tile, controller-first</sub></td>
    <td align="center"><sub>Settings, with defaults tuned for the reference tablets</sub></td>
  </tr>
</table>

<sub>Captured on a Lenovo Legion Tab (TB323FU) at 3040×1904.</sub>

## Measured latency

Numbers from Clue's own instrumentation and from Android's SurfaceFlinger frame timeline, each under the conditions listed. Runs use synthetic full-screen content, and cadence runs last at least 120&nbsp;s so the clock beat between host and panel is averaged out.

| What | Result | Tablet and conditions |
|---|---|---|
| Controller event → packet on the air | **0.34&nbsp;ms** p50 · 0.75&nbsp;ms p99 | POCO Pad, 120&nbsp;fps stream from Vibepollo 2.0.1 ([2026-10-19](ClueClient/docs/measurements/2026-10-19-h3-input-baseline.md)) |
| Button → photon (sum of stage p50s) | **~53&nbsp;ms** | POCO Pad, same run: host and network ~22&nbsp;ms, decode ~10.5&nbsp;ms, queue to screen ~20&nbsp;ms |
| Decoder output → screen, Clue presenter vs Moonlight's Balanced | **~4.1&nbsp;ms faster** p50, cadence unchanged (99.4% vs 99.7%) | POCO Pad, 2560×1600 at 120&nbsp;fps, 80&nbsp;Mbps HEVC ([2026-10-19](ClueClient/docs/measurements/2026-10-19-h2-presenter.md)) |
| Frame fully received → on screen | **17.4–17.8&nbsp;ms** p50 at 165&nbsp;Hz (20.3–20.8&nbsp;ms at 120&nbsp;Hz) | Legion Tab TB323FU, HEVC 150&nbsp;Mbps, RTX&nbsp;5080 NVENC P1 ([2026-11-08](ClueClient/docs/measurements/2026-11-08-tb323fu-165hz.md)) |
| Frames one vsync apart | **99.8%**, irregular intervals 0.17% (1.2% before) | Legion Tab at 165&nbsp;Hz, HEVC 150&nbsp;Mbps, three alternating runs per variant ([2026-11-13](ClueClient/docs/measurements/2026-11-13-presenter-keep-if-ready.md)) |
| Hardware decode | **2.9&nbsp;ms** p50 (Legion Tab) · ~12&nbsp;ms p50 (POCO Pad) | HEVC 80&nbsp;Mbps ([Legion](ClueClient/docs/measurements/2026-11-08-tb323fu-av1-bitrate.md), [POCO Pad](ClueClient/docs/measurements/2026-10-19-baseline-clue-0.1.md)) |

Where the rest goes: on the Legion Tab, Android's compositor takes a fixed 10.5&nbsp;ms from wake-up to display, and up to half a refresh is lost to the beat between the host's capture and the panel's vsync ([2026-12-02](ClueClient/docs/measurements/2026-12-02-tb323fu-queue-present.md)). The measurement notes are in [`ClueClient/docs/measurements/`](ClueClient/docs/measurements/README.md) together with the protocol and tools.

## Build from source

On this branch: JDK 21, the Android SDK with build-tools 37 and NDK r29, and rustup (the toolchain in `rust-toolchain.toml` and its four Android targets install on first use).

```bash
git clone --branch nightjar-base https://github.com/DanielD2G/Clue.git
cd Clue/ClueClient
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew :app:assembleDebug
```

The APK lands in `ClueClient/app/build/outputs/apk/debug/app-debug.apk`. On Windows, read [the build notes in `docs/nightjar-base.md`](docs/nightjar-base.md#build) first.

## Documentation

| | |
|---|---|
| [Setup guide](docs/setup.md) | Install, pair with ClueHost, launch modes, in-stream controls and settings |
| [Troubleshooting](docs/troubleshooting.md) | Discovery, pairing, firewall ports, stutter, refresh-rate caps, bug reports |
| [Privacy policy](docs/privacy.md) | What Clue keeps on the device and what it sends over the network |
| [Measurements](ClueClient/docs/measurements/README.md) | Latency and cadence protocol, tools and every recorded run |
| [Fork rules](ClueClient/AGENTS.md) | The principles every change follows |

## Credits

Clue stands on the work of others:

- **[Nightjar](https://github.com/RamazanKara/nightjar)** and **[Rubylight](https://github.com/RamazanKara/Rubylight)** by Ramazan Kara and contributors: on this branch, `ClueClient/` is Nightjar 7.8.1 with its full history. Nightjar's own credits are in [`ClueClient/README.md`](ClueClient/README.md#license-and-credits) and [`ClueClient/docs/index.md`](ClueClient/docs/index.md#license-and-credits); see also [`NOTICE`](NOTICE).
- **[Moonlight](https://github.com/moonlight-stream/moonlight-android)** by Cameron Gutman and contributors: Clue is a fork of moonlight-android 12.2, and streams through [moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c).
- **[Artemis](https://github.com/ClassicOldSong/moonlight-android)** by ClassicOldSong: the in-stream game menu and the touchscreen modes, and Apollo's protocol extensions.
- **[DroidDeck](https://github.com/Droid-Deck/DroidDeck)**: the look and feel of the app. The Graphite palette, the motion, the settings cards, the frame meter and the in-stream menu follow its design.
- **[ClueHost](https://github.com/DanielD2G/ClueHost)** and the hosts it builds on: [Vibepollo](https://github.com/Nonary/Vibepollo), [Apollo](https://github.com/ClassicOldSong/Apollo) and [Sunshine](https://github.com/LizardByte/Sunshine).

## License

Clue is free software under the [GNU General Public License v3.0](ClueClient/LICENSE.txt), the same license as Moonlight. Clue is not affiliated with the Moonlight project or NVIDIA.
