# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.3.3`, versionCode `38`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), and `lifecycle-service` (`2.10.0`). Alarms with timelapse enabled use a 10 to 30 minute prep window and transition automatically after prep (and after Wake Up Check if enabled) into a required "Start timelapse" countdown gate backed by an exact deadline alarm and high-importance full-screen notification; missing the start window re-rings with the alarm's own missions and returns directly to the start window when finished.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Alarm with timelapse on, prep 10 min (debug: use a 1 minute override), Maths x1. Fire a test alarm and finish the mission.
b. At prep end. Expected: chime and the "Ready to start?" screen with the countdown.
c. Wait 2 minutes without tapping. Expected: the alarm rings with the original mission.
d. Finish it. Expected: the start screen again.
e. Tap "Start timelapse". Expected: the stand screen starts recording.
