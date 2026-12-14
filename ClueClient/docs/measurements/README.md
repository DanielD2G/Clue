# How to measure Clue

For streams using a [shared front buffer](front-buffer.md), follow the linked procedure to check buffer reuse and GPU submissions. Android provides no per-frame presentation timestamps in this mode. The queue-to-present and on-screen timings below apply to standard video output.

No optimization goes in without data (see [AGENTS.md](../../AGENTS.md)). This is the protocol for comparing Clue variants against each other and against other clients. The maintainers keep the dated reports of each run. A PR that claims a gain gives its numbers and conditions in its description.

## Fixed conditions

- **Host:** the host in **Desktop** mode, at the same version for every run of a comparison. Note the host, its version and its encoder preset in every measurement. The first runs, in October 2026, used Vibepollo 2.0.x with `capture = ddx` (with WGC, Vibepollo 2.0.1 delivered about 33 fps), and the client requested 2560×1600 at 120 fps and 80 Mbps HEVC.
- **Content:** the same full-screen motion page in every run (TestUFO or a synthetic page with a frame counter), with no other windows on top.
- **Network:** the usual Wi-Fi. No other downloads or streams are used during the runs.
- **Tablet:** the screen stays on for the whole run (the developer option "Stay awake").
  - On a wall charger and with the battery above 30 %. The continuous stream draws more than the PC's USB port charges: on 2026-10-19 the tablet shut down on battery in the middle of a run (`sys.boot.reason = shutdown,battery`). With low battery HyperOS can also throttle performance.

## Flow

1. **Filter on the PC.** Every presenter idea is first tested with `tools/presenter-sim.sh` on a recorded session. It runs the real policy against a SurfaceFlinger model, in seconds. Only the winning variant reaches the tablet.
2. **Validate on the tablet.** Use `tools/measure.sh <mode> [seconds]`: one pass gives real cadence, real queue to present, output to release wait and output to screen.
3. **Repeat the reference only if conditions change.** Balanced is measured again only if the host, the network or the content changes. Otherwise, the last recorded measurement stands.

## Runs

- **Duration: at least 3 cycles of the beat** between the host clock and the panel clock. `measure.sh` reports the measured beat and warns if the run was shorter.
  - With the host at 120.02 fps the cycle lasts ~50 s, so 120 s or more are needed.
  - With the host at 120.2 fps it lasts ~4.5 s, and 40 s are enough.
- **To compare variants A and B:** at least 2 runs of each, alternated (A, B, A, B).

## Tools

| Tool | What it measures |
|---|---|
| `tools/measure.sh <mode> [s] [label]` | A complete run in the requested pacing mode (`clue`, `balanced`, …). With `CLUE_APP` it starts that app through the trampoline. It ends with Quick Menu, then Quit, so the app also stops on the PC. Appends a line to `../traces/measure-results.txt` |
| `tools/presenter-sim.sh <session> [latch ms]` | Replays a recorded session (`presenter.csv` + `vsync.csv`) with the presenter policy and a SurfaceFlinger model. `-Dskip=k` simulates a game that skips 1 out of every k frames |
| `tools/clue-launch-desktop.sh` | Opens Clue and starts or resumes "Desktop". With `CLUE_PACING=<mode>` it picks the pacing mode first |
| `tools/clue-launch-app.sh [app] [pc]` | Starts a host app through `ShortcutTrampoline`, without touching the UI. With `CLUE_FPS`, `CLUE_BITRATE_KBPS`, `CLUE_VIDEO_FORMAT` and `CLUE_PACING` it sets the stream first, and confirms the "quit running app" dialog |
| `tools/sweep.sh <s> "<format> <kbps> [fps]" …` | Codec × bitrate × fps sweep. Per run: SF cadence, queue to present, TraceAnalyze, host latency and what the host logged **during that run** (if there are no new lines, it marks it `DOUBTFUL`). Results in `../traces/sweep-results.txt` |
| `tools/cadence.sh 120 [package] [vsync_ms]` | **Real** presentation cadence according to SurfaceFlinger: % of intervals of 1, 2, 3 and 4+ vsyncs. Works for any client (`com.clue.client`, `com.limelight.noir`, …) |
| Clue overlay | Live p50/p99 latencies: network, decode, to screen and input to send |
| `tools/pull-traces.sh` | Pulls the Clue session traces to the PC (folder `../traces`) |
| `java tools/TraceAnalyze.java <folder>` | Per-stage breakdown (n, p50, p95, p99, max) of a session. Negative deltas are reported separately |

`measure.sh`, `sweep.sh` and `photon.sh` end each run with Quit (`clue_quit` in `clue-device.sh`), so no session stays open on the host. They never clear logcat: they read it from a mark taken when the run starts (`clue_log_mark`), so the log of anything else on the device stays available.

The tools drive the debug app, `com.clue.client.debug`, unless `CLUE_PACKAGE` names another package (`adb.sh` sets it). The release app, `com.clue.client`, belongs to the person using the tablet. A tool that force-stops or launches it refuses to run unless `CLUE_ALLOW_RELEASE=1` is also set. They start the app as the launcher does, with `-a android.intent.action.MAIN -c android.intent.category.LAUNCHER`.

## Forcing a pacing mode

Frame pacing is no longer chosen in Settings: the app always uses the Clue presenter ("Clue adaptive"). The Moonlight modes can be forced for measuring only:

```bash
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.clue.client.debug/com.limelight.PcView --es clue_pacing <mode>
```

- **Modes:** `clue`, `latency`, `balanced`, `cap-fps` and `smoothness`. Any other value is ignored (`com.clue.measure.MeasurementKnobs`).
- **From the scripts:** `measure.sh` takes the mode as its first argument and `photon.sh` as its second. `clue-launch-desktop.sh` and `clue-launch-app.sh` take it from `CLUE_PACING`.
- **Persistence:** the mode stays saved until the next time `clue_pacing` is passed. **When done, switch back to `clue`**, because there is no way to change it from the app.
- **Tablets with Android 12 or earlier:** the Clue presenter needs API 33, so they use `balanced` on their own (`Game.java`).

## Caveats

- On the POCO Pad, `onFrameRendered` reports the **scheduled** presentation time, not the real one. The trace's "to screen" latency therefore only goes up to the scheduled vsync, and the real cadence comes only from `cadence.sh`.
- The upstream overlay's "decode time" is not a reliable metric. Use the Clue lines.
- Events injected with `adb input` are no good for measuring input latency: their event time is set by the shell before injecting them.
- The vsync is not fixed. `measure.sh`, `sweep.sh` and `cadence.sh` read it from `dumpsys display` (`mActiveRenderFrameRate`), and `TraceAnalyze` takes it from `vsync.csv`. It can be forced with `CLUE_VSYNC_MS` or `--vsync-ms`.
- "complete->screen(sched.)" uses the scheduled instant, which the presenter sets half a period before the expected vsync. When comparing different refresh rates, add half a period or use SurfaceFlinger's queue to present. The TB323FU comparison of 120 Hz and 165 Hz on 8 November 2026 used queue to present for this reason.
- On Windows, `TaskStop` on a measurement script running in the background can leave the child `bash` alive, and it keeps launching streams. Run the sweeps in the foreground, or check afterwards that no process is left (`Get-CimInstance Win32_Process | ? CommandLine -match 'sweep|measure'`).
