# Clue H3 — input, controllers first: implementation plan

> **For agents:** REQUIRED SUB-SKILL: use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkboxes (`- [ ]`).

**Goal:** measure end-to-end input latency (button → screen) and bring it down, starting with the leg that is not measured today: from the event to the packet on the air.

**Architecture:**
- Measure before changing anything:
  - native timestamps when the packet leaves through the socket;
  - an automatic button → screen test mode, with no camera.
- Each send-path change goes in only if it lowers those metrics:
  - high-priority send thread;
  - immediate send of the controller;
  - unreliable controller state with redundancy.

**Stack:** C (moonlight-common-c, JNI), Java, JUnit 4, an HTML page on the host.

**Spec:** [`docs/superpowers/specs/2026-10-19-clue-client-design.md`](../specs/2026-10-19-clue-client-design.md) §H3.

## Corrections to the spec (verified in the code on 2026-10-19)

- **AC_VO is already done upstream.**
  - `ControlStream.c:1785` enables `ENET_SOCKOPT_QOS`, which in `enet/unix.c` sets DSCP EF + ECT(1) (`IP_TOS`) and `SO_PRIORITY` 6.
  - It is only disabled if 3 consecutive connection attempts get no response.
  - So point 1 of §H3 is **verified**, not implemented.
  - What remains is to confirm in a capture that the marking arrives: Task 1, verification step.
- **Hosts already accept unreliable packets** on the control channel: batchable touch travels with flags 0 (`InputStream.c:1349`).
- **Current path of a controller event:**
  1. `onKey`/`onGenericMotion` on the UI thread;
  2. `ControllerHandler`;
  3. JNI `LiSendMultiControllerEvent`, which queues it or merges it into the pending packet (`InputStream.c:1040-1100`);
  4. the `InputSend` thread, at default priority (`InputStream.c:665`);
  5. `sendMessageEnet`, reliable, with a wait of up to 10 ms per packet (`ControlStream.c:772-795`).

## Out of scope for this plan

- Detecting the controller link (USB, BT or 2.4 GHz, and its report rate), point 4 of §H3. It is UI and gets planned separately, once there are numbers from this plan.
- The `x-clue-` extensions with the host.

## Global constraints

- **Hosts:** Clue keeps working against stock Sunshine, Apollo and Vibepollo. Nothing breaks the protocol.
- **Hot path:** hot-path instrumentation does not allocate memory or block. The rings are preallocated and lock-free.
- **Test mode:** may allocate memory (PixelCopy), but only runs if requested through a launch extra.
- **Upstream code:** contained changes, marked `// CLUE` in Java and `/* CLUE */` in C.
- **Measurement:** no send-path change goes in without lowering the median or the p99 of button → screen, or of event → air, compared with the Task 3 baseline. Same protocol, alternating runs.
- **Tests:** `./gradlew :app:testNonRootDebugUnitTest`. Build and install: `bash tools/build-install.sh release`.
- **Tablet:** on a wall charger and above 30 % battery for measuring (see `docs/measurements/README.md`).

## Review Focus

1. **Several controllers at once:** each one has its own channel and pending packet, and one controller's immediate send or resends cannot overwrite another's state. Native test `multipleControllersKeepIndependentState` (Task 5).
2. **Loss of an unreliable packet carrying a button change:** the host has to see the button pressed even if a datagram is lost, thanks to redundancy. Verified in Task 5 with injected loss (`tc` is not available on Android without root; a deterministic 10 % drop in test mode is used instead).
3. **Stream disconnect or reconnect with test mode active:** the mode stops and leaves no threads alive. Manual verification in Task 2.
4. **GFE hosts (not Sunshine):** `sendMessageEnet` forces reliable packets (`ControlStream.c:699`). The unreliable path has to respect that. Checked in the Task 5 diff.
5. **Relative mouse and keyboard:** no change in behavior except for the thread priority. The mouse's 1 ms batching is kept.

---

### Task 1: native "on the air" timestamps for input

**Files:**
- Create `app/src/main/jni/moonlight-core/clue_input_trace.c` and `.h`: a lock-free native ring of 4096 entries `{type, enqueueNs, wireNs}` with `CLOCK_MONOTONIC`. Types: 1 controller, 2 mouse, 3 keyboard, 4 touch.
- Modify `moonlight-common-c/src/InputStream.c`:
  - stamp `enqueueNs` when creating or merging the holder;
  - stamp `wireNs` in `inputSendThreadProc` after `sendInputPacket` returns successfully.

  In a merged packet, `enqueueNs` is the **first** merged event: that is the worst case.
- Modify `simplejni.c` and `MoonBridge.java`: `static native int clueDrainInputWire(long[] out)`, which copies up to `out.length / 3` entries and returns how many.
- Modify `com/clue/trace/TraceSession.java` and `TraceWriter.java`:
  - when the session closes, drain to `inputwire.csv` (`type,enqueueNs,wireNs`);
  - in the overlay, "Input→air p50/p99".
- Test: `app/src/test/java/com/clue/trace/TraceWriterTest.java`, with a new case `writesInputWireCsv`.

- [ ] **Step 1:** test `writesInputWireCsv`. With `TraceWriter.writeInputWire(long[] rows, int n, File dir)` and 2 rows `{1, 100, 250}`, `{2, 300, 310}`, the file has the header `type,enqueueNs,wireNs` and those rows. Run it: FAIL.
- [ ] **Step 2:** implement the native ring, the timestamps, the JNI and the writer. The test passes and so does the full suite.
- [ ] **Step 3: verify on the tablet.**
  - With a controller connected, 30 s of moving sticks and pressing buttons.
  - Expected: `inputwire.csv` with more than 1000 rows, `wireNs ≥ enqueueNs` in 100 % of rows, and the overlay line visible.
  - On the PC, a capture with `pktmon` or Wireshark shows DSCP 46 on the UDP packets of the control port (47999). Note the result in the measurement document.
- [ ] **Step 4: commit.** `feat(h3): native enqueue-to-wire timestamps for input packets`

### Task 2: button → screen test mode

**Files:**
- Create `tools/host/gamepad-photon.html`.
  - Full-screen page that reads the Gamepad API on every `requestAnimationFrame`.
  - Paints a 256×256 px square in the top left: white if button 0 (A) is pressed on any controller, black if not.
  - Shows the press counter in small text.
- Create `app/src/main/java/com/clue/input/PhotonTest.java`:
  - activated with the launch extra `clue_photon_test=<n>`, read in `Game.onCreate`;
  - 3 s after the first frame, if there is no virtual controller, registers controller 0 with `LiSendControllerArrivalEvent`;
  - repeats n times, every 400 ms: records `t0 = System.nanoTime()`, sends A pressed, releases it after 100 ms;
  - between presses, on every vsync, reads with `PixelCopy` (SurfaceView → 16×16 bitmap from the center of the square);
  - records `t1` = the `expectedPresentationTime` of the first frame with luminance > 0.5, and discards presses with no change within 200 ms;
  - writes `photon.csv` (`pressNs,detectNs`) to the trace folder and logs `ClueTrace photon n=… p50=… p99=…`.
- Create `tools/photon.sh [n=100]`: launches with the extra, waits, pulls `photon.csv` and prints p50/p95/p99.
- Test: `app/src/test/java/com/clue/input/PhotonStatsTest.java`, with a case `percentilesIgnoreMisses`. `PhotonTest.stats(long[] press, long[] detect)` with one detect = 0 gives n = 2 and the correct p50.

- [ ] **Step 1:** `stats` test. Run it: FAIL.
- [ ] **Step 2:** implement `PhotonTest`, the page and the script. The test passes.
- [ ] **Step 3: verify on the tablet.**
  - With the page open on the host, `tools/photon.sh 50`.
  - Expected: n ≥ 45 detections and values between 20 and 150 ms.
  - Leave the stream halfway through the test: no `PhotonTest` thread remains (`adb shell ps -T`).
- [ ] **Step 4: commit.** `feat(h3): automatic button-to-photon test mode`

### Task 3: input baseline

- [ ] **Step 1:** 3 runs of `tools/photon.sh 100` and 3 sessions of 30 s with a controller for `inputwire.csv`. Pacing: Clue adaptive.
- [ ] **Step 2:** write `docs/measurements/2026-10-19-h3-input-baseline.md` with:
  - button → screen p50/p95/p99;
  - event → JNI (existing Java trace);
  - queued → air (Task 1), per type.
- [ ] **Step 3: commit.** `docs(measurements): H3 input baseline`

### Task 4: high-priority send thread

**Files:** `moonlight-common-c/src/InputStream.c`, at the start of `inputSendThreadProc`: `setpriority(PRIO_PROCESS, 0, -10)` under `#ifdef __ANDROID__`. It uses the same nice value as `THREAD_PRIORITY_URGENT_AUDIO`; no permission needed.

- [ ] **Step 1:** implement and measure with 3 queued → air runs.
- [ ] **Step 2:** if the queued → air p99 does not drop, revert and record the ruling. If it drops, commit `perf(h3): input send thread at urgent priority` with the numbers.

### Task 5: unreliable controller state, with redundancy and no wait

**Files:**
- Modify `moonlight-common-c/src/InputStream.c`, where the controller packet is built (`:1073-1076`):
  - with a Sunshine host (`IS_SUNSHINE()`) the flag becomes `ENET_PACKET_FLAG_UNSEQUENCED`, the same one touch uses;
  - with GFE it stays reliable.
- **Redundancy:** if the packet changes `buttonFlags` relative to the last one sent for that controller, a second identical copy is queued. In addition, while there is active input (last change less than 500 ms ago), the send thread resends each controller's last state every 4 ms. That is the spec's starting figure.
- **No wait:** `sendMessageEnet` already does not wait on unreliable packets (the 10 ms wait only applies to reliable ones, `ControlStream.c:776`). No change needed; verify it in the diff.
- Create `app/src/main/jni/moonlight-core/test/` with a host-side native test of the redundancy logic, extracted to `clue_redundancy.c` as a pure function: given `(lastButtons, newButtons, lastSendNs, nowNs)`, it returns how many copies to send and whether a resend is due. Built and run with `tools/native-test.sh` (NDK gcc or clang for the host).
  - `buttonChangeSendsTwoCopies`
  - `axisOnlyChangeSendsOneCopy`
  - `idleStateResendsEvery4msWhileActive`
  - `noResendAfter500msIdle`
  - `multipleControllersKeepIndependentState` (per-controller state in an array indexed by controller number)

- [ ] **Step 1:** native tests. Run them: FAIL.
- [ ] **Step 2:** implement `clue_redundancy.c` and integrate it into `InputStream.c`. The tests pass.
- [ ] **Step 3:** verify against Vibepollo that the controller works and that, with a deterministic 10 % drop (`clue_drop_test` in test mode), no press is lost in `photon.sh 100`.
- [ ] **Step 4:** measure with 3 runs of button → screen and queued → air against the baseline. If the median and the p99 do not drop, revert and record the ruling.
- [ ] **Step 5: commit.** `perf(h3): unreliable controller state with redundancy`

### Task 6: immediate controller send

**Files:** `moonlight-common-c/src/InputStream.c`. In `LiSendMultiControllerEvent`, with a Sunshine host, the controller's unreliable packet is sent on the calling thread (`sendInputPacket` under `enetMutex`), without going through the queue or the `InputSend` thread. Mouse and keyboard stay as they are.

- [ ] **Step 1:** implement and measure queued → air and button → screen. The Task 5 native tests still pass.
- [ ] **Step 2:** if it does not drop, revert and record the ruling. If it drops, commit `perf(h3): send controller state on the caller thread`.

### Task 7: record

- [ ] **Step 1:** `docs/measurements/2026-10-19-h3-input.md` with the table baseline → each change that stayed, and the discarded ones with their reason.
- [ ] **Step 2: commit.** `docs(measurements): H3 input results`
