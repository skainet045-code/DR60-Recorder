# Ghost Hunter Stability Audit Implementation Plan

> Inline execution, task-by-task verification and TDD.

**Goal:** Implement the requested audio, storage, state, sensor, diagnostics, UI, localization and lifecycle corrections without replacing the existing single-Activity Android Views app.

**Architecture:** Keep MainActivity and existing custom Views. Extract a pure JVM RecordingFileStore, expose testable IMA WAV writer/reader internals, and use one MutableStateFlow<File?> as the selected-recording source of truth. Preserve folders A–D and IMA ADPCM.

**Tech Stack:** Kotlin, Android Views, Android SDK 35, CameraX 1.5.3, JUnit 4.

**Spec:** docs/superpowers/specs/2027-01-01-ghost-hunter-stability-design.md

## Global Constraints
- Keep minSdk 26, targetSdk 35, compileSdk 35, Java/Kotlin 17.
- Keep audio capture mono PCM16 at the negotiated actual input rate.
- SP output 6,000 Hz; LP output 4,000 Hz; WIDE capture requested at 48,000 Hz and WAV output at 24,000 Hz.
- Preserve IMA ADPCM WAV and folders A–D.
- Preserve the retro DR-60 interface and existing sonar/magnetic detection thresholds.
- Do not infer paranormal meaning from audio or magnetic anomalies.

## Review Focus
- Short recordings and final partially-filled ADPCM blocks must retain the exact decoded sample count.
- A non-48 kHz capture route must not be processed as if it were 48 kHz.
- Simultaneous manual and automatic file allocation must not overwrite data.
- Backgrounding while recording, playing, scanning or using CameraX must release active resources.
- Switching folders during/after playback must not retain stale timer, seek or selected-file UI.

---

### Task 1: WAV correctness and recording file store
**Files:** Create app/src/main/java/com/retro/dr60/RecordingFileStore.kt, app/src/test/java/com/retro/dr60/RecordingFileStoreTest.kt, app/src/test/java/com/retro/dr60/ImaAdpcmWaveTest.kt. Modify MainActivity.kt, app/build.gradle and .github/workflows/build.yml.
**Interfaces:** RecordingFileStore(root: File).filesInFolder(folder: String): List<File>; RecordingFileStore(root: File).createNextFile(folder: String): File, using createNewFile() atomically. ImaAdpcmWaveWriter and ImaAdpcmWaveReader become internal for same-package JVM tests.
- [ ] Add JUnit 4 and workflow task to run testDebugUnitTest before assembleDebug.
- [ ] Test round-trip five-second clips at 4,000, 6,000 and 24,000 Hz: fact/sample count, sample-rate header and block-derived file size. Test same numbers in distinct folders and collision-safe allocation.
- [ ] Run tests against current implementation; make visibility/helper changes only where needed.
- [ ] Integrate the store with all manual and auto-capture file creation; snapshot the active folder when recording begins.
- [ ] Verify unit tests and assembleDebug.

### Task 2: Selected recording and playback controls
**Files:** Modify MainActivity.kt and app/build.gradle only if a dependency is required.
- [ ] Replace the duplicate mutable file reference with a StateFlow-backed selected recording property.
- [ ] On folder/file changes reset recorded time, playback position, sample count, seek bar, play status and LCD file number coherently.
- [ ] Add bottom Play/Pause and elapsed/total time beside PLAYBACK POSITION.
- [ ] Verify folder switch, select, play, pause, stop and delete paths all update the same selected recording state.

### Task 3: Sensor scan and diagnostics
**Files:** Modify MainActivity.kt.
- [ ] START SCAN registers sensors and starts live monitoring without starting 20-second calibration.
- [ ] Seed a provisional baseline only on the first magnetic sample; explicit CALIBRATE alone starts the 20-second averaging.
- [ ] Defer stale-sensor warning for a 3-second startup grace period.
- [ ] Format sensitivity/SPL values <= -1000f or non-finite as Unknown / Not reported by hardware.
- [ ] Verify sensor start, first sample, calibration and delayed-sample behavior by inspection and compile.

### Task 4: Camera, HOLD, battery, lifecycle and notifications
**Files:** Modify MainActivity.kt.
- [ ] Clear/hide the actual PreviewView on CAM OFF and restore it on CAM ON.
- [ ] Make LCD HOLD area touch-interactive and guard REC, STOP, ERASE and folder buttons while held.
- [ ] Render actual battery percentage, with unknown fallback.
- [ ] Stop recording/playback, unregister sensors and stop CameraX in onStop; retain idempotent onDestroy cleanup.
- [ ] Use a single cancel-and-replace Toast.
- [ ] Make buttons single-line with constrained padding; increase lower scroll padding.

### Task 5: Localization
**Files:** Create app/src/main/res/values/strings.xml and app/src/main/res/values-ru/strings.xml; modify MainActivity.kt.
- [ ] Replace existing Russian UI/toast/delete strings with resources.
- [ ] Add English defaults and Russian translations, including string format placeholders.
- [ ] Keep audio disclaimer: Filtering can reveal details, but cannot prove a sound is a voice.
- [ ] Verify XML well-formedness and assembleDebug.

### Task 6: Final verification
- [ ] Run gradle --no-daemon testDebugUnitTest assembleDebug on the audit branch.
- [ ] Inspect Actions logs/artifact and review final diffs for unintended changes.