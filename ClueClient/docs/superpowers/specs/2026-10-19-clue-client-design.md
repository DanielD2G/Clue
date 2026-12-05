# Clue — client design

**Date:** 2026-10-19
**Status:** draft for review
**Base:** moonlight-android v12.2 (`b48494c`), with moonlight-common-c `874ac95`
**Project rules:** [AGENTS.md](../../../AGENTS.md)

## 1. Intent

Clue is this project's Android game streaming client. Today we play with Artemis against Vibepollo, and we measured where the experience is lost:

- **The host and the network are already fine.** Host processing is around 3 ms and the network around 4 ms, with no loss.
- **What remains is in the client:**
  - Decoding and presentation add up to about 12 ms plus about 14 ms.
  - The audio clicks come from the client dropping packets.
  - There is a periodic judder: the host clock and the panel clock slowly drift apart. With the "Lowest latency" pacing it causes streaks of 40–50 % repeated frames.
  - The stock options force a choice between smoothness and latency.

Clue exists to deliver **the best possible experience on our hardware, with near-zero latency**. The priorities, in this order, are:

1. performance;
2. low latency, above all on controllers;
3. squeezing the hardware;
4. usability.

See [AGENTS.md](../../../AGENTS.md).

## 2. Goals

| # | Goal | How it is verified |
|---|---|---|
| O1 | The app is called **Clue** and coexists with Moonlight and Artemis | Its own package id, Clue name and icon, installable alongside the others |
| O2 | Its own reliable per-frame measurement | Per-frame trace with every stage on a single clock, synchronized with the host |
| O3 | Smoothness of "Balanced" with the latency of "Lowest latency" | Cadence and latency better than or equal to Artemis on both metrics (§8) |
| O4 | Controllers and input with minimal latency | From the Android event to the send: p99 ≤ 1 ms; no blocking behind a lost packet |
| O5 | Audio without dropouts and with low latency | Zero "pending audio" dropped in 10 min of play; output latency measured and lower than AudioTrack's |
| O6 | Everything works against stock hosts | Vibepollo 2.0.x, Sunshine and Apollo with no changes |
| O7 | Foundation ready for extensions with the host | Optional negotiation mechanism, not used yet (§6, H2) |

## 3. Non-goals, for now

- **Our own host.** It goes in a separate project.
- **Cooperative anti-beat**, where the host adjusts its phase to the client's vsync. It goes in a second spec; here only the foundation is laid (O7).
- **PyroWave** stays under evaluation (§7). It is not implemented in this spec.
- **UI redesign.** At this stage only the branding and the defaults change.
- **iOS, macOS, Android TV and other clients.**
- **Optimizing devices other than the POCO Pad**, beyond not breaking them.

## 4. Anti-goals (even if it "works", this would be a failure)

- Gaining latency at the cost of stutter, or smoothness at the cost of latency, without data to justify it.
- Breaking compatibility with stock hosts.
- Requiring the user to touch settings to get the best result. The defaults have to be optimal for our hardware.
- Diverging so far from upstream that pulling Moonlight updates becomes impractical.
- Accepting an optimization without measurement, or with a run shorter than 120 s.

## 5. Constraints

- **Reference hardware:** POCO Pad (`2405CPCFBG`).
  - Snapdragon 7s Gen 2 and a 2560×1600 30–120 Hz panel, without variable refresh.
  - Decoder `c2.qti.hevc.decoder.low_latency`, rated for 4K60 and 70 Mbps.
  - No AV1 and no HDR10.
  - HyperOS 3 on Android 16.
- **Reference host:** Vibepollo 2.0.x on an RTX 5080, in Desktop mode, with P4 + AQ + split-frame, 2560×1600 at 120 fps and 80 Mbps.
- **License:** GPL-3.0. The code stays public in `DanielD2G/Clue` and the attribution to Moonlight is kept.
- **Repo:** only `ClueClient/`. Upstream comes in with `git subtree` and moonlight-common-c is a submodule.
- **Platform:** compileSdk and targetSdk as in upstream (36/37), and NDK r29. New code goes in Java/Kotlin or in C inside `moonlight-core`.
- **An unprivileged app cannot use SCHED_FIFO.** Priorities are handled with nice, `THREAD_PRIORITY_*` and ADPF.

## 6. What gets built: milestones

Each milestone ends with a measurement against the baseline (§8). A change that does not improve the measurement, or makes it worse, is reverted, even if it "should" help.

### H0 — Identity and build

- Its own package id and a new `applicationId`. The visible name is **Clue**, with its own icon.
- The client name the host sees is "Clue (POCO Pad)" or similar, instead of the device model.
- Reproducible debug build and a release signed with our own key. Build and install script over `adb`.
- "About" screen with the attribution to Moonlight and the GPL.
- **Factory defaults for the reference hardware:**
  - native resolution, 120 fps and 80 Mbps HEVC;
  - Clue presenter (H2);
  - stats overlay accessible.

### H1 — Instrumentation (before optimizing)

- **Per-frame log on a single clock domain** (`CLOCK_MONOTONIC`), with these instants:
  1. first packet received;
  2. last packet received;
  3. frame reassembled;
  4. decoder input (`queueInputBuffer`);
  5. decoder output;
  6. release;
  7. actual presentation (`onFrameRendered`, which gets enabled: upstream has it off);
  8. target vsync.
- The common-c clock (`CLOCK_MONOTONIC_RAW`) and the Java clock (`CLOCK_MONOTONIC`) have to be unified.
- **Clock synchronization with the host**, NTP style, over the ping that already exists on the control channel. That way each frame is referenced to the host's capture and send time. If the stock host does not expose its clock, only the client part is reported; the full host reference arrives with the extension (§6, H6).
- **Per input event log:** timestamp of the Android event and the moment it is queued and sent.
- **Audio:** frames queued and presented, underruns and overruns, and output latency (`AAudioStream_getTimestamp`).
- **Export:** a binary or CSV file per session, pulled over `adb`, plus an analysis script on the PC with the §8 metrics. Logging overhead: ≤ 1 % CPU and no allocations on the hot path.
- **Clue overlay** showing what matters: p50 and p99 of each stage, repeated and dropped frames by cause, and audio state.

### H2 — Video: vsync-aligned presenter

- Decoding with `AMediaCodec` in **asynchronous** mode, on a native thread. The low-latency keys that work on `c2.qti` are kept. Artemis's experimental fence keys are **not** used, because they made cadence worse on this chip.
- Presenter driven by **Choreographer frame timelines**, with `AChoreographer_postExtendedFrameCallback`:
  - on each vsync, the newest decoded frame that makes the next deadline is picked;
  - it is released with its `expectedPresentTime`;
  - there is never more than 1 frame of buffer.
- The alternative to evaluate is `ASurfaceTransaction_setFrameTimeline`.
- **Adaptive buffer** of 0 or 1 frame depending on the measured arrival jitter. If frames arrive far from the deadline, they are presented with no buffer (minimum latency). If they arrive close, which is the beat zone, 1 frame is used (smoothness). This combines the best of "Lowest latency" and "Balanced".
- Stream at **exactly 120.000 fps** with `setFrameRate(…, FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)`, verifying that HyperOS does not drop the refresh rate to 90 or 60.
- Receive, decode and present threads with `URGENT_DISPLAY` priority and an **ADPF** session (`PerformanceHintManager`) with a one-frame budget.
- Upstream's RFI and LTR are kept, verifying that RFI stays active on `c2.qti`.

### H3 — Input: controllers first (top project priority)

Input has **priority above video and audio** throughout the client: over the air, in threads and in queues.

Current upstream state, verified in the v12.2 code:

- It already does three things right:
  - `requestUnbufferedDispatch` includes `SOURCE_CLASS_JOYSTICK`;
  - each controller goes over its own ENet channel (`CTRL_CHANNEL_GAMEPAD_BASE + n`);
  - the queued packet is updated with the newest state.
- And it has three problems:
  - the ENet control socket is created without priority (*best effort*), while video and audio use `SO_PRIORITY` 5 and 6;
  - the controller state travels `ENET_PACKET_FLAG_RELIABLE`, with a TODO to make it unreliable;
  - `sendMessageEnet` can wait up to 10 ms, in 1 ms steps, for a reliable packet to go out.

Changes:

1. **Over-the-air priority (WMM AC_VO).**
   - The control/input socket is marked with `SO_PRIORITY` 6–7 and DSCP EF (`IP_TOS` 0xB8), so the Wi-Fi driver sends it on the voice queue.
   - Verify in a capture that the marking arrives and that it does not break anything against Vibepollo and Sunshine.
   - Measure upstream latency under video load, with and without the marking.
2. **No head-of-line blocking.**
   - Controller state and relative mouse travel **unreliable and sequenced**: the newest wins.
   - To withstand loss, the last state is resent every few ms while there is active input (interval to be measured; for example 4 ms).
   - Button changes are additionally sent twice, in two datagrams.
   - The backpressure wait of up to 10 ms is removed for these packets.
   - Adopted only if Vibepollo and Sunshine process them correctly; otherwise the reliable path stays, with the priority from point 1.
3. **Immediate send.** The event is sent on the same thread it arrives on, without batching with other controllers or holding it. The input thread has the highest priority in the app.
4. **Controller link.**
   - Clue detects whether the controller is connected over USB, Bluetooth or a 2.4 GHz receiver, and estimates its report rate from the event timestamps.
   - It shows the measured latency and recommends the best available connection: cable or 2.4 GHz at 1000 Hz.
5. **Button → screen test mode, automatic.**
   - Clue sends a synthetic press and records the instant.
   - On the host, a lightweight page or app that reads the virtual controller (for example, the browser's Gamepad API) changes color when it receives it.
   - Clue detects the change in the received video, by reading a small region of the surface.
   - Result: end-to-end input latency in ms (p50 and p99), without a camera. This is the official H3 metric.
6. Touch and pen keep the historical samples upstream already sends.
7. **Later, with the host:** our own input channel with timestamps and immediate injection (`x-clue-` extension, second spec).

### H4 — Audio

- The blocking `AudioTrack` is replaced with **AAudio** in `EXCLUSIVE` + `LOW_LATENCY` mode with a callback. If the device does not support it, `SHARED` is used.
- Opus decodes into a lock-free ring that feeds the callback. The buffer starts at 2 bursts and is adjusted according to XRuns.
- **Drift control:** the host clock and the DAC clock drift apart. Instead of dropping 40 ms at once, it is corrected gradually with fine resampling or by dropping and duplicating individual samples.
- Goal: no packets dropped for "pending audio" and output latency measured.

### H5 — Network, on the client side

- Batched receive with `recvmmsg` on the video thread, with a timestamp per batch.
- Socket buffers sized for the burst of one frame at 150 Mbps.
- Low-latency Wi-Fi locks that upstream already uses, verifying that the driver honors them.
- Warn if the phone is on 2.4 GHz or has low RSSI.

### H6 — Foundation for extensions with the host

- Optional negotiation through our own SDP attributes with the `x-clue-` prefix. Stock hosts ignore it.
- Not used yet. It prepares the second spec:
  - reporting the vsync phase to the host, against the clock beat;
  - per-frame arrival feedback;
  - full clock synchronization with the host.

## 7. For later

- **PyroWave.** First evaluate whether on the POCO Pad it performs better than HEVC in latency, cadence and quality within our bandwidth. It needs a lot of bitrate and a fast LAN. It is only integrated if it wins in the measurements.
- **New UI**, in its own spec once the core is stable.
- **Cooperative anti-beat**, together with the host or with a patch to Vibepollo.

## 8. Measurement and acceptance criteria

- **Protocol.** Same content in every run (fullscreen TestUFO or a synthetic-frames app), with the host in Desktop mode.
  - Runs of **120 s or more**, alternating the A/B variants in random order.
  - Cadence taken from `dumpsys SurfaceFlinger --frametimeline -all` plus the Clue trace.
- **Baseline:** Artemis 12.1 with 120 fps, 80 Mbps, ULL off and Balanced pacing. Measured: 95–96 % of intervals at 1 vsync and about 13.7 ms from buffer ready to screen.

| Metric | Clue target |
|---|---|
| Intervals at 1 vsync, 120 s, stock host | ≥ baseline, with peaks from the bad beat phase ≤ 5 % |
| Last packet to presentation, p50 | ≤ baseline − 1 frame (≈ 8 ms) |
| Last packet to presentation, p99 | ≤ 2 frames |
| Input event to send, p99 | ≤ 1 ms |
| Button → screen (test mode, H3), p50 / p99 | Set with the first measurement; every H3 change has to lower it |
| Loss of a controller packet | Does not stall input: the next state arrives within ≤ 1 resend interval |
| Audio dropped in 10 min | 0 |
| Instrumentation overhead | ≤ 1 % CPU |

These numbers are initial targets, proposed by the agent: they get adjusted with the first H1 measurement.

## 9. Decisions made

| Decision | Who |
|---|---|
| Base on upstream Moonlight 12.2, not Artemis | User |
| Name Clue; repo `DanielD2G/Clue` with only `ClueClient/` | User |
| First scope client only, against stock hosts | User |
| Reference hardware first; generalize later | User |
| Upstream via `git subtree`, keeping the history | Agent |
| Milestone order H0 → H1 → H2 → H3 → H4 → H5 → H6, with H1 before any optimization | Agent |
| Adaptive 0 or 1 frame buffer in the presenter | Agent |
| Input has top priority, above video and audio | User |
| H3 improvements: AC_VO, unreliable with redundancy, link detection, button → screen test | User (approved); details such as the resend interval, from the agent |
| `x-clue-` prefix for the extensions | Agent |
| §8 numeric targets | Agent (provisional) |

## 10. Left to the implementer's judgment

- Java or Kotlin for new Android-side code. Best to follow the style of the file being touched.
- Exact format of the trace file and the analysis script, as long as it produces the §8 metrics.
- The concrete package id, for example `com.clue.client`, and the icon design.
- Whether the presenter uses `releaseOutputBuffer(timestamp)` or `ASurfaceTransaction`: the H2 measurement decides.
- How the adaptive buffer is exposed in the UI. Ideally it is not a visible option.
