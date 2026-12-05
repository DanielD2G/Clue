# Clue H0 + H1 — Identity, build and instrumentation: implementation plan

> **For agents:** required sub-skill: use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkboxes (`- [ ]`) for tracking.

**Goal:** turn the Moonlight 12.2 fork into the **Clue** app, installable alongside Moonlight and Artemis, with defaults for the POCO Pad. In addition, every frame, input event and audio anomaly is measured on a single clock, exportable and analyzable on the PC.

**Architecture:**
- New code lives in the Java package `com.clue` (`trace`, `defaults`).
- It hooks into existing upstream points (`MediaCodecDecoderRenderer`, `ControllerHandler`, `Game`, `AndroidAudioRenderer`) with minimal changes, commented `// CLUE:`.
- Traces live in preallocated ring buffers, with no memory allocation on the hot path, and are written to CSV when the session ends.
- Analysis runs on the PC with single-file Java programs.

**Stack:** Android Gradle Plugin 9.4, Gradle 9.7.1, JDK 21 (Temurin), compileSdk 37 / targetSdk 36, NDK 29.0.14206865 (ndk-build), Java 17 in the app, JUnit 4 for the JVM tests, Git Bash for the scripts.

**Spec:** [docs/superpowers/specs/2026-10-19-clue-client-design.md](../specs/2026-10-19-clue-client-design.md). Rules: [AGENTS.md](../../../AGENTS.md).

## Global constraints

- **Identity:**
  - `applicationId` `com.clue.client` (nonRoot flavor) and `com.clue.client.root` (root flavor).
  - In debug, `.debug` suffix and label "Clue (Debug)"; in release, label "Clue", without the `.unofficial` suffix.
- **SDK and NDK:** upstream values are not changed: `minSdk 21`, `compileSdk 37`, `targetSdk 36`, `ndkVersion "29.0.14206865"`. The `namespace` stays `com.limelight`, so the `R` classes don't need to be touched.
- **Factory defaults:** native display resolution, **120 fps**, **80000 kbps**, `balanced` pacing and performance overlay on. They are applied only when the preference does not exist.
- **A single clock:** every trace timestamp is in `CLOCK_MONOTONIC`. In Java that is `System.nanoTime()` and `MotionEvent.getEventTimeNanos()`; in C, `clock_gettime(CLOCK_MONOTONIC)`. moonlight-common-c times (`CLOCK_MONOTONIC_RAW`) are converted in JNI.
- **Hot path without allocations or locks:** trace hooks only write into preallocated arrays.
- **Overhead:** the instrumentation's overhead has to be ≤ 1 % CPU.
- **Compatibility:** works against Vibepollo 2.0.x, Sunshine and Apollo with no changes on the host. moonlight-common-c **is not modified** in this plan.
- **License:** GPL-3.0. `LICENSE.txt` and the visible attribution to Moonlight are kept.
- **Measurement:** runs of ≥ 120 s, with the host in Desktop mode and fullscreen TestUFO. The Artemis baseline is 95–96 % of intervals at 1 vsync and ~13.7 ms from buffer ready to screen.
- **Comments:** in Spanish or English, following the style of the file being touched. New lines in upstream code carry the `// CLUE:` prefix.

## Review focus

1. **Sessions longer than 18 min:** the 131072-frame ring wraps around. It is expected to overwrite the oldest entries, with no exceptions and no mixed-up records. Test in Task 5: `wrapsAroundWithoutMixingFrames`.
2. **Frames without `onFrameRendered`**, because SurfaceFlinger dropped them or the pacer skipped them. They are expected to stay marked as not presented, never paired with another frame's presentation. Tests in Task 5: `unpresentedFramesStayUnpresented` and `ptsMissIsCounted`.
3. **Decoder reset** (resolution change, error, IDR after a reconfiguration). Old PTS values are expected not to be associated with new frames. Test in Task 5: `resetClearsPtsAssociation`.
4. **Storage unavailable** or app closed mid-session. The stream is expected to never go down because of the trace: the write fails silently with a log, and whatever has accumulated is written in `onStop`. Test in Task 9: `writeFailureDoesNotThrow`.
5. **Mixed clocks.** No stage is expected to come out negative. The analyzer counts and reports negative deltas instead of averaging them. Test in Task 11: `negativeDeltasAreReportedNotAveraged`.

---

### Task 1: Toolchain and clean upstream build

**Files:**
- Create: `ClueClient/local.properties` (already ignored by `.gitignore`)
- Create: `ClueClient/docs/BUILD.md`

**Interfaces:**
- Produces: a working build command (`./gradlew :app:assembleNonRootDebug`) and the SDK path the following tasks use.

- [ ] **Step 1: install JDK 21.** Run `winget install --id EclipseAdoptium.Temurin.21.JDK -e`. Verify that `java -version` shows `21.`.
- [ ] **Step 2: install the Android command-line tools** in `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest`, from the official zip at `dl.google.com/android/repository/commandlinetools-win-*_latest.zip`. The zip goes in its own temporary directory.
- [ ] **Step 3: license acceptance. The user does it**, not the agent, because it means accepting the Android SDK terms. Ask them to run:
  ```bash
  "%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
  ```
- [ ] **Step 4: install the packages.**
  ```bash
  sdkmanager "platform-tools" "platforms;android-37" "build-tools;37.0.0" "ndk;29.0.14206865"
  ```
  If `build-tools;37.0.0` does not exist, use the highest 37.x version that `sdkmanager --list` lists.
- [ ] **Step 5: create `ClueClient/local.properties`** with `sdk.dir=C\:\\Users\\Daniel\\AppData\\Local\\Android\\Sdk`.
- [ ] **Step 6: unmodified upstream build.** Run `cd ClueClient && ./gradlew :app:assembleNonRootDebug`. Expected: `BUILD SUCCESSFUL`, and the APK in `app/build/outputs/apk/nonRoot/debug/`.
- [ ] **Step 7: write `docs/BUILD.md`** with steps 1–6, as commands, so the environment can be reproduced.
- [ ] **Step 8: commit.**
  ```bash
  git add ClueClient/docs/BUILD.md
  git commit -m "docs: build toolchain setup for Clue"
  ```

### Task 2: Clue identity, signing and install script

**Files:**
- Modify: `ClueClient/app/build.gradle` (`productFlavors`, `buildTypes`, `defaultConfig` blocks, and a new `signingConfigs`)
- Create: `ClueClient/app/src/main/res/drawable/ic_clue_foreground.xml`, `ClueClient/app/src/main/res/values/ic_clue_background.xml`
- Modify: `ClueClient/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` (and `ic_launcher_round.xml` if it exists), to point to the Clue resources
- Modify: the preferences screen (`ClueClient/app/src/main/res/xml/preferences.xml`), adding the "About Clue" entry
- Create: `ClueClient/.gitignore` with the `keystore.properties` entry, plus `ClueClient/tools/build-install.sh`

**Interfaces:**
- Produces:
  - `tools/build-install.sh [debug|release]`: builds nonRoot, installs with `adb install -r` and shows the package.
  - Packages `com.clue.client` (release) and `com.clue.client.debug` (debug).

- [ ] **Step 1: `app/build.gradle`.**
  - The nonRoot `applicationId` becomes `"com.clue.client"` and the root one `"com.clue.client.root"`.
  - In debug: `resValue` `app_label` "Clue (Debug)" and `app_label_root` "Clue (Root Debug)".
  - In release: `applicationIdSuffix ".unofficial"` is removed (the applicationId was changed, which is what that upstream comment asks for; the comment is kept and a `// CLUE:` line explaining it is added). `app_label` "Clue" and `app_label_root` "Clue (Root)".
  - `versionName "0.1.0"` and `versionCode 1`.
- [ ] **Step 2: signing.** Add `signingConfigs { release { … } }` that reads `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) only if the file exists, and use it in `buildTypes.release`.
  - Generate the local keystore with `keytool -genkeypair -alias clue -keyalg RSA -keysize 4096 -validity 36500`, with a random password generated by the agent.
  - Save it to `ClueClient/clue-release.jks` and save the details in `keystore.properties`. **Both stay out of git**, and the password is not shown in the chat.
- [ ] **Step 3: adaptive icon.** Solid color background `#0F1720` and a vector "C" monogram in the foreground, color `#3DDC97`. The design is left to the implementer, within the 66 dp safe zone.
- [ ] **Step 4: "About Clue" preference**, with no action. The summary reads: "Clue 0.1.0, based on Moonlight 12.2 (GPL-3.0). github.com/DanielD2G/Clue · github.com/moonlight-stream/moonlight-android".
- [ ] **Step 5: `tools/build-install.sh`.** Runs `./gradlew :app:assembleNonRoot<Debug|Release>`, then `"$ADB" install -r <apk>` with `ADB` taken from `$ANDROID_HOME/platform-tools/adb.exe`, or as a fallback `/c/Program Files/DroidScreen/adb/adb.exe`. At the end it prints `pm list packages | grep clue`.
- [ ] **Step 6: verify.**
  - Run `bash tools/build-install.sh release`. Expected: `package:com.clue.client`.
  - Run `adb shell pm list packages | grep -E "limelight|clue"`. Expected: `com.limelight`, `com.limelight.noir` and `com.limelight.perf` are still there, plus `com.clue.client`.
  - The "Clue" icon appears on the tablet.
- [ ] **Step 7: commit.**
  ```bash
  git add ClueClient/app/build.gradle ClueClient/app/src/main/res ClueClient/.gitignore ClueClient/tools/build-install.sh
  git commit -m "feat(h0): Clue identity, package id, icon, about entry and release signing"
  ```

### Task 3: Factory defaults for the reference hardware

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/defaults/ClueDefaults.java`
- Modify: `ClueClient/app/src/main/java/com/limelight/preferences/PreferenceConfiguration.java` (`DEFAULT_*` constants at lines ~72–103 and preference reading)
- Modify: `ClueClient/app/build.gradle`, adding `testImplementation 'junit:junit:4.13.2'`
- Test: `ClueClient/app/src/test/java/com/clue/defaults/ClueDefaultsTest.java`

**Interfaces:**
- Produces: final class `com.clue.defaults.ClueDefaults` with:
  - `static final String FPS = "120"`
  - `static final int BITRATE_KBPS = 80000`
  - `static final String FRAME_PACING = "balanced"`
  - `static final boolean PERF_OVERLAY = true`
  - `static String nativeResolution(int displayWidth, int displayHeight)`: returns `"<long side>x<short side>"`. For example, `nativeResolution(1600, 2560)` returns `"2560x1600"`.

- [ ] **Step 1: failing test.**
  ```java
  @Test public void nativeResolutionIsLandscape() {
      assertEquals("2560x1600", ClueDefaults.nativeResolution(1600, 2560));
      assertEquals("2560x1600", ClueDefaults.nativeResolution(2560, 1600));
  }
  @Test public void referenceDefaults() {
      assertEquals("120", ClueDefaults.FPS);
      assertEquals(80000, ClueDefaults.BITRATE_KBPS);
      assertEquals("balanced", ClueDefaults.FRAME_PACING);
      assertTrue(ClueDefaults.PERF_OVERLAY);
  }
  ```
- [ ] **Step 2: run it.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.defaults.ClueDefaultsTest`. Expected: FAIL, because `ClueDefaults` does not exist.
- [ ] **Step 3: implement `ClueDefaults`.** Then, in `PreferenceConfiguration`:
  - `DEFAULT_FPS = ClueDefaults.FPS`, `DEFAULT_FRAME_PACING = ClueDefaults.FRAME_PACING` and `DEFAULT_ENABLE_PERF_OVERLAY = ClueDefaults.PERF_OVERLAY`.
  - If `RESOLUTION_PREF_STRING` does not exist, use `ClueDefaults.nativeResolution` with the actual display dimensions.
  - If the bitrate preference does not exist, use `ClueDefaults.BITRATE_KBPS` instead of `getDefaultBitrate`.
- [ ] **Step 4: tests and verification.** Run the Step 2 test. Expected: PASS. Then `bash tools/build-install.sh release`, clear the app data (`adb shell pm clear com.clue.client`) and open the settings: they have to show 2560×1600 (native), 120 FPS, 80 Mbps, "Equilibrado" (Balanced) and stats on.
- [ ] **Step 5: commit.** `git commit -m "feat(h0): reference-hardware factory defaults"`.

### Task 4: A single clock (conversion in JNI)

**Files:**
- Modify: `ClueClient/app/src/main/jni/moonlight-core/callbacks.c`, in the function that calls `bridgeDrSubmitDecodeUnit`

**Interfaces:**
- Produces: `receiveTimeUs` and `enqueueTimeUs` that reach `MediaCodecDecoderRenderer.submitDecodeUnit` already in **`CLOCK_MONOTONIC` µs**, comparable with `System.nanoTime() / 1000`.

- [ ] **Step 1: add `static uint64_t clueRawToMonoUs(uint64_t rawUs)` in `callbacks.c`.**
  - It reads `CLOCK_MONOTONIC` and `CLOCK_MONOTONIC_RAW` with `clock_gettime`, computes `offsetUs = mono − raw` on every call (no cache, to follow the drift) and returns `rawUs + offsetUs`.
  - It is applied to `receiveTimeUs` and `enqueueTimeUs` before passing them to Java.
- [ ] **Step 2: verify on the device.**
  - Temporarily add a `LimeLog` once per second in `submitDecodeUnit` with `System.nanoTime()/1000 − enqueueTimeUs`.
  - With a 120 fps stream, the values have to stay between 0 and 50000 µs, always positive.
  - Command: `adb logcat -s com.limelight.LimeLog:I | grep CLUE-CLOCK`.
  - Remove the log afterwards.
- [ ] **Step 3: commit.** `git commit -m "feat(h1): convert common-c timestamps to CLOCK_MONOTONIC in JNI"`.

### Task 5: Frame log (`FrameTrace`)

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/FrameTrace.java`
- Test: `ClueClient/app/src/test/java/com/clue/trace/FrameTraceTest.java`

**Interfaces:**
- Produces `com.clue.trace.FrameTrace`. It is struct-of-arrays with power-of-2 capacity and lock-free writes. On arm64 `long` writes are atomic; races when reading during the session are accepted, because they only affect the overlay.
  - `FrameTrace(int capacityPow2)`. App default: `1 << 17`.
  - `void onReceived(int frameNumber, long firstPacketUs, long completeUs, int hostLatency01ms)`
  - `void onDecodeInput(int frameNumber, long ptsUs, long tNs)`
  - `void onDecodeOutput(long ptsUs, long tNs)`
  - `void onRelease(long ptsUs, long tNs, long targetVsyncNs)`, where `targetVsyncNs = 0` if unknown.
  - `void onPresented(long ptsUs, long presentNs)`
  - `void reset()`: called when the decoder is recreated.
  - `long ptsMisses()`: number of PTS lookups that found no frame.
  - `int size()`: frames recorded, up to the capacity.
  - `void forEach(FrameVisitor v)`, from oldest to newest, with `interface FrameVisitor { void visit(int frameNumber, long firstPacketUs, long completeUs, int hostLatency01ms, long decodeInNs, long decodeOutNs, long releaseNs, long targetVsyncNs, long presentNs); }`. Fields with no data are `0`.
- PTS association searches backwards from the last `onDecodeInput`, at most **16 slots**. If it does not find the PTS, it increments `ptsMisses()` and writes nothing.

- [ ] **Step 1: failing tests.**
  - `recordsAllStagesInOrder`: a frame goes through the five stages and `forEach` returns the exact values that were passed in.
  - `wrapsAroundWithoutMixingFrames`: with capacity 8 and 20 frames, `size()==8` and the visited frameNumbers are 12..19.
  - `unpresentedFramesStayUnpresented`: if frame 2 is presented and frame 1 is not, frame 1 keeps `presentNs==0`.
  - `ptsMissIsCounted`: `onPresented` with an unknown PTS makes `ptsMisses()==1`, and no frame changes.
  - `resetClearsPtsAssociation`: after `reset()`, an `onDecodeOutput` with a PTS from before the reset is a miss.
- [ ] **Step 2: run them.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.trace.FrameTraceTest`. Expected: FAIL.
- [ ] **Step 3: implement `FrameTrace`**, per the interface above.
- [ ] **Step 4: run the tests.** Expected: PASS.
- [ ] **Step 5: commit.** `git commit -m "feat(h1): lock-free per-frame trace ring"`.

### Task 6: Hook `FrameTrace` into the video pipeline

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/TraceSession.java`
- Modify: `ClueClient/app/src/main/java/com/limelight/binding/video/MediaCodecDecoderRenderer.java`
  - `USE_FRAME_RENDER_TIME`, lines ~42–43 and ~660–672
  - `submitDecodeUnit`, ~1346
  - `queueInputBuffer`, ~1287
  - output and release, ~1015–1110
- Modify: `ClueClient/app/src/main/java/com/limelight/Game.java` (connection start and end)

**Interfaces:**
- Consumes: `FrameTrace` (Task 5) and the `CLOCK_MONOTONIC` times (Task 4).
- Produces `com.clue.trace.TraceSession`:
  - `static TraceSession start(Context ctx)`
  - `static TraceSession current()`, which returns null if there is no session
  - `FrameTrace frames()`
  - `InputTrace input()` (Task 7)
  - `SessionCounters counters()` (Task 8)
  - `void stop()`

- [ ] **Step 1: create `TraceSession`.** At first it only contains `frames()`. `input()` and `counters()` are added in Tasks 7 and 8.
- [ ] **Step 2: hooks in `MediaCodecDecoderRenderer`.**
  - `onReceived`, at the start of `submitDecodeUnit`.
  - `onDecodeInput`, right before `queueInputBuffer`, with the PTS passed to that call.
  - `onDecodeOutput`, when each output buffer is obtained.
  - `onRelease`, on each `releaseOutputBuffer`. It goes with the release timestamp when the timestamp variant is used, or with 0.
  - `reset`, when the decoder is (re)configured.
  - `USE_FRAME_RENDER_TIME` becomes `true`, and the `OnFrameRenderedListener` calls `onPresented(presentationTimeUs, nanoTime)` with the `nanoTime` the callback delivers.
- [ ] **Step 3: session in `Game`.** `TraceSession.start` when the stream starts and `stop` when it ends.
- [ ] **Step 4: verify on the device.**
  - Run a 60 s stream with TestUFO, against Vibepollo, in Desktop mode.
  - Temporarily leave a log at the end showing `size()`, `ptsMisses()` and the number of frames with `presentNs>0`.
  - Expected: `size()≈7200`, `ptsMisses()==0` and ≥ 95 % of frames presented.
- [ ] **Step 5: commit.** `git commit -m "feat(h1): trace every frame through receive, decode, release and present"`.

### Task 7: Input log (`InputTrace`)

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/InputTrace.java`
- Test: `ClueClient/app/src/test/java/com/clue/trace/InputTraceTest.java`
- Modify:
  - `ClueClient/app/src/main/java/com/limelight/binding/input/ControllerHandler.java`, at the points that call `conn.sendControllerInput` (lines ~422, ~1307 and ~1311)
  - `ClueClient/app/src/main/java/com/limelight/Game.java`, in the keyboard, mouse and touch handlers

**Interfaces:**
- Produces `com.clue.trace.InputTrace`:
  - `static final byte GAMEPAD=1, MOUSE=2, KEYBOARD=3, TOUCH=4`
  - `InputTrace(int capacityPow2)`. Default: `1 << 16`.
  - `int onEvent(byte type, long eventNs)`: returns the slot.
  - `void onSent(int slot, long sentNs)`
  - `int size()`
  - `void forEach(InputVisitor v)`, with `interface InputVisitor { void visit(byte type, long eventNs, long sentNs); }`
- **Definition of "sent":** the moment `conn.sendControllerInput` (or the equivalent keyboard, mouse or touch call) **returns**, that is, when the event has been queued in moonlight-common-c. The actual time it goes out on the wire is measured in H3, once common-c is vendored.
- `eventNs` is `InputEvent.getEventTimeNanos()`, available on API ≥ 34. On earlier versions, `getEventTime() * 1_000_000L`.

- [ ] **Step 1: failing tests.**
  - `pairsEventWithSend`: `onEvent` followed by `onSent` on the same slot, and `forEach` returns the pair.
  - `unsentEventKeepsZero`: an event without `onSent` keeps `sentNs == 0`.
  - `wrapsAround`: with capacity 4 and 6 events, only the last 4 remain.
- [ ] **Step 2: run them.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.trace.InputTraceTest`. Expected: FAIL.
- [ ] **Step 3: implement `InputTrace`.** Add `input()` to `TraceSession`.
- [ ] **Step 4: hook up the hooks.** In `ControllerHandler`'s `GenericControllerContext`, store `int pendingTraceSlot` (−1 when there is no event) taken from the current `InputEvent`, and call `onSent` after each `sendControllerInput`. Same for keyboard, mouse and touch in `Game`.
- [ ] **Step 5: run the tests.** Expected: PASS. On the device, with a controller connected for 30 s, the records have to have `sentNs ≥ eventNs` in every case.
- [ ] **Step 6: commit.** `git commit -m "feat(h1): trace input event-to-send for gamepad, mouse, keyboard and touch"`.

### Task 8: Audio and session counters

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/SessionCounters.java`
- Modify: `ClueClient/app/src/main/java/com/limelight/binding/audio/AndroidAudioRenderer.java`, in the "Too much pending audio data" branch (lines ~188–200)

**Interfaces:**
- Produces `com.clue.trace.SessionCounters`, with `AtomicLong` fields:
  - `audioPacketsDropped`
  - `audioUnderruns`: `AudioTrack.getUnderrunCount()` on close
  - `audioPacketsPlayed`
- Add `counters()` to `TraceSession`.

- [ ] **Step 1: increment the counters.** `audioPacketsDropped` in the drop branch, `audioPacketsPlayed` on each successful `write`, and `audioUnderruns` when the `AudioTrack` is closed.
- [ ] **Step 2: verify on the device.** In a 2 min stream with audio, `audioPacketsPlayed` has to be ≈ 24000 (5 ms packets) and `audioPacketsDropped` has to match the number of "Too much pending audio data" lines in logcat.
- [ ] **Step 3: commit.** `git commit -m "feat(h1): audio drop and underrun counters"`.

### Task 9: Trace writing and download

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/TraceWriter.java`
- Test: `ClueClient/app/src/test/java/com/clue/trace/TraceWriterTest.java`
- Create: `ClueClient/tools/pull-traces.sh`

**Interfaces:**
- Produces: `static boolean TraceWriter.write(TraceSession s, File dir, Map<String,String> meta)`. It writes:
  - `frames.csv`, with the columns `frame,firstPacketUs,completeUs,hostLatency01ms,decodeInNs,decodeOutNs,releaseNs,targetVsyncNs,presentNs`;
  - `input.csv`, with the columns `type,eventNs,sentNs`;
  - `summary.txt`, with `key=value`: the contents of `meta`, the session counters, `ptsMisses`, and the model, resolution, fps, bitrate and pacing.
  - Returns `false` if anything fails. **It never throws exceptions.**
- `meta` is built by `TraceSession.stop()`. The directory is `getExternalFilesDir("traces")/<yyyyMMdd-HHmmss>/`, and the write runs on a background thread.
- `tools/pull-traces.sh [destination]` copies `/sdcard/Android/data/com.clue.client/files/traces/` to `destination`. The default is `../traces`, outside git.

- [ ] **Step 1: failing tests.**
  - `writesHeadersAndRows`: with 2 frames and 1 event, the CSVs have exactly the headers above and 2 and 1 rows.
  - `writeFailureDoesNotThrow`: if `dir` is a file and not a directory, it returns `false` without throwing exceptions.
- [ ] **Step 2: run them.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.trace.TraceWriterTest`. Expected: FAIL.
- [ ] **Step 3: implement `TraceWriter`.** Call it from `TraceSession.stop()` and also from `Game.onStop`, to cover the app being closed.
- [ ] **Step 4: run the tests.** Expected: PASS. On the device, after a stream, `bash tools/pull-traces.sh` has to download a folder with the 3 files.
- [ ] **Step 5: commit.** `git commit -m "feat(h1): export traces to CSV and pull script"`.

### Task 10: Stats in the overlay

**Files:**
- Create: `ClueClient/app/src/main/java/com/clue/trace/TraceStats.java`
- Test: `ClueClient/app/src/test/java/com/clue/trace/TraceStatsTest.java`
- Modify: `ClueClient/app/src/main/java/com/limelight/binding/video/MediaCodecDecoderRenderer.java`, where the overlay text is built (lines ~1392–1410)

**Interfaces:**
- Produces `com.clue.trace.TraceStats`, with preallocated `long[]` and no memory allocation per call:
  - `TraceStats(int window)`. The app uses `window = 240`, that is, 2 s at 120 fps.
  - `void compute(FrameTrace ft, InputTrace it, long vsyncNs)`
  - `p50`/`p99` getters in ms for these stages:
    - `netAssembly`: `completeUs − firstPacketUs`
    - `decode`: `decodeOutNs − decodeInNs`
    - `toPresent`: `presentNs − completeUs×1000`
    - `inputSend`: `sentNs − eventNs`
  - `repeatedPct`: percentage of presentation intervals with ≥ 1.5×vsync.
  - `unpresentedPct`.
- The percentile is computed with *nearest-rank* over the valid values (> 0) in the window.

- [ ] **Step 1: failing tests.**
  - `percentilesNearestRank`: with values 1..100 ms, p50 = 50 and p99 = 99.
  - `repeatedCountsDoubleIntervals`: with presentations every 8.333 ms and one of 16.67 ms, the result is `repeatedPct` ≈ 1/N·100.
  - `ignoresMissingStages`: frames with `presentNs==0` do not go into `toPresent`.
- [ ] **Step 2: run them.** `./gradlew :app:testNonRootDebugUnitTest --tests com.clue.trace.TraceStatsTest`. Expected: FAIL.
- [ ] **Step 3: implement `TraceStats`.** Add three lines to the existing overlay, with `compute` once per overlay update (not per frame):
  - `Clue net+assembly p50/p99 · decode p50/p99 · to screen p50/p99`
  - `Repeated X% · not presented Y% · audio dropped N`
  - `Input→send p50/p99`
- [ ] **Step 4: run the tests.** Expected: PASS. On the device, the overlay has to show the three lines with plausible values.
- [ ] **Step 5: commit.** `git commit -m "feat(h1): Clue latency and cadence lines in the performance overlay"`.

### Task 11: PC analysis tools and Clue baseline

**Files:**
- Create: `ClueClient/tools/TraceAnalyze.java`, a single-file Java program (`java tools/TraceAnalyze.java <folder>`)
- Create: `ClueClient/tools/cadence.sh`. It samples `dumpsys SurfaceFlinger --frametimeline -all` for N seconds, for the `SurfaceView[com.clue.client…]` layer, and prints the percentage of intervals at 1, 2 and 3+ vsync. It is the versioned version of the measurement scripts used in the tests.
- Create: `ClueClient/docs/measurements/README.md` (protocol) and `ClueClient/docs/measurements/2026-10-xx-baseline-clue-0.1.md` (results)

**Interfaces:**
- Consumes: the files from Task 9.
- Produces: a table per stage (n, p50, p95, p99 and max, in ms), with the cadence from `presentNs` (percentage of 1x, 2x and 3+ vsync), input→send and the counters. Negative deltas are counted and listed separately.

- [ ] **Step 1: analyzer test.** In `TraceAnalyze.java`, a `main` with the `--selftest` argument that builds an in-memory CSV with known deltas (including a negative one) and checks two things:
  - `negativeDeltasAreReportedNotAveraged`: the negative one shows up in the `negative=1` counter and does not go into the percentiles.
  - The p50 values match the expected values.

  Run `java tools/TraceAnalyze.java --selftest`. Expected: `SELFTEST OK`.
- [ ] **Step 2: implement the analysis** on real folders.
- [ ] **Step 3: write `docs/measurements/README.md`.**
  - Vibepollo 2.0.x host in Desktop mode, with P4 + AQ + split-frame.
  - Fullscreen TestUFO.
  - Runs of ≥ 120 s, alternating A/B.
  - Use `tools/cadence.sh` and `tools/TraceAnalyze.java`.
- [ ] **Step 4: baseline.** With Clue 0.1 (Task 3 defaults), do 2 runs of 120 s. In the results document record:
  - the cadence from `cadence.sh`, to compare with Artemis (95–96 % at 1 vsync);
  - the `TraceAnalyze` table;
  - the CPU overhead: `adb shell top -n 5 -p <pid>`, with and without tracing; for this, add a `clue_trace_enabled` preference switch in `TraceSession`, `true` by default.

  Verify that the overhead is ≤ 1 %.
- [ ] **Step 5: commit and push.**
  ```bash
  git add ClueClient/tools ClueClient/docs/measurements
  git commit -m "feat(h1): trace analyzer, cadence tool and Clue 0.1 baseline"
  git push origin main
  ```

---

## Outside this plan (they continue in their own plans)

- **H2:** vsync-aligned presenter with adaptive buffer.
- **H3:** AC_VO input priority, unreliable sending with redundancy, controller link detection and button → screen test. moonlight-common-c has to be vendored as a subtree first.
- **H4:** audio with AAudio.
- **H5:** client-side network.
- **H6:** `x-clue-` extension negotiation.
