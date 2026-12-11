# Clue fork rules

Clue is a fork of [moonlight-android](https://github.com/moonlight-stream/moonlight-android) v12.2. Its goal is the best game streaming experience possible on our hardware, with near-zero latency. These rules apply to any person or agent that touches this code.

## Language

**English only.** Everything written to this repository and to GitHub is in English: code, comments, log and UI source strings, docs, measurement reports, commit messages, branch names, PR and issue titles and descriptions, and release notes. Translations of the app live only in `app/src/main/res/values-<lang>/`; the default `res/values/` is English. Conversation with the owner may be in Spanish, but nothing in Spanish gets committed or posted.

## Rules

1. **Performance above all.** When in doubt, the faster option wins. Nothing on the hot path may allocate memory, block, or wait without a bound. The hot paths are network receive, reassembly, decoding, presentation, audio and input.
2. **Low latency above all, especially for controllers.**
   - Input (controllers, mouse, keyboard and touch) has the highest priority in the project, above video and audio: on the air (WMM AC_VO), in threads and in queues. It goes out as soon as it is produced, without batching or holding events.
   - As long as it can stay reliable, no input event waits behind another.
   - No queue in the video pipeline grows beyond one frame.
3. **We push the hardware.** First we squeeze the most out of our reference devices; generic compatibility comes after.
   - If a specific path (Qualcomm vendor keys, thread priorities, Wi-Fi or display modes) gives a measurable gain, it is used.
   - The rest of the devices keep a safe fallback.
4. **Usability is a priority.** Performing better does not justify an app that is hard to use. The defaults have to be the right ones for our hardware: the user shouldn't have to touch anything to get the best experience.

## Priorities

1. The best experience on the client: smooth image, no stutter or audio dropouts, and immediate response.
2. Low end-to-end latency.

## Key requirements

- **The app is called Clue.**
  - Its own package id, so it can coexist with Moonlight and Artemis installed.
  - Clue's name, icon and texts.
  - The GPL-3.0 license is respected and attribution to Moonlight is kept.
- **Near-zero latency.** No optimization is accepted without measurement, and every improvement is measured against the baseline. See the [Measurement](#measurement) section.

## If possible, or later

- **PyroWave support**, the Vibepollo/Vibeshine codec, only if it is compatible with our hardware and goals. It needs a lot of bandwidth and its own decoding, so first we have to evaluate whether it performs better than HEVC on the tablet.
- **Better UI.**

## Reference hardware

- **Clients.** Two tablets:
  - Lenovo Legion Tab (`TB323FU`): a 3040×1904 panel up to 165 Hz, hardware HEVC and AV1. Most recent measurements use it.
  - Xiaomi POCO Pad (`2405CPCFBG`, codename `dizi`): Snapdragon 7s Gen 2, a 2560×1600 120 Hz panel, decoder `c2.qti.hevc.decoder.low_latency` rated for 4K60 and 70 Mbps, no hardware AV1, HDR in Dolby Vision only, Wi-Fi 6 at 160 MHz.
- **Host PC.** RTX 5080 (NVENC with 2 engines), Ryzen 7 9850X3D and Windows 11, running Rubylight. ClueHost is installed beside it for tests.
- **First tuning, October 2026.** With stock clients on the POCO Pad and Vibepollo 2.0, the best configuration measured was 2560×1600 at 120 fps and 80 Mbps HEVC, with Vibepollo's preset P4, spatial AQ and forced split-frame.

## Compatibility

- **Clue has to work with Rubylight and with ClueHost.** Rubylight is the main host. ClueHost is the Vibepollo fork in the `ClueHost` repo. Other Moonlight hosts may work, but nobody tests them.
- Every protocol extension is gated on what the host advertised, never on its name. `com.clue.net.HostCapabilities` holds the stream extensions; `docs/architecture.md` at the repo root lists every gate.
- Rubylight is a third-party host. Clue follows its documented wire format and translates Nightjar code only with the GPL notice in `NOTICE`.
- A protocol change that needs ClueHost is made in both repos at the same time, with a PR in each.
- When removing stock code, remove only what is truly dead. If it is not clear that it is unneeded, leave it for another change.

## Launch modes

- The host publishes four modes with fixed IDs (`LaunchModes.java`, the same as `src/launch_modes.h` in ClueHost). ClueHost publishes them itself; Rubylight lists them when its app list has entries with those IDs. The Library shows them at the top, separate from the app carousel:
  - **Desktop**: a single virtual display that replaces the PC's monitor.
  - **Xbox mode**: the Desktop display, with Windows in its Xbox mode. The host only publishes it on PCs whose Windows has it; its button is the green one, right after Desktop.
  - **Second screen**: adds a virtual display and leaves the monitor on.
  - **Mirror**: streams the PC's monitor as it is.
- Modes are recognized by ID, never by name. Apps in the list always replace the monitor.

## Measurement

- **No optimization goes in without data.** It is compared against the baseline with the same content and the same protocol.
- **Cadence.** Taken from `dumpsys SurfaceFlinger --frametimeline -all`, looking at the present times of the video layer.
  - Runs last **at least 120 s**, because the beat between the host's clock and the panel's clock has a cycle of about a minute.
  - On Android 16, `dumpsys SurfaceFlinger --latency` returns no data.
- **Latency.** Measured with Clue's per-frame instrumentation, with the clock synced to the host. The "decode time" in the Moonlight/Artemis overlay is not a reliable metric, because it mixes queues and clocks.

## Code and repository

- The `Clue` repo versions only `ClueClient/`. moonlight-android was imported with `git subtree`, keeping its history.
- Upstream updates are pulled like this:

  ```bash
  git subtree pull --prefix=ClueClient moonlight-upstream <tag>
  ```

- `moonlight-common-c` is a submodule, mapped in the `.gitmodules` at the repo root.
- Clue's own logic goes in `com.clue.*`, behind a small class or interface. An upstream class keeps a call into it, not the feature inlined. Each Clue edit in an upstream file carries a `// CLUE:` comment that says what it does.
- A codebase that is easy to work on wins over one that is easy to merge from upstream. Moving or splitting upstream code is fine when it makes Clue clearer; reformatting it for no other reason is not.
- `docs/architecture.md` at the repo root maps the packages. Update it in the same PR when a change moves a responsibility.
