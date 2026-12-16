# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.12`, versionCode `12`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes the **Spot running** mission (`StepFilter`, `CadenceTracker`, accelerometer fallback, session recovery, 90 s watchdog), Create/Edit save `ACTIVITY_RECOGNITION` permission gate, and accepted/rejected step counters in Sensor Lab.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Add an alarm with Running, Spot running, 80 steps. Expected: permission rationale on first save.
b. Fire a test alarm, run on the spot with high knees. Expected: counter rises.
c. Slow down to a walk. Expected: "Keep running on the spot." and counting pauses.
d. Shake the phone with your hand at running pace. Expected: few or no steps count.
e. Reach 80. Expected: mission completes.
