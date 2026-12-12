# Front-buffer video on the Legion Tab

The experiment targets **zero new SurfaceFlinger video buffers per decoded frame**
after setup. The old 17.13 ms median covered queue to present at 165 Hz.
When a single buffer stays on screen, that metric is unavailable. GPU writes,
scanout, pixel response and possible tearing still matter.

The release app and unarmed debug sessions keep the normal presenter. The
debug launcher consumes `clue_front_buffer` at the next codec setup. Use
`--es clue_pacing clue` with one of these integer values.

| Value | Behavior |
| --- | --- |
| 0 | Ordinary MediaCodec to SurfaceView baseline |
| 2 | Immediate front-buffer draw with a nonblocking check of the previous GPU fence |
| 3 | Same path with a bounded 4 ms fence probe on the GL thread |

Use full-screen 8-bit SDR, API 33 or newer, and tracing enabled. The window
must support mutable rendering and auto-refresh. Setup checks the EGL context
after swapping one black buffer, as specified by
[EGL_KHR_mutable_render_buffer](https://registry.khronos.org/EGL/extensions/KHR/EGL_KHR_mutable_render_buffer.txt).
Each codec output then goes to a SurfaceTexture with its release timestamp.
The GL thread samples the texture into the shared buffer and flushes. No
per-image swap, VSync target, or blocking GPU wait occurs in mode 2.
One slot limits pending textures. A busy slot or GPU causes a counted drop.
PiP, HDR, EGL failure or a stalled consumer trigger direct output or codec recovery.

## Reproduce a comparison

Use a paired debug build (`com.clue.client.debug`). Confirm the app version
before installation. Do not downgrade a newer debug installation or erase its
pairing. Run the same moving scene, encoder, network and refresh rate for all
passes. Record actual panel Hz from the trace. The device can cap the debug
app at 120 Hz even with a 165 fps stream.

From Git Bash in `ClueClient`, with the motion scene running on Desktop,
run the following on an idle test host. The scripts launch the debug client
and quit the host app between passes.

```bash
for mode in 0 2 0 2 3; do
  CLUE_FPS=165 CLUE_BITRATE_KBPS=150000 CLUE_VIDEO_FORMAT=forceh265 \
    CLUE_FRONT_BUFFER="$mode" bash tools/measure.sh clue 125 "front-$mode" || break
done
```

For a host with a dedicated motion app, set `CLUE_APP` to that app's name.
Keep each measurement at least 120 seconds and extend it if the beat warning
requires more time. Use mode 3 for diagnostics separately from the A/B pair.

## Read the result

* `overlay.txt` records layer identity, buffer ID, frame number, DEVICE
  composition at both ends and video transactions in the sampled FrameTimeline
  dumps. A constant buffer and zero observed video transactions are evidence
  for the bypass. FrameTimeline samples overlap. Counts are observations,
  not unique frames. Missing evidence is inconclusive.
* `summary.txt` must show `frontBufferState=active` and `frontBufferSwaps=1`.
  Inspect pending drops, GPU drops, trace overflow and timeouts. Compare draw
  rate and interval tails with the stream rate and baseline before judging motion.
* `frontbuffer.csv` joins to `frames.csv` by `releaseNs`. In the shared path
  this is the timestamp passed to the codec immediately before release.
  The direct path records the time after the release call. Compare each path
  from decode output when accounting for this difference.
* `java tools/TraceAnalyze.java <session>` checks the join, at least 120 s
  of submissions, intervals below one second and a single active path. The
  mode 2 submit metric ends at GL flush. Mode 3 reports when the CPU observed
  the completion fence. Zero fence timestamps are unobserved, excluded from
  percentiles and counted as timeouts in mode 3. The texture callback never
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
