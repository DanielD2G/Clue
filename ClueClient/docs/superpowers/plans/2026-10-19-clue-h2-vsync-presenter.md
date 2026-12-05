# Clue H2 — vsync-aligned presenter: implementation plan

> **For agents:** REQUIRED SUB-SKILL: use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkboxes (`- [ ]`).

**Goal:** cut the decoder output → release wait, currently ~12 ms p50, without losing the 1-vsync cadence.

**Architecture:**
- A new pacing mode, **"clue"**, which becomes the default.
- Each frame is released **as soon as it leaves the decoder**, with `releaseOutputBuffer(index, t)`, where `t` is the `expectedPresentationTime` of the first vsync whose deadline can still be met.
- The timelines come from `Choreographer.postVsyncCallback` (API 33+).
- A pure policy (`PresentPolicy`) picks that vsync and decides the adaptive buffer of 0 or 1 frame:
  - 0 when frames arrive far from the deadline;
  - 1 when the clock beat pushes them close to the edge.
- If two frames target the same vsync, SurfaceFlinger drops the older one.

**Stack:** Java (in the style of the file being touched), Android SDK 37 with API 33+ for the new mode, JUnit 4.

**Spec:** [`docs/superpowers/specs/2026-10-19-clue-client-design.md`](../specs/2026-10-19-clue-client-design.md) §H2. Baseline: [`docs/measurements/2026-10-19-baseline-clue-0.1.md`](../../measurements/2026-10-19-baseline-clue-0.1.md).

## Starting point (measured on 2026-10-19)

Already in `clue/h0-h1` (commit `3dac8c2a`): `operating-rate` and qti keys on the decoder.

| Measure | Value |
|---|---|
| Actual cadence | 97.9 % / 99.1 % at 1 vsync |
| Decode p50 | ~11 ms; this is real hardware time, the decoder does not hold frames (verified with arrival gaps) |
| Output → release p50 | ~12.3 ms |
| Complete → screen p50 | ~20.4 ms |

What causes the wait: upstream's Balanced pacer releases, in `doFrame`, the **oldest** frame from a queue of 2. Since the host runs at 120.02 fps and the panel at 120.00 Hz, the queue keeps an extra frame in steady state.

## Out of scope for this plan

Native decoding with asynchronous `AMediaCodec`, an ADPF session and `ASurfaceTransaction`. They come in only if, after this plan, measurement shows the bottleneck is there (spec §10).

## Global constraints

- Nothing on the hot path allocates memory, blocks or waits without a bound. Hot paths: decode-out, the vsync callback and release.
- No queue in the video pipeline grows beyond one frame.
- Changes to upstream code: contained and marked `// CLUE`, without reformatting.
- With API < 33, the `clue` value behaves exactly like `balanced`.
- The defaults must be the right ones for the POCO Pad without the user touching anything.
- No optimization goes in without measurement: alternating 120 s runs against the baseline. Cadence is taken from SurfaceFlinger (`tools/cadence.sh`).
- Tests: `./gradlew :app:testNonRootDebugUnitTest`. Build and install: `bash tools/build-install.sh release`.

## Review Focus

1. **Panel at a different rate than the stream** (HyperOS drops to 90 or 60 Hz, or a 60 fps stream): targets never go backwards and advance with the panel's real period. Test `periodMismatchKeepsTargetsMonotonic` (Task 1).
2. **Vsync callbacks stopped** (app in the background or PiP) while the decoder keeps delivering: with a stale snapshot, the target is still in the future and does not overflow. Test `staleSnapshotStillTargetsFuture` (Task 1).
3. **Codec reconfiguration or reset:** `reset()` clears the last target, the buffer and the edge window. Test `resetClearsState` (Task 1).
4. **Codec recovery:** upstream waits for the `CR_FLAG_CHOREOGRAPHER` flag when there is a Choreographer thread, so the `clue` mode's vsync callback has to call `doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER)` just like `doFrame`. Manual verification in Task 3: rotate, or leave and return to the stream, without it hanging.
5. **Devices with API < 33 and `clue` saved:** they behave like `balanced`. Covered by the condition in Task 3; checked in the diff.

---

### Task 1: `PresentPolicy`, the pure policy

**Files:**
- Create: `app/src/main/java/com/clue/video/PresentPolicy.java`
- Test: `app/src/test/java/com/clue/video/PresentPolicyTest.java`

**Interfaces it produces:**

```java
public final class PresentPolicy {
    public static final long DEFAULT_SAFETY_NS = 1_000_000L;  // margin before the deadline
    public static final long DEFAULT_GUARD_NS = 1_500_000L;   // edge zone on each side of the deadline
    public static final int ENTER_WINDOW = 120, ENTER_EDGES = 12; // >=12 edges in the last 120 frames -> buffer 1
    public static final int EXIT_WINDOW = 240;                    // 0 edges in the last 240 frames -> buffer 0

    public PresentPolicy(long safetyNs, long guardNs);
    /** Vsync thread. Snapshot of the preferred timeline; periodNs <= 0 keeps the previous period. */
    public void onVsync(long deadlineNs, long expectedPresentNs, long periodNs);
    /** Renderer thread, as each frame leaves the decoder. Returns the time for releaseOutputBuffer, or 0 if there has been no vsync yet. */
    public long targetFor(long nowNs);
    public int depth();            // 0 or 1
    public int edgesInWindow();    // edges in the last ENTER_WINDOW frames, for the overlay
    public long depthSwitches();
    public void reset();           // keeps the vsync snapshot and clears the rest
}
```

**Algorithm** (the tests do not fully determine it):
- **Cross-thread snapshot:** seqlock with `volatile long seq` and `long` fields. No memory allocation.
- **Picking the vsync:** with the snapshot `(D0, P0, T)`, compute `k = max(0, ceilDiv(now + safety - D0, T))` and `slack = D0 + k*T - now - safety`, with `slack` in `[0, T)`.
- **Edges:** a frame is an "edge" if `slack < guard || slack > T - guard`. It is recorded in a fixed ring of `EXIT_WINDOW` booleans with incremental counters for both windows.
- **Buffer:**
  - with buffer 0, if the edges in `ENTER_WINDOW` reach `ENTER_EDGES` or more, it switches to 1;
  - with buffer 1, if there are 0 edges in `EXIT_WINDOW`, it goes back to 0;
  - on each switch, `depthSwitches++`.
- **Target:** `target = P0 + (k + depth) * T` and then `target = max(target, lastTarget)`. `lastTarget` is stored and `target` is returned.

- [ ] **Step 1: write the failing tests.** Constants: `T = 8_333_333L`, `D0 = 100_000_000L`, `P0 = 110_000_000L`, and `new PresentPolicy(1_000_000L, 1_500_000L)`.
  - `noVsyncReturnsZero`: `targetFor(5)` gives `0`.
  - `picksNextAchievableTimeline`: after `onVsync(D0, P0, T)`:
    - `targetFor(95_000_000L)` gives `P0`;
    - `targetFor(99_500_000L)`, which leaves no margin, gives `P0 + T`.
  - `lateCallbackExtrapolates`: `targetFor(D0 + 3*T + 500_000L)` gives `P0 + 4*T`.
  - `cleanArrivalsStayAtDepth0`: 500 frames at `now = D0 + i*T - 5_000_000L` give `depth() == 0` and `depthSwitches() == 0`.
  - `edgeArrivalsSwitchToDepth1`: 120 frames, one in every 10 at `now = D0 + i*T - 1_200_000L` (edge) and the rest as in the previous test:
    - afterwards, `depth() == 1`;
    - the next clean frame at index `i` returns `P0 + (i + 1)*T`.
  - `quietWindowReturnsToDepth0`: starting from the previous state, 240 clean frames give `depth() == 0` and `depthSwitches() == 2`.
  - `periodMismatchKeepsTargetsMonotonic`:
    - snapshot with `T = 11_111_111L`;
    - 300 frames every 8 333 333 ns;
    - each target is ≥ the previous one and > `now`.
  - `staleSnapshotStillTargetsFuture`: `now = D0 + 10_000_000_000L` gives a target > `now` and < `now + 3*T`.
  - `resetClearsState`: after reaching buffer 1:
    - `reset()` leaves `depth() == 0` and `edgesInWindow() == 0`;
    - `targetFor` gives `P0` again for `now = 95_000_000L`, because `lastTarget` is cleared.
- [ ] **Step 2: run them.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.video.PresentPolicyTest`. Expected: FAIL, because `PresentPolicy` does not exist.
- [ ] **Step 3: implement `PresentPolicy`** with the algorithm above.
- [ ] **Step 4: run the tests again.** Expected: PASS. The full suite passes too.
- [ ] **Step 5: commit.** `feat(h2): adaptive vsync target policy for the Clue presenter`

### Task 2: "clue" pacing mode as the default

**Files:**
- Modify `app/src/main/java/com/clue/defaults/ClueDefaults.java`: `FRAME_PACING = "clue"`.
- Modify `app/src/test/java/com/clue/defaults/ClueDefaultsTest.java`: `assertEquals("clue", ClueDefaults.FRAME_PACING)`.
- Modify `app/src/main/java/com/limelight/preferences/PreferenceConfiguration.java`:
  - `public static final int FRAME_PACING_CLUE = 4;`;
  - in parsing, `"clue"` → `FRAME_PACING_CLUE`;
  - migration in `applyClueFirstRunDefaults`.
- Modify `res/values/arrays.xml`: first item in names (`@string/pacing_clue`) and in values (`clue`).
- Modify `res/values/strings.xml`: `pacing_clue` = "Clue adaptive (recommended)".
- Modify `res/values-es/strings.xml`: `pacing_clue` = "Clue adaptativo (recomendado)".

**Interfaces it produces:** `PreferenceConfiguration.FRAME_PACING_CLUE` (int 4), stored in `prefs.framePacing`.

- [ ] **Step 1: update the defaults test.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.defaults.ClueDefaultsTest`. Expected: FAIL.
- [ ] **Step 2: change `ClueDefaults`, parsing, the arrays and the strings.**
- [ ] **Step 3: migration.** In `applyClueFirstRunDefaults`, if `!prefs.getBoolean("clue_pacing_v2", false)`:
  - if `frame_pacing` does not exist or equals `"balanced"`, save `"clue"`;
  - save `clue_pacing_v2 = true`.

  An explicit choice of another mode is respected.
- [ ] **Step 4: run the suite.** Expected: PASS.
- [ ] **Step 5: commit.** `feat(h2): Clue adaptive frame pacing option, default and migration`

### Task 3: integrate the presenter into the renderer

**Files:**
- Create `app/src/main/java/com/clue/video/ClueVsyncSource.java` (API 33+): a `Choreographer.VsyncCallback` that re-posts itself on every vsync.
  - Takes the preferred timeline: `getDeadlineNanos()` and `getExpectedPresentationTimeNanos()`.
  - The period is the difference between the first two timelines if there are at least 2; otherwise `0`.
  - Calls `policy.onVsync(...)` and then a recovery `Runnable`.
  - `start()` and `stop()` run on the looper of the existing Choreographer thread.
- Modify `app/src/main/java/com/limelight/binding/video/MediaCodecDecoderRenderer.java`, all of it marked `// CLUE`:
  - `clueMode = prefs.framePacing == FRAME_PACING_CLUE && SDK_INT >= 33`.
  - If the mode is `clue` and the API is below 33, the `FRAME_PACING_BALANCED` path is used in every comparison.
  - `startChoreographerThread()`:
    - in `clueMode` creates the `HandlerThread` with `Process.THREAD_PRIORITY_URGENT_DISPLAY`;
    - starts `ClueVsyncSource` instead of `postFrameCallback`;
    - recovery calls `doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER)`.
  - Renderer thread:
    - `Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)` at the start of `run()`, in all modes;
    - in `clueMode` uses the "non-balanced" branch, which drains the outputs and keeps the newest one;
    - releases with `long t = policy.targetFor(System.nanoTime()); releaseOutputBuffer(lastIndex, t != 0 ? t : System.nanoTime())`;
    - records the trace with `onRelease(pts, System.nanoTime(), t)`.
  - In codec configuration, next to the trace `reset`, call `policy.reset()`.
  - Stop `ClueVsyncSource` where the frame callback is removed today.
  - Overlay: add a line `Clue presenter: buffer %d · edges %d/120 · switches %d` only in `clueMode`.

- [ ] **Step 1: implement `ClueVsyncSource` and the renderer changes.**
- [ ] **Step 2: build and run the suite.** `bash tools/build-install.sh release`. Expected: `Success` and tests PASS.
- [ ] **Step 3: verify on the tablet.** Run `tools/clue-launch-desktop.sh`.
  - The overlay shows the presenter line.
  - Logcat shows `Configuring with format` with no exceptions.
  - Leave and return to the stream 3 times in a row: the stream does not hang.
- [ ] **Step 4: commit.** `feat(h2): release frames at decode-out against Choreographer vsync timelines`

### Task 4: measurement and record

**Files:**
- Create: `docs/measurements/2026-10-19-h2-presenter.md`

- [ ] **Step 1: runs.** 4 runs of 120 s, alternating: `clue`, `balanced`, `balanced`, `clue`.
  - The mode is changed from the Clue UI.
  - Each run: `tools/cadence.sh 120 com.clue.client`, then `tools/pull-traces.sh` and `TraceAnalyze`.
- [ ] **Step 2: acceptance criterion.** The `clue` mode stays as the default only if it meets both conditions:
  - the average complete → screen p50 drops **≥ 5 ms** compared with `balanced`;
  - the average at 1 vsync does not fall more than 1 point compared with `balanced`.

  If it does not meet them, the Task 2 default is reverted to `"balanced"` and the reason is documented.
- [ ] **Step 3: document.** Cadence and per-stage latency table in the same format as the baseline, plus the buffer switches observed.
- [ ] **Step 4: commit.** `docs(measurements): H2 presenter against balanced`
