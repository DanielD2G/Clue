# Front-buffer video on the Legion Tab

Debug and release both start the linear front buffer on every supported
full-screen 8-bit SDR connection on Android 13 or later. This works with
every pacing preset, with or without tracing. No launch option is needed.
Direct output retains the selected pacing when the surface, format or
hardware is incompatible. Multi-window, PiP, HDR, setup failure and a
stalled consumer can trigger direct output or decoder recovery.

The goal is **zero new SurfaceFlinger video buffers per decoded frame**
after setup. The original 17.13 ms median covered queue to present at 165 Hz.
When a single buffer stays on screen, that metric is unavailable. GPU writes,
scanout and pixel response still take time.

## Linear scanout

MediaCodec releases each accepted frame to a SurfaceTexture. The GL thread
samples the texture into the shared buffer and flushes immediately. There
is one pending slot. A busy slot or an unsignaled GPU fence causes a counted
drop. There is no per-image swap, vsync target or blocking fence wait.

`LinearFrontBuffer` uses a dedicated `ClueLinearFront` SurfaceControl attached to the
SurfaceView. It sets the buffer once. The display transform hint determines
the storage orientation. GL pre-rotates the video and the layer applies the
inverse transform. EGL uses a 1 × 1 pbuffer for the context and draws into
the imported full-size HardwareBuffer. The CPU never copies video pixels.

Clue requests front-buffer, overlay and CPU-readable usage. Confirm
the allocation on each device. An allocator may still choose another layout.
On the Legion the original video plane reported `RGBA_8888_UBWC` and
`compressed: true`. After switching to linear storage the video plane reported
`RGBA_8888` and `compressed: false`. The separate Game UI layer kept UBWC.
Colored blocks during motion in dark areas were no longer reported after
the switch. This was a visual check, with no controlled power or timing
comparison. The shared buffer can still tear while the display scans it.

## Gameplay check on December 13, 2026

The runs below predate automatic startup. The trace numbers identify the
old implementations. Mode 2 drew immediately into an EGL window. Mode 3
added a bounded GPU fence probe. Mode 4 identifies the linear buffer and
remains in trace metadata for compatibility.

The Legion ran HEVC SDR at 3040 × 1904 with a 165 Hz display and 300 Mbps
requested in both sessions. The game scenes and incoming frame rates differed.
These observations describe the two sessions. A repeatable benchmark is
needed to isolate the effect of the storage layout.

| 120 s steady window | Mode 2, UBWC | Mode 4, linear |
| --- | ---: | ---: |
| Decoder outputs | 18,401 | 17,784 |
| GL submissions | 18,378 | 17,472 |
| Skipped while the GPU was busy | 23 (0.125%) | 312 (1.754%) |
| Decoder output to GL submission, median | 0.81 ms | 0.63 ms |
| Host capture to GL submission, median | 12.63 ms | 12.52 ms |
| Host capture to GL submission, p99 | 17.57 ms | 18.10 ms |

The same uncompressed DEVICE buffer stayed on the layer and 51 FrameTimeline
samples showed zero video transactions. The 139.5 s linear trace recorded one layer submission, zero
window swaps and 388 busy-GPU skips in 20,768 decoder outputs. All were
isolated. Of those skips, 296 followed a decoder output less than 3 ms
earlier. The EGL window run had 96 busy-GPU skips in 63,730 releases.
These modes measure submission only. GPU completion, optical latency and
energy consumption were not measured in these sessions.

## Reproduce a comparison

Use a paired debug build (`com.clue.client.debug`). Confirm the app version
before installation. Do not downgrade a newer debug installation or erase its
pairing. Run the same moving scene, encoder, network and refresh rate for all
passes. Record actual panel Hz from the trace. The device can cap the debug
app at 120 Hz even with a 165 fps stream.

Turn the performance overlay off for any run that judges the panel rate. The
front-buffer layer gets no new buffers, so SurfaceFlinger's idle timer (2 s on
the Legion) used to drop the panel to 30 Hz. `LinearFrontBuffer` now re-sends
its frame rate vote once a second to prevent that. The overlay redraws every
second, keeps SurfaceFlinger busy and hides a regression of that keep-alive.
On 2026-12-18 a build without the keep-alive held 165 Hz with the overlay on
and spent 64 % of the run at 30 Hz with it off.

Use a direct-output build from the baseline commit and a build from this
branch in alternating passes. From Git Bash in `ClueClient`, run the command
for each installed build with the motion scene running on an idle host.
The script launches the debug client, identifies the path from the trace
and quits the host app after sampling.

```bash
CLUE_FPS=165 CLUE_BITRATE_KBPS=150000 CLUE_VIDEO_FORMAT=forceh265 \
  bash tools/measure.sh clue 125 legion
```

For a host with a dedicated motion app, set `CLUE_APP` to that app's name.
Keep each measurement at least 120 seconds and extend it if the beat warning
requires more time. Enable tracing for measurement.

## Read the result

* `overlay.txt` records layer identity, buffer ID, frame number, DEVICE
  composition at both ends and video transactions in the sampled FrameTimeline
  dumps. It checks that the layer owner's front buffer is uncompressed.
  A constant buffer and zero observed video transactions are evidence
  for the bypass. FrameTimeline samples overlap. Missing evidence is inconclusive.
* `summary.txt` must show `frontBufferState=active`, `frontBufferSwaps=0` and
  `frontBufferLayerSubmissions=1`.
  Inspect pending drops, GPU drops, trace overflow and timeouts. Compare draw
  rate and interval tails with the stream rate and baseline before judging motion.
* `frontbuffer.csv` joins to `frames.csv` by `releaseNs`. In the shared path
  this is the timestamp passed to the codec immediately before release.
  The direct path records the time after the release call. Compare each path
  from decode output when accounting for this difference.
* `java tools/TraceAnalyze.java <session>` checks the join, at least 120 s
  of submissions, intervals below one second and a single active path. The
  submit metric ends at GL flush. The texture callback never
  supplies a panel presentation time. Ignore the in-app latency total when
  the display timestamp is missing. It omits the unmeasured display work.
* Film a changing frame counter and a common reference with a high-speed
  camera. Compare the same panel location across runs. Check for tears,
  stale regions, corruption, overlays and missing updates. Only an optical
  measurement can establish the change in visible latency.

## Legion Tab measurements, December 12, 2026

The paired debug client ran on a TB323FU with Android 16. Rubylight streamed
a moving counter from the dedicated Second screen at 3040 × 1904, HEVC SDR,
165 fps and 150 Mbps requested. The decoder was
`c2.qti.hevc.decoder.low_latency`. The tablet reported 165 Hz throughout
each comparison. A second row of inverted bits checked the counter at the
start and end of each sample window.

The test collected 125 s of FrameTimeline dumps per pass. The conventional
latency is the difference between the video's Actual End and Actual Present
in each usable record. The samples overlap. A shared buffer produces no
per-frame presentation events, so this latency is undefined on that path.
The GL timings use a 120 s window ending 10 s before the last decoder output
to exclude startup and shutdown. Each submission is matched by its release
timestamp. A missing submission counts against the share of decoded frames
sent to GL. A missing fence observation is excluded from latency percentiles.

### Updated client on `97cd861d6` with the local experiment

| Mode and endpoints | Records | Median (ms) | p95 (ms) | p99 (ms) |
| --- | ---: | ---: | ---: | ---: |
| Direct, SF queue to present | 20,082 | 18.58 | 22.18 | 23.13 |
| Direct, host capture to scheduled presentation | 19,776 | 24.76 | 26.57 | 27.90 |
| Immediate, decoder output to GL submission | 19,703 | 0.77 | 1.64 | 2.18 |
| Immediate, host capture to GL submission | 19,703 | 9.42 | 12.70 | 14.63 |
| Probe, decoder output to observed GPU fence | 19,766 | 1.89 | 2.82 | 3.45 |
| Probe, host capture to observed GPU fence | 19,766 | 10.19 | 13.52 | 16.37 |

The direct pass had video transactions in FrameTimeline and a changing
buffer. Its queue-to-present median included 8.08 ms until the planned
display frame start and a planned interval of 10.50 ms to presentation.
The scheduled presentation column in the app trace is a different clock
event. We excluded 18 scheduled timestamps earlier than output or release
in the steady window. The decoder took about 3.1 ms median in all three runs.

Each shared run used one initial swap. Buffer ID and frame number 1 stayed
constant at the start, every 30 s and at the end, with DEVICE composition.
The counter advanced from 658 to 21,629 in immediate mode and from 668 to
21,662 in probe mode. No video transactions appeared in the 336 immediate
or 337 probe dumps. Immediate mode submitted 19,703 of 19,801 decoder
outputs (99.51%). Probe mode submitted 19,766 of 19,799 (99.83%). All
steady-window probe submissions had a fence observation. Five timed out
outside that window. The probe can alter scheduling by waiting on the GL
thread. The two modes were measured separately.

These results support removal of the per-frame queue. The endpoints in the
table differ. Subtracting them would not measure the improvement in visible
latency. Scanout, tearing and panel response still require an optical test.

### Earlier build

The earlier build based on `1ad4c1db2` measured 16.84 ms median queue to
present. Mode 2 submitted 19,695 of 19,800 decoder outputs, with a median
0.76 ms to submission. Mode 3 measured 2.01 ms median from decoder output
to fence observation. Both shared runs kept a single DEVICE buffer and had
zero video transactions in 338 dumps each. The first exploratory pair used
a scene capped at about 120 fps and is excluded from this comparison.

## Offline checks

The checker recognized the persistent DEVICE buffer in three archived
120 Hz experiments from December 11. The longest sampled run showed frame 1
at both ends, zero video transactions in 78 timeline samples and 1,450
draws reported over the session. The checker rejected the
ordinary presenter and the double-buffered GL control. Those runs used an
earlier prototype, irregular Desktop content and short durations. They
validate the checker only.
