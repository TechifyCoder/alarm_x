# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.11`, versionCode `11`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes accelerometer-based **Squats** mission with practice calibration, rejection hints, session progress recovery, 90 s idle watchdog, missing-sensor Maths fallback, and Sensor Lab squat-phase telemetry.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Sensor Lab: do a squat holding the phone to your chest. Expected: squat state moves through the three phases.
b. Create an alarm with Squats x5, fire a test alarm, do the practice squat. Expected: counter starts.
c. Squat quickly. Expected: "Too fast. Squat slowly."
d. Shake the phone with your wrist. Expected: "Phone is shaking. Hold it still."
e. Finish 5 reps. Expected: mission completes.
f. Tune SQUAT_* sliders if reps are missed; report the final values.
