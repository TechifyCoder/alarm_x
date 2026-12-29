# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.3.4`, versionCode `39`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `4`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), and `lifecycle-service` (`2.10.0`). Timelapse sessions run for 30 to 240 minutes (`alarm.timelapseMinutes`), cannot be stopped early from the Stand screen or notification, monitor capture health with a 60 s capture-lost relapse rule (`E_CAPTURE_LOST`, paused for heat/battery/storage), auto-end at `monitorEndsAt` with MP4 encoding, and expose a hidden 60 s press-and-hold emergency exit in Settings while active.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Alarm with timelapse 30 min (debug override 2 minutes). Run the full flow to the stand screen.
b. Look everywhere for a stop button. Expected: none, only the time left.
c. Press Back and Home. Expected: the recording continues.
d. Wait for the end. Expected: the alarm session ends by itself and the video is saved.
e. Start another and open Settings. Expected: the "Emergency exit" row; hold 60 s to exit.
f. Swipe the app away during recording. Expected: the capture-lost rule rings after 60 s (or the capture continues; report which).
