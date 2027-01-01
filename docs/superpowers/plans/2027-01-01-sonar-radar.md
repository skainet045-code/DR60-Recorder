# Sonar Radar Display Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the yellow compass arrow with a smoothly rotating sonar sweep and transient red anomaly contacts.

**Architecture:** Keep sensor sample processing and audio code unchanged. Add a small pure Kotlin math helper for bearing, screen distance, and angular sweep matching; use it in the Canvas radar and unit tests. The existing magnetometer handler only forwards a confirmed event to the view after the existing active condition, with a presentation threshold of 5 µT.

**Tech Stack:** Kotlin, Android Canvas/View, AndroidX, JUnit 4.

**Spec:** `docs/superpowers/specs/2027-01-01-sonar-radar.md`

## Global Constraints
- Keep audio recording, playback and DSP unchanged.
- Keep sensor registration, transforms, calibration, baseline drift and existing 4.5 µT detection unchanged.
- A visual contact requires the existing active state and at least 5.0 µT.
- Sweep period is exactly 3000 ms; contact retention is at most 8 for 4500 ms.
- Preserve the north-up bearing convention: 0° north, increasing clockwise.
- Add 42 dp visual clearance after the bottom navigation-bar inset.

## Review Focus
- 359°/1° sweep wraparound must count as a crossing.
- Sub-threshold deviations must not produce contacts.
- Rapid sensor callbacks must not flood the contact list.
- Contacts must expire after 4500 ms and never exceed 8.
- Missing/stale sensor data and recalibration must clear contacts.
- Audio and all sensor math remain untouched except the radar-view presentation side effect.

---

### Task 1: Pure sonar display math and tests

**Files:**
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`
- Modify: `app/build.gradle`
- Create: `app/src/test/java/com/retro/dr60/SonarRadarMathTest.kt`

**Interfaces:**
- Produces: `SonarRadarMath.normalizeBearing(angle: Float): Float`, `SonarRadarMath.isSweepOverBlip(sweepAngle: Float, bearing: Float, tolerance: Float): Boolean`, and `SonarRadarMath.radiusForStrength(strength: Float, radius: Float): Float`.

- [ ] Write unit tests for angle normalization, sweep wraparound, angular rejection, and bounded monotonic strength-to-radius mapping.
- [ ] Run the tests and confirm they fail because the helper is not yet implemented.
- [ ] Implement the pure helper in `MainActivity.kt` and add JUnit 4.13.2 as a test dependency.
- [ ] Run the tests and confirm they pass.

### Task 2: Sonar Canvas, contacts, and sensor-to-view handoff

**Files:**
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`

**Interfaces:**
- Consumes: `SonarRadarMath` from Task 1.
- Produces: `MagneticRadarView.addAnomaly(bearing: Float, strength: Float, now: Long)`; stores up to 8 entries and expires each after 4500 ms.

- [ ] Replace the yellow direction line/marker with a green sweep beam and 22-step translucent trailing fan.
- [ ] Draw red radial-gradient contacts; illuminate contacts when the sweep crosses their bearing.
- [ ] Animate with elapsed realtime and invalidate on animation frames; clear contacts when `clearDetection()` is called.
- [ ] Forward confirmed events to `addAnomaly` only when the existing active state is true and deviation is at least 5.0 µT; throttle new visuals to one per 900 ms.
- [ ] Add regression checks for the helper behavior and inspect the code diff to confirm sensor math/audio paths are unchanged.

### Task 3: Bottom navigation safe space and CI verification

**Files:**
- Modify: `app/src/main/java/com/retro/dr60/MainActivity.kt`
- Modify: `.github/workflows/build.yml`

- [ ] Increase the root column bottom padding to 42 dp plus the measured navigation-bar inset.
- [ ] Run `gradle --no-daemon testDebugUnitTest assembleDebug` in GitHub Actions.
- [ ] Confirm the APK artifact is uploaded and review the final diff for scope violations.
