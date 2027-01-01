# Ghost Hunter audit fixes — design

## Intent
Stabilize the existing Ghost Hunter DR-60 recorder against the supplied field audit without changing its retro visual identity or replacing its native Android implementation.

## Current implementation
The app is a single Kotlin ComponentActivity that constructs its UI with Android View objects in MainActivity.kt. Audio capture uses AudioRecord; playback uses AudioTrack; camera preview/analysis uses CameraX; magnetic scanning uses SensorManager. Recordings are mono IMA ADPCM WAV files under filesDir/DR60/{A..D}.

## Approaches considered
1. **Targeted fixes in the current Activity (chosen).** Preserve AudioRecord/AudioTrack, CameraX and programmatic Views; add a small file-allocation helper, a StateFlow-backed selected recording, and resource strings. This minimizes migration risk and maintains the existing interface.
2. **Rewrite as Compose + ViewModel + repository.** Cleaner long-term separation, but changes the UI and lifecycle/audio architecture at once, making regression attribution harder and exceeding this audit.
3. **Keep all state as mutable Activity fields.** Lowest change count, but does not provide the requested observable single source of truth for the selected recording.

## Design
- Keep microphone capture at the recorder's actual reported input rate; drive DSP/resampling from that rate and keep output WAV rates SP 6,000 Hz, LP 4,000 Hz, WIDE 24,000 Hz.
- Keep IMA ADPCM mono encoding. Verify fmt, fact, data RIFF chunks and sample count. Log capture rate, output rate, sample counts, duration and final file bytes so a short file can be diagnosed on-device.
- Retain the four existing isolated directories DR60/A through DR60/D; capture the active folder in an immutable recording-session value and allocate each filename with atomic exclusive creation to prevent overwrites.
- Use MutableStateFlow<File?> as the sole selected-recording state. Reset seek/progress/time on folder or track change. Add a compact bottom Play/Pause and elapsed/total readout.
- Separate sensor startup from baseline calibration. START SCAN registers listeners and waits for live samples; only CALIBRATE 20s gathers baseline samples.
- Release recording, playback, CameraX and sensors when the Activity stops. Keep resources released in worker-owned finally blocks where required.
- Add a real battery percentage and an interactive HOLD lock that blocks REC, STOP, ERASE and folder changes.
- Keep the existing View-based retro interface; increase bottom safe padding, constrain camera buttons, clear preview when disabled, serialize currently Russian operational messages in default English and Russian resource variants, and cancel the previous Toast before showing another.

## Goals
Fix the supplied data-integrity, playback-state, sensor-state, diagnostics and lifecycle issues; preserve existing file compatibility and sonar behavior.

## Non-goals
No claim of true infrared imaging, simultaneous use of every physical microphone, or paranormal voice detection. No full Compose migration, audio-source redesign or change to IMA ADPCM format.

## Constraints
- Android minSdk 26, targetSdk 35, compileSdk 35, Kotlin 2.0.21, AGP 8.7.3.
- Maintain mono PCM processing and existing recording folder names.
- WIDE remains a 48 kHz capture request (use actual AudioRecord rate in DSP) converted to 24 kHz IMA ADPCM WAV; hardware bandwidth remains device-dependent.
- Do not change the sonar/magnetic detection algorithm in this audit.
