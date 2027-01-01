# Sonar Radar Display Specification

## Goal
Replace the plain yellow compass arrow in `COMPASS RADAR` with a continuously sweeping sonar-style display, while preserving recorder/audio behavior and magnetometer sample processing.

## Behavior
- A green sweep rotates clockwise through 360 degrees every 3000 ms, using elapsed realtime so frame scheduling does not affect rotation speed.
- A translucent green sweep sector fades behind the beam.
- Confirmed magnetic anomalies are visualized as red contacts using the existing azimuth and deviation values. A contact is added only when the existing 3-sample active state is true and the horizontal deviation is at least 5.0 µT.
- Keep at most 8 contacts. Each fades linearly over 4500 ms.
- Contact bearing determines its screen angle (0° north, clockwise); radius is proportional to deviation and clamped inside the outer ring.
- A contact flashes brighter when the sweep passes within a small angular window around its bearing.
- Remove the yellow direction line and yellow endpoint marker.
- Increase the content's bottom padding by adding a 42 dp safe visual gap after the navigation-bar inset.

## Constraints
- Do not change AudioRecord, DSP, playback, recording, magnetometer registration, filtering, calibration, baseline drift, existing 4.5 µT event detection, or sensor event/log behavior.
- The 5.0 µT sonar threshold is presentation-only; it does not replace the existing sensor detection threshold.
- Clear stored contacts when the radar is cleared for recalibration or stale sensor data.
