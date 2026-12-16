# Setting up Clue

Clue is the Android half of a pair. It streams from a Windows PC that runs one of two hosts:

- **[Rubylight](https://github.com/RamazanKara/Rubylight)**, the main host. It is a free host for Windows with an installer.
- **[ClueHost](https://github.com/DanielD2G/ClueHost)**, Clue's own fork of Vibepollo. It is built from source.

This guide takes you from nothing to your first stream.

- [What you need](#what-you-need)
- [1. Install a host on your PC](#1-install-a-host-on-your-pc)
- [2. Install Clue on your tablet](#2-install-clue-on-your-tablet)
- [3. Pair the tablet with your PC](#3-pair-the-tablet-with-your-pc)
- [4. Start streaming](#4-start-streaming)
- [While you stream](#while-you-stream)
- [Settings worth knowing](#settings-worth-knowing)

## What you need

| | |
|---|---|
| PC | Windows with Rubylight or ClueHost, and a GPU with a hardware video encoder. |
| Tablet | Android 8.0 or newer with a hardware HEVC decoder. Clue is tuned on a Xiaomi POCO Pad and a Lenovo Legion Tab (TB323FU); other devices get safe defaults. |
| Network | Both on the same local network. Plug the PC in with a cable if you can, and put the tablet on 5 GHz Wi-Fi. |

Clue may find other Moonlight-compatible hosts on your network. They are not tested.

## 1. Install a host on your PC

**Rubylight.** Download the installer from the [Rubylight releases](https://github.com/RamazanKara/Rubylight/releases) and run it. It sets up the Windows service and the virtual display and gamepad drivers. You manage Rubylight from its console at **https://localhost:47990**, where you create the console account on first use. Rubylight's own [getting started guide](https://github.com/RamazanKara/Rubylight/blob/main/docs/getting-started.md) covers the details.

**ClueHost.** Follow [Install and pair with Clue](https://github.com/DanielD2G/ClueHost#install-and-pair-with-clue) in the ClueHost README. ClueHost is built from source, and `tools/clue/install.sh` installs it to `C:\ClueHost` next to an existing Vibepollo install, whose drivers it reuses. It listens on base port 57989, so Vibepollo keeps 47989. Its setup script adds the Windows firewall rule for Private networks only. You manage ClueHost from its desktop app, `C:\ClueHost\cluehost-app.exe`. Vibepollo's web UI is still served at https://localhost:57990 for anything the app does not cover.

## 2. Install Clue on your tablet

Pick one:

- **From GitHub Releases.** Each version on the [Releases page](https://github.com/DanielD2G/Clue/releases) has two APKs.
- **From the latest build.** Every push to `main` builds both APKs. Open the latest successful [Build APK run](https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml) and download the `clue-apks` artifact. GitHub asks you to sign in for it.
- **Build it yourself.** See [Build from source](../README.md#build-from-source).

The two APKs have the same app id, so either installs over the other and keeps your pairing:

| APK | When to use it |
|---|---|
| `clue-<version>-standard.apk` | The default. Clue is not declared as a game, so Lenovo's game mode does not cap it at 120 Hz. |
| `clue-<version>-game.apk` | Declares Clue as a game, for OEM game modes such as Xiaomi Game Turbo. |

Android asks you to allow installing apps from your browser or file manager. On Xiaomi and POCO devices, installing over USB also needs the developer option **Install via USB**.

## 3. Pair the tablet with your PC

1. Open Clue. The Library opens, with the host picker in the top-right corner.
2. Tap the picker, or press **A** on a controller. PCs running a host on your network show up on their own. If yours does not, choose **Add PC** and type the PC's local IP address.
3. Select your PC. Clue shows a 4-digit PIN.
4. Type the PIN on the PC:
   - **Rubylight:** on the **Devices** page of the console at https://localhost:47990.
   - **ClueHost:** on the **Pair** page of the ClueHost desktop app, with a name for the tablet, then press <kbd>Enter</kbd>. Without the desktop app, the web UI does the same at https://localhost:57990/pair.
5. Clue opens the PC's Library. You pair once; next time the PC is already there.

If pairing fails, see [Troubleshooting](troubleshooting.md#pairing-fails).

## 4. Start streaming

The top of the Library holds the **launch modes**. Below them is the carousel of apps and games the host publishes.

| Mode | What you get |
|---|---|
| Desktop | One virtual screen that replaces your PC's monitor while you stream. |
| Xbox mode | The Desktop screen with Windows in its Xbox mode. Shown only when the PC's Windows has it. |
| Second screen | Adds a virtual screen and leaves your monitor on. |
| Mirror | Streams your PC's monitor as it is. |

ClueHost publishes the four modes itself. Rubylight shows them when its app list has entries with the ids Clue looks for; the [architecture page](architecture.md#host-protocol-extensions-and-how-they-are-gated) lists them. Apps from the carousel always replace the monitor, like Desktop.

Press **Y**, or the **Options** tab under an app, for its options: hide it, view its details, or create a home-screen shortcut.

From the top bar, Clue wakes a sleeping PC with one tap, if the PC allows Wake-on-LAN. On ClueHost you can also put the PC to sleep from there.

## While you stream

Open the **Quick Menu** in any of these ways:

- the Android Back gesture or button;
- a five-finger tap on the screen;
- on a controller, tap Start, then press and hold Start. This is the default shortcut; change it in Settings, under Controller, Shortcuts.

The Quick Menu slides in from the right. It holds the soft keyboard and special keys (Esc, Alt+F4, Win+G and others), on-screen controls, mouse mode, clipboard upload and fetch, the performance overlay, and Disconnect.

A three-finger tap shows the on-screen keyboard.

The **frame meter** in the corner shows live stream statistics, including network and decode time. With front-buffer rendering, Android provides no display timestamp for individual frames. The latency total therefore leaves out the final display time. Turn the meter off in Settings, under Advanced, with **Show performance stats while streaming**, or for one session from the Quick Menu.

## Settings worth knowing

Clue's defaults are set for its reference tablets, so most people never change anything.

- **Video frame rate** defaults to your panel's top refresh rate: 120 on the POCO Pad, and 165 on the Legion Tab when Lenovo allows it (see [Troubleshooting](troubleshooting.md#the-panel-stays-at-120-hz-or-drops-to-60-hz)).
- **Video bitrate** defaults to 80 Mbps and goes up to 300 Mbps. Higher values add network queueing with no visible gain on most content.
- **Video output** is automatic. On compatible devices running Android 13 or later, full-screen 8-bit SDR streams use [front-buffer rendering](../README.md#front-buffer-rendering) to bypass SurfaceFlinger's per-frame video queue. Other streams use standard video output.
- **Change codec settings** stays on **Automatic** (HEVC). **Prefer AV1** uses the hardware AV1 decoder where there is one; on the Legion Tab it decodes about 0.5 ms slower.
- The **performance traces** switch, in Settings under Clue, records the timing of every frame and input on the tablet. The [privacy policy](privacy.md) says what is stored.
