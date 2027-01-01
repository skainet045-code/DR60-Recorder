# Optical & IR Sensor Block Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an optional CameraX optical viewfinder with truthful pixel-processing modes and telemetry snapshots while preserving recorder and sonar behavior.

**Architecture:** CameraX Preview supplies the RAW view; ImageAnalysis supplies current RGBA frames for both pixel transforms and snapshots. A small pure Kotlin pixel-processing helper makes low-light gamma and frame-difference thresholds testable. The Activity implements LifecycleOwner through LifecycleRegistry so CameraX stops/resumes with the Activity without rewriting the existing Activity base class or recorder flow.

**Tech Stack:** Kotlin, Android SDK 35, CameraX 1.7.0, AndroidX Lifecycle (transitive CameraX lifecycle dependency), JUnit 4.13.2.

**Spec:** `docs/superpowers/specs/2027-01-01-optical-ir-sensor.md`

## Global Constraints
- CameraX modules all use version `1.7.0`.
- Camera starts only on explicit CAM ON and only after CAMERA permission is granted.
- Use `ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888` and `STRATEGY_KEEP_ONLY_LATEST`.
- Always close ImageProxy in `finally`.
- Analyzer target is modest 640x480; skip processing frames faster than 15 fps.
- IR/low-light is only luma enhancement; it is not thermal imaging and cannot bypass the camera's IR-cut filter.
- MOTION mode displays adjacent-frame pixel luma differences only.
- Mic telemetry reads existing `inputLevel` only when DR-60 recording is active; it does not start another mic capture.
- Snapshots burn in field delta, mic state/level, time and display mode.
- Existing recorder, DSP, playback and magnetic/sonar algorithms remain unchanged.
- CAMERA feature is optional; minSdk 26 retained.
- Preserve system bar insets and existing 42 dp navigation-bar clearance.

## Review Focus
- User denies CAMERA permission: recorder/radar remain functional and viewfinder stays off.
- User switches CAM OFF while provider initialization is pending: no camera may bind afterwards.
- User backgrounds Activity while camera is on: CameraX stops through lifecycle and resumes only while CAM remains enabled.
- Analyzer frame has unusual rowStride/pixelStride or rotation: frame conversion must honor both.
- First MOTION frame has no predecessor: it must initialize history without highlighting an entire frame.
- Snapshot while no analyzed frame exists or storage insertion fails: show a truthful error rather than claiming a save.

---

### Task 1: Pixel transform helpers and unit tests

**Files:**
- Create: `app/src/test/java/com/retro/dr60/OpticalPixelProcessorTest.kt`
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`

**Interfaces:**
- Produces: `OpticalPixelProcessor.boostLuma(luma: Int): Int` and `OpticalPixelProcessor.motionIntensity(currentLuma: Int, previousLuma: Int?, threshold: Int = 14): Int`.

- [ ] Write tests for low-light lift, clamping, threshold rejection, first-frame behavior, and increasing motion intensity.
- [ ] Run unit tests and confirm they fail because `OpticalPixelProcessor` does not exist.
- [ ] Implement the minimal pure helper.
- [ ] Run `testDebugUnitTest` and confirm the optical helper tests and existing sonar tests pass.

### Task 2: CameraX configuration, manifest and lifecycle

**Files:**
- Modify: `app/build.gradle`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`

- [ ] Add all four CameraX 1.7.0 dependencies and CAMERA permission.
- [ ] Mark `android.hardware.camera.any` optional.
- [ ] Add a LifecycleRegistry-backed LifecycleOwner to the Activity with complete create/start/resume/pause/stop/destroy events.
- [ ] Add CAM ON / OFF permission handling; keep camera disabled by default.
- [ ] Bind Preview and RGBA ImageAnalysis with KEEP_ONLY_LATEST at 640x480 and close each proxy in finally.
- [ ] Verify permission denial and provider errors leave the other app blocks intact.

### Task 3: Optical UI, processing modes and telemetry

**Files:**
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`

- [ ] Add the retro viewfinder after the existing magnetic radar section, including mode controls and camera status.
- [ ] Implement RGBA frame conversion honoring rowStride and pixelStride and rotate the processed bitmap using rotationDegrees.
- [ ] Render IR / LOW-LIGHT BOOST from real luminance with a gamma lift and green monochrome palette.
- [ ] Render MOTION / LIGHT DIFF from actual adjacent-frame luminance changes; reset previous-frame history when mode changes.
- [ ] Display real magnetic delta, existing recorder level (or MIC IDLE), and wall-clock time.
- [ ] Make the camera stop on CAM OFF and Activity lifecycle stop/destroy; test the pending-start cancellation path.

### Task 4: Telemetry snapshots and final verification

**Files:**
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`
- Modify: `.github/workflows/build.yml`

- [ ] Save the latest analyzed frame with mode, timestamp, Δ µT and mic telemetry drawn onto the image.
- [ ] Use MediaStore Pictures/GhostHunter on API 29+ and app-specific Pictures/GhostHunter storage on API 26–28.
- [ ] Run all unit tests and assembleDebug in CI; upload app-debug.apk.
- [ ] Review the final diff and verify recorder/DSP/sonar sections were not changed beyond telemetry readouts and additive camera integration.
