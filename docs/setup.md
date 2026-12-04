# Setting up Clue with ClueHost

Clue is the Android half of a pair: it streams from **[ClueHost](https://github.com/DanielD2G/ClueHost)**, a Windows host built from Vibepollo. This guide takes you from nothing to your first stream.

- [What you need](#what-you-need)
- [1. Install ClueHost on your PC](#1-install-cluehost-on-your-pc)
- [2. Install Clue on your tablet](#2-install-clue-on-your-tablet)
- [3. Pair the tablet with your PC](#3-pair-the-tablet-with-your-pc)
- [4. Start streaming](#4-start-streaming)
- [While you stream](#while-you-stream)
- [Settings worth knowing](#settings-worth-knowing)

## What you need

| | |
|---|---|
| **PC** | A Windows PC with ClueHost installed and a GPU with a hardware video encoder. |
| **Tablet** | Android 5.0 or newer with a hardware HEVC decoder. Clue is tuned on a Xiaomi POCO Pad and a Lenovo Legion Tab (TB323FU); other devices get safe defaults. |
| **Network** | Both on the same local network. Plug the PC in with a cable if you can and put the tablet on 5 GHz Wi-Fi (Wi-Fi 6 is ideal). |

Clue only targets ClueHost. It may still find other Moonlight-compatible hosts on your network, but they are not supported.

## 1. Install ClueHost on your PC

Follow [Install and pair with Clue](https://github.com/DanielD2G/ClueHost#install-and-pair-with-clue) in the ClueHost README. There is no installer yet: ClueHost is built from source and `tools/clue/install.sh` installs it to `C:\ClueHost`, next to an existing Vibepollo (Apollo) install whose drivers it reuses. It listens on base port **57989**, so Vibepollo keeps 47989. Its setup script also adds the Windows firewall rule, for **Private** networks only.

You manage ClueHost from its desktop app, `C:\ClueHost\cluehost-app.exe`. Vibepollo's web UI is still served at **https://localhost:57990** for anything the app does not cover; the browser warns about its self-signed certificate the first time.

## 2. Install Clue on your tablet

Pick one:

- **From GitHub Releases.** Tagged versions attach two APKs on the [Releases page](https://github.com/DanielD2G/Clue/releases). No version has been tagged yet.
- **From the latest build.** Every push to `main` builds both APKs. Open the latest successful [Build APK run](https://github.com/DanielD2G/Clue/actions/workflows/build-apk.yml) and download the `clue-apks` artifact (you need to be signed in to GitHub).
- **Build it yourself.** See [Build from source](../README.md#build-from-source).

There are two variants with the same app id, so either installs over the other without losing your pairing:

| APK | When to use it |
|---|---|
| `clue-<version>-standard.apk` | The default. Not declared as a game, so Lenovo's game mode does not cap it at 120 Hz. |
| `clue-<version>-game.apk` | Declares the app as a game, for OEM game modes such as Xiaomi Game Turbo. |

Android asks you to allow installing apps from your browser or file manager. On Xiaomi/POCO devices installing over USB also needs **Developer options → Install via USB**.

## 3. Pair the tablet with your PC

1. Open Clue. The **Library** opens, with the host picker in the top-right corner.
2. Tap the picker (or press **A** on a controller). PCs running ClueHost on your network show up on their own.
   - If yours does not, choose **Add PC** and type the PC's local IP address.
3. Select your PC. Clue shows a 4-digit PIN.
4. On the PC, open the ClueHost desktop app on its **Pair** page. The request shows up there: type the PIN and a name for the tablet, and press <kbd>Enter</kbd>.
   - No desktop app at hand? The web UI does the same at **https://localhost:57990/pair** (**Devices → Pair**).
5. Clue opens the PC's Library. Pairing happens once: next time the PC is already there.

If pairing fails, see [Troubleshooting](troubleshooting.md#pairing-fails).

## 4. Start streaming

The top of the Library holds ClueHost's **launch modes**. Below them is the carousel of apps and games the host publishes.

| Mode | What you get |
|---|---|
| **Desktop** | One virtual screen that replaces your PC's monitor while you stream. |
| **Xbox mode** | The Desktop screen with Windows in its Xbox mode. Only shown when the PC's Windows has it. |
| **Second screen** | Adds a virtual screen and leaves your monitor on. |
| **Mirror** | Streams your PC's monitor as it is. |

Apps from the carousel always replace the monitor, like Desktop. Press **Y** or the **Options** tab under an app for its options: hide it, view its details, or create a home-screen shortcut.

From the top bar you can also **put the PC to sleep**, and Clue wakes a sleeping PC with one tap (Wake-on-LAN, if the PC allows it).

## While you stream

Open the **Quick Menu** any of these ways:

- the Android **Back** gesture or button;
- a **five-finger tap** on the screen;
- on a controller, **tap Start, then press and hold Start**.

The Quick Menu slides in from the right: soft keyboard and special keys (Esc, Alt+F4, Win+G…), on-screen controls, mouse mode, clipboard upload and fetch, the performance overlay, and Disconnect.

Other touch gestures: a **three-finger tap** shows the on-screen keyboard.

The **frame meter** in the corner shows live latency (p50 and p99 for network, decode, time to screen and input-to-send). Turn it off in **Settings → Advanced → Show performance stats while streaming**, or for one session from the Quick Menu.

## Settings worth knowing

Clue's defaults are set for its reference tablets, so most people never need to change anything.

- **Video frame rate** defaults to your panel's top refresh rate: 120 on the POCO Pad, 165 on the Legion Tab when Lenovo allows it (see [Troubleshooting](troubleshooting.md#the-panel-stays-at-120-hz-or-drops-to-60-hz)).
- **Video bitrate** defaults to 80 Mbps and goes up to 300 Mbps. Higher values add network queueing without a visible benefit on most content.
- **Video frame pacing** defaults to **Clue adaptive (recommended)**, Clue's own presenter. "Balanced" is Moonlight's original pacer if you want to compare.
- **Change codec settings** stays on **Automatic** (HEVC). **Prefer AV1** uses the hardware AV1 decoder where there is one; on the Legion Tab it decodes about 0.5 ms slower.
- The **performance traces** switch in **Settings → Clue** records the timing of every frame and input on the tablet. See the [privacy policy](privacy.md) for what is stored.
