# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.19`, versionCode `19`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes `MissionsDoneScreen`, kiosk `PrepScreen` with absolute-time `mm:ss` countdown and `PrepEndReceiver` soft chime (`660 Hz` x2 at 60% alarm volume), wall-clock jump logging (`E_CLOCK_JUMP`), `MonitorPlaceholderScreen`, and `ResumePrep`/`FinishOrMonitor` recovery executors.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Alarm with Maths x1, prep 1 min, monitor on. Fire a test alarm and finish the mission.
b. Tap "Take prep time". Expected: countdown from 01:00.
c. Open Settings during prep. Expected: shield returns you to Riseup.
d. Wait to 00:00. Expected: soft chime, then the monitor placeholder.
e. Repeat and tap "I am ready" at 00:40. Expected: monitor placeholder at once.
f. Kill the app mid-prep. Expected: countdown continues correctly.
