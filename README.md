# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.3.2`, versionCode `37`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), and `lifecycle-service` (`2.10.0`). During missions, alarm sound and vibration always pause at task start and stay paused while the user keeps interacting within `alarm.missionTimeoutSec` (`20..120`, default `40` s; `40` s for relapse and wake-check); if no action happens past the deadline, the sound returns in the current mode without resetting mission progress, and pauses again on the next action.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Alarm with Maths x3, time limit 40 s. Fire a test alarm and tap Start mission. Expected: sound stops.
b. Tap the keypad every 20 s for 2 minutes. Expected: silence all the time.
c. Stop for 40 s. Expected: the alarm rings again.
d. Tap a key. Expected: silence again, solved count unchanged.
e. Lock the phone at 30 s and wait. Expected: it rings at 40 s.
f. Repeat with a Running mission (steps). Expected: steps keep it quiet.
