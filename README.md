# GHOST HUNTER — DR60 Recorder

A retro-styled Android investigation toolkit built around EVP audio recording, magnetic-field readings, and camera effects.

> **Note:** GHOST HUNTER is an experimental/entertainment tool. Microphone recordings, magnetic sensors, and image effects cannot establish the presence of paranormal activity. Sensor readings can be affected by ordinary environmental sources and device hardware.

## Features

The app is organized into three swipeable pages with a persistent bottom page switcher.

### 1. EVP RECORDER
- Record and play back audio.
- Use the available audio filters and auto-capture controls.
- Organize and retain saved recordings.
- Share a saved WAV recording with another Android app using the system share sheet.

### 2. MAGNETIC SONAR
- View compass and magnetic-field sensor information.
- Use the radar-style sensor display.
- Readings depend on the sensors available in the device and can be disturbed by nearby magnets, metal, speakers, and other electromagnetic sources.

### 3. CAMERA
- **RAW** — save a camera JPEG at the camera capture resolution.
- **LOW-LIGHT** — apply the app's green-phosphor low-light preview processing.
- **MOTION** — display frame-to-frame motion differences.
- Save the image as shown in the selected mode to the device's Pictures/GhostHunter collection.

  The processed LOW-LIGHT and MOTION snapshots are based on the app's current processed preview frame (320×240); RAW uses the camera's full-resolution capture.

## Navigation and compatibility

- Swipe horizontally between the three pages or use the bottom navigation.
- The bottom navigation accounts for Android system navigation-bar insets.
- Android application ID: `com.retro.dr60`
- Minimum Android version: Android 8.0 (API 26).
- Target SDK: 35.
- Built with Kotlin, AndroidX, and CameraX.

## Permissions

- **Microphone** — required for EVP audio recording.
- **Camera** — required for camera capture and live camera modes.

Camera and microphone hardware are declared optional in the manifest; features that depend on unavailable hardware will not be available on that device.

## Build

The repository includes a GitHub Actions workflow that runs the unit tests and assembles a debug APK.

1. Open the repository's **Actions** tab.
2. Select **Build Android debug APK**.
3. Open a successful workflow run.
4. Download the `app-debug.apk` artifact (provided as a ZIP archive), extract it, and install the APK on an Android device.

For local builds, open the project in Android Studio and run the `testDebugUnitTest` and `assembleDebug` Gradle tasks.

## Validation

- Build #174 completed successfully, and its APK was manually installed and tested by the project owner on a Samsung Galaxy A15.
- Build #175 completed successfully after the three-page feature branch was merged into the stability-audit branch.
- The automated build validates the project build and configured unit tests; it does not replace testing camera, microphone, and sensors on each target device.

## Project status

The current tested feature work is maintained in the `audit/ghost-hunter-stability-2027-01-01` branch and is proposed for promotion to `main through pull request #2. The three-page update was merged into that audit branch through pull request #3. Check the pull requests and Actions pages for the latest review and build status.

- [Repository](https://github.com/skainet045-code/DR60-Recorder)
- [Pull request #2 — stability audit and release to main](https://github.com/skainet045-code/DR60-Recorder/pull/2)
- [Pull request #3 — three swipeable pages](https://github.com/skainet045-code/DR60-Recorder/pull/3)
- [GitHub Actions builds](https://github.com/skainet045-code/DR60-Recorder/actions)
