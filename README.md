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
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC97?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <a href="ClueClient/LICENSE.txt"><img src="https://img.shields.io/badge/license-GPL--3.0-blue?style=flat-square" alt="License: GPL-3.0"></a>
  <a href="https://github.com/RamazanKara/Rubylight"><img src="https://img.shields.io/badge/hosts-Rubylight%20%7C%20ClueHost-0F1720?style=flat-square" alt="Hosts: Rubylight and ClueHost"></a>
</p>

<p>
  <a href="https://danield2g.github.io/Clue/">Website</a> ·
  <a href="#install-and-pair">Install</a> ·
  <a href="docs/setup.md">Setup guide</a> ·
  <a href="#front-buffer-rendering">Front buffer</a> ·
  <a href="#measured-latency">Latency</a> ·
  <a href="#documentation">Docs</a> ·
  <a href="https://github.com/RamazanKara/Rubylight">Rubylight</a> ·
  <a href="https://github.com/DanielD2G/ClueHost">ClueHost</a>
</p>

<img src="docs/readme/screenshots/library.jpg" alt="Clue's Library on a tablet: the ClueHost launch modes Desktop, Xbox mode, Second screen and Mirror above a carousel of apps" width="100%">

</div>

<br>

Clue streams games and your desktop from a Windows PC to Android. It's a fork of [Moonlight for Android](https://github.com/moonlight-stream/moonlight-android) 12.2. On supported devices, **Clue bypasses SurfaceFlinger's per-frame video queue** by drawing directly into the buffer the display is already reading.

> [!TIP]
> **Clue streams from [Rubylight](https://github.com/RamazanKara/Rubylight) or [ClueHost](https://github.com/DanielD2G/ClueHost)**, two hosts for Windows. Rubylight is the main host. ClueHost is Clue's own fork of Vibepollo, Apollo and Sunshine. Clue turns on each host's protocol extensions only when the host advertises them, so both work with the same app. Set up a host first.

## Highlights

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/presenter.svg" width="44" height="44" alt=""><br>
      <strong>Front-buffer rendering</strong><br>
      Clue automatically uses a <a href="#front-buffer-rendering">shared front buffer</a> for full-screen 8-bit SDR streams on compatible devices running Android 13 or later. No setup required.
    </td>
    <td width="50%" valign="top">
      <img src="docs/readme/icons/cadence.svg" width="44" height="44" alt=""><br>
      <strong>Frame pacing on other streams</strong><br>
      When the front buffer is unavailable, Clue uses your selected pacing mode. In a test on the Legion Tab at 165&nbsp;Hz, Clue's vsync presenter delivered 99.8% of frames one refresh apart.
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
      Big tiles, full controller navigation and the launch modes (Desktop, Xbox mode, Second screen, Mirror) one press away. Wake the PC from the top bar, or put it to sleep on ClueHost.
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
      <strong>Frame timing</strong><br>
      Check network and decoder timing in the live frame meter. Export per-frame traces to see when Clue submits each draw to the GPU.
    </td>
  </tr>
</table>

## How it works

<picture>
  <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="docs/readme/how-it-works-narrow-dark.svg">
  <source media="(max-width: 600px)" srcset="docs/readme/how-it-works-narrow-light.svg">
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/how-it-works-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/readme/how-it-works-light.svg">
  <img src="docs/readme/how-it-works-light.svg" alt="The host captures the PC screen, encodes it on the GPU and streams it over UDP. Clue reassembles, decodes and displays the video on the tablet. Controller, touch and keyboard input travel back to the PC." width="100%">
</picture>

The host captures a virtual screen or your monitor, encodes it on the GPU and streams video and audio over your local network. Clue uses the tablet's hardware decoder with low-latency settings, including Qualcomm's vendor keys. Your input travels back to the PC immediately on its own channel.

### Front-buffer rendering

SurfaceFlinger, Android's compositor, normally picks up a new video buffer for each frame. With front-buffer rendering, Clue attaches one buffer to the video layer at startup. The GPU updates that buffer in place, so each decoded frame can reach the display without waiting in SurfaceFlinger's queue.

On compatible devices running **Android 13 or later**, Clue automatically enables front-buffer rendering for **full-screen 8-bit SDR streams** with any pacing preset. For HDR, 10-bit video, split screen, picture-in-picture or incompatible hardware, Clue falls back to standard video output with your selected pacing mode.

The display can read the buffer while the GPU is updating it, so you may see tearing. If the GPU is busy, Clue can skip a frame to keep the queue from growing.

## Install and pair

1. **Install a host** on your Windows PC: [Rubylight](https://github.com/RamazanKara/Rubylight/releases) from its installer, or [ClueHost](https://github.com/DanielD2G/ClueHost#readme) from source.
2. **Install Clue** on the tablet. Download `clue-<version>-standard.apk` from the [latest release](https://github.com/DanielD2G/Clue/releases/latest) on the tablet and open it (allow installs from your browser or file manager when Android asks), or from a PC run `adb install -r clue-<version>-standard.apk`. Take the `game` APK instead only if your tablet's game mode needs Clue declared as a game (for example Xiaomi Game Turbo). Both install over each other and over earlier releases without losing pairing or settings; each release lists their SHA-256. Builds of every push to `main` are the `clue-apks` artifact of the [Build APK workflow](https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml).
3. **Pair.** Open Clue and pick your PC in the host picker at the top right. Clue shows a 4-digit PIN. On Rubylight, type it on the **Devices** page of the console at https://localhost:47990. On ClueHost, type it on the **Pair** page of the desktop app (`cluehost-app.exe`) with a name for the tablet, and press <kbd>Enter</kbd>.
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

### Front buffer

On 13 December 2026, a Lenovo Legion Tab at 165&nbsp;Hz streamed 3040×1904 HEVC SDR gameplay. Over 139.5 seconds, Clue submitted **one video buffer** to the display layer and made **zero buffer swaps**. It skipped 388 of 20,768 decoder outputs while the GPU was busy.

Over a 120-second window, Clue measured a median of **0.63&nbsp;ms from decoder output to GPU submission**. The GPU still has to finish drawing and the panel has to display the pixels. With a shared buffer, Android provides no per-frame presentation timestamp, so the in-app latency total omits that final step. [See the measurements and test method](ClueClient/docs/measurements/front-buffer.md).

### Standard video output

These earlier tests used Clue's instrumentation and Android's SurfaceFlinger frame timeline with synthetic full-screen content. Cadence runs lasted at least 120&nbsp;s to average out the difference between the host and panel clocks.

| What | Result | Tablet and conditions |
|---|---|---|
| Controller event to packet on the air | **0.34&nbsp;ms** p50 · 0.75&nbsp;ms p99 | POCO Pad, 120&nbsp;fps stream from Vibepollo 2.0.1, measured on 19 October 2026 |
| Button to photon, sum of stage p50s | **~53&nbsp;ms** | POCO Pad, same run: host and network ~22&nbsp;ms, decode ~10.5&nbsp;ms, queue to screen ~20&nbsp;ms |
| Decoder output to screen, Clue presenter vs Moonlight's Balanced | **~4.1&nbsp;ms faster** p50, cadence unchanged (99.4% vs 99.7%) | POCO Pad, 2560×1600 at 120&nbsp;fps, 80&nbsp;Mbps HEVC, measured on 19 October 2026 |
| Frame fully received to on screen | **17.4 to 17.8&nbsp;ms** p50 at 165&nbsp;Hz (20.3 to 20.8&nbsp;ms at 120&nbsp;Hz) | Legion Tab TB323FU, HEVC 150&nbsp;Mbps, RTX&nbsp;5080 NVENC P1, measured on 8 November 2026 |
| Frames one vsync apart | **99.8%**, irregular intervals 0.17% (1.2% before) | Legion Tab at 165&nbsp;Hz, HEVC 150&nbsp;Mbps, three alternating runs per variant, measured on 13 November 2026 |
| Hardware decode | **2.9&nbsp;ms** p50 (Legion Tab) · ~12&nbsp;ms p50 (POCO Pad) | HEVC 80&nbsp;Mbps, measured on 8 November 2026 on the Legion Tab and on 19 October 2026 on the POCO Pad |

On 2 December 2026, the Legion Tab's compositor took 10.5&nbsp;ms from wake-up to display with standard video output. The timing difference between host capture and panel refresh added up to half a refresh interval. [Measurement protocol and tools](ClueClient/docs/measurements/README.md)

## Build from source

You need JDK 21 and the Android SDK with build-tools 37 and NDK r29.

```bash
git clone --recursive https://github.com/DanielD2G/Clue.git
cd Clue/ClueClient
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew :app:assembleDebug
```

The APK lands in `ClueClient/app/build/outputs/apk/debug/`. Run the JVM tests with `./gradlew :app:testDebugUnitTest`. [`ClueClient/docs/BUILD.md`](ClueClient/docs/BUILD.md) covers a Windows build machine, release signing and the `game` variant.

## Documentation

| | |
|---|---|
| [Setup guide](docs/setup.md) | Install, pair with Rubylight or ClueHost, launch modes, in-stream controls and settings |
| [Troubleshooting](docs/troubleshooting.md) | Discovery, pairing, firewall ports, stutter, refresh-rate caps, bug reports |
| [Privacy policy](docs/privacy.md) | What Clue keeps on the device and what it sends over the network |
| [Measurements](ClueClient/docs/measurements/README.md) | Latency and cadence protocol and tools |
| [Architecture](docs/architecture.md) | Packages and what each does, the stream path, how host extensions are gated |
| [Fork rules](ClueClient/AGENTS.md) | The principles every change follows |

## Credits

Clue stands on the work of others:

- **[Moonlight](https://github.com/moonlight-stream/moonlight-android)** by Cameron Gutman and contributors: Clue is a fork of moonlight-android 12.2, and streams through [moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c).
- **[Artemis](https://github.com/ClassicOldSong/moonlight-android)** by ClassicOldSong: the in-stream game menu and the touchscreen modes, and Apollo's protocol extensions.
- **[DroidDeck](https://github.com/Droid-Deck/DroidDeck)**: the look and feel of the app. The Graphite palette, the motion, the settings cards, the frame meter and the in-stream menu follow its design.
- **[Rubylight and Nightjar](https://github.com/RamazanKara/Rubylight)** by RamazanKara: Clue speaks Rubylight's control messages, and its phase lock and FEC report code is translated from Nightjar ([`NOTICE`](ClueClient/NOTICE)).
- **[ClueHost](https://github.com/DanielD2G/ClueHost)** and the hosts it builds on: [Vibepollo](https://github.com/Nonary/Vibepollo), [Apollo](https://github.com/ClassicOldSong/Apollo) and [Sunshine](https://github.com/LizardByte/Sunshine).

## License

Clue is free software under the [GNU General Public License v3.0](ClueClient/LICENSE.txt), the same license as Moonlight. Clue is not affiliated with the Moonlight project or NVIDIA.
