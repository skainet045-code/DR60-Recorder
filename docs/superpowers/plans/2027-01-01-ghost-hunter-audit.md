# Ghost Hunter Audit Fixes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Correct the Ghost Hunter recorder's WAV accounting, file allocation, playback state, sensor startup, UI behavior and resource lifecycle without redesigning the app.

**Architecture:** Keep the existing single Kotlin Activity and programmatic Views. Add focused storage/WAV helpers, a StateFlow for the selected track, localized operational strings and explicit lifecycle cleanup.

**Tech Stack:** Kotlin 2.0.21, Android SDK 35, AudioRecord/AudioTrack, CameraX 1.5.3, Kotlin Coroutines StateFlow, JUnit 4.

**Spec:** docs/superpowers/specs/2027-01-01-ghost-hunter-audit-design.md

## Global Constraints
- Keep the retro DR-60 layout and existing sonar/magnetic algorithm unchanged.
- SP = 6,000 Hz; LP = 4,000 Hz; WIDE output WAV = 24,000 Hz; WIDE capture is requested at 48,000 Hz.
- WAV remains mono IMA ADPCM 4-bit with valid RIFF/fact/data chunk sizes and exact decoded sample count.
- Keep four isolated recording folders A–D and never overwrite an existing recording.
- Use the actual AudioRecord input sample rate when configuring DSP.
- minSdk 26; targetSdk 35; compileSdk 35; Kotlin 2.0.21; AGP 8.7.3.

## Review Focus
- AudioRecord returns an error or non-standard rate during route changes.
- STOP is pressed while the recording worker is finalizing an auto-capture clip.
- A selected recording is deleted or its folder changes during playback.
- The Activity stops while CameraX or a blocking AudioTrack write is active.
- A device reports NaN, infinity or Float.MIN_VALUE-like sentinel metadata for microphone calibration.

---

### Task 1: WAV and storage contracts

**Files:**
- Create: app/src/main/java/com/retro/dr60/RecordingFileAllocator.kt
- Create: app/src/test/java/com/retro/dr60/RecordingFileAllocatorTest.kt
- Modify: app/src/main/java/com/retro/dr60/MainActivity.kt
- Modify: app/build.gradle

**Interfaces:**
- Produce RecordingFileAllocator.allocate(directory: File): File; allocation must reserve a unique DR60_NNN.wav path using exclusive file creation.
- Produce WavAdpcmContract.estimatedFileBytes(sampleCount: Long): Long for mono IMA ADPCM blocks of 257 samples / 132 bytes plus the 60-byte header.

- [ ] Write JUnit tests for collision-free numbering in one folder, independent numbering in two folders, and the five-second 24 kHz size/sample calculation (120,000 samples; 467 blocks; 61,704 bytes).
- [ ] Run the tests and verify they fail because the helper contracts do not exist.
- [ ] Implement the helpers and use them in the recording path.
- [ ] Make recording sessions capture an immutable folder name; use the session folder for auto-capture event files.
- [ ] Log requested/actual capture rate, output rate, input/output sample counts, duration and finalized bytes.
- [ ] Run unit tests and the Android debug build.

### Task 2: Diagnostics and sensor startup

**Files:** MainActivity.kt, strings.xml resource files.

- [ ] Add tests for formatting unknown microphone metadata values (non-finite and <= -1000 dB).
- [ ] Run the test and verify the current formatter contract is absent.
- [ ] Add the formatter; display “Unknown / Not reported by hardware” for sentinel values.
- [ ] Make START SCAN register sensors without beginning calibration; only CALIBRATE 20s starts baseline collection.
- [ ] Run unit tests and the Android debug build.

### Task 3: Selection/playback and bottom controls

**Files:** MainActivity.kt, app/build.gradle.

- [ ] Add StateFlow dependency and StateFlow-backed selected recording.
- [ ] Reset selected track, decoded samples, seek, elapsed time and LCD file number when switching folders or selecting a new track.
- [ ] Preserve the session duration/progress when playback reaches the end; expose elapsed/total text and a bottom Play/Pause control.
- [ ] Run unit tests and the Android debug build.

### Task 4: Camera, HOLD, battery and lifecycle

**Files:** MainActivity.kt.

- [ ] Add HOLD state and prevent REC, STOP, ERASE and folder changes while locked.
- [ ] Read battery capacity from BatteryManager and draw the percentage on the LCD.
- [ ] Hide/clear PreviewView on CAM OFF; fit camera action labels at narrow screen widths; increase bottom inset/padding.
- [ ] On Activity stop, stop recorder/playback, unbind CameraX and unregister sensors; worker threads retain ownership of final resource release.
- [ ] Run the Android debug build.

### Task 5: Strings, toast behavior and final review

**Files:**
- Create: app/src/main/res/values/strings.xml
- Create: app/src/main/res/values-ru/strings.xml
- Modify: MainActivity.kt
- Modify: .github/workflows/build.yml

- [ ] Move operational toast/dialog strings to default English resources and add Russian translations.
- [ ] Make Toast display cancel the previous Toast before showing another.
- [ ] Ensure snapshot and record-selection strings are localized and parameterized.
- [ ] Run the complete unit-test suite and build the debug APK on the audit branch.
- [ ] Review all changed paths and check the diff for unexpected sonar, DSP or file-format changes.
