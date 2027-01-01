# Optical & IR Sensor Block — Design Specification

## User-visible goal
Add a third instrument block named OPTICAL & IR SENSOR to GHOST HUNTER. It is an honest camera viewfinder with real-time pixel processing, not synthetic paranormal overlays. Keep the DR-60 recorder and magnetic sonar behavior intact.

## Layout
- Add a compact retro-monitor section after the magnetic scanner/sonar section.
- It has a camera image area, real-time telemetry overlay, a CAM ON / OFF button, three mode selectors (RAW, IR / LOW-LIGHT BOOST, MOTION / LIGHT DIFF), and SNAPSHOT.
- Camera starts disabled. Only a tap on CAM ON requests CAMERA permission and binds CameraX.
- CAM OFF unbinds CameraX and releases the image view; Activity backgrounding pauses the camera through lifecycle.

## Camera pipeline
- Use CameraX 1.5.3 modules: camera-core, camera-camera2, camera-lifecycle, camera-view.
- Bind Preview and ImageAnalysis with ProcessCameraProvider to a LifecycleOwner.
- ImageAnalysis uses RGBA_8888, a modest 640x480 target, STRATEGY_KEEP_ONLY_LATEST, and a dedicated single-thread executor.
- Always close ImageProxy in finally.
- RAW displays the camera stream unchanged; the analyzer also retains the latest unmodified analyzed bitmap for snapshots.
- IR / LOW-LIGHT BOOST applies a gamma lift and monochrome green tint to actual frame luminance. It does not manufacture infrared data or thermal information. Whether near-IR LEDs are visible is constrained by the phone camera sensor and its IR-cut filter.
- MOTION / LIGHT DIFF compares the current frame's luma with the preceding frame and marks pixels whose actual luminance changed above a small threshold. First frame initializes history and shows no motion.

## Telemetry and snapshot
- Overlay magnetic horizontal Δ µT when the magnetic baseline is calibrated, otherwise show --.
- Show microphone level only when the existing DR-60 recording path is active; while idle show MIC IDLE, do not start another microphone capture path.
- Show local wall-clock time.
- SNAPSHOT saves the latest analyzed frame in the currently selected mode, with a timestamped telemetry strip burned into the image. Android 10+ writes to MediaStore/Pictures/GhostHunter; API 26–28 writes to app-specific Pictures/GhostHunter storage without requesting broad storage permission.

## Safety / scope constraints
- Do not alter the existing audio recording, DSP, playback, permissions, file format, magnetometer registration/filtering/calibration/baseline drift, or sonar animation and blip logic.
- CAMERA permission is declared but requested only on CAM ON.
- Declare camera hardware as optional so non-camera devices can still use recorder and radar.
- Stop CameraX when CAM OFF, Activity is paused/stopped, or destroyed.
- Keep the existing navigation/system-bar insets and 42 dp bottom content clearance.
