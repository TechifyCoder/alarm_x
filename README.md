# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.10`, versionCode `32`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), and `lifecycle-service` (`2.10.0`). Adds opt-in study timelapse capture (`TimelapseSetupScreen`, `StudyStandScreen`, foreground `TimelapseService`), frame sizing/JPEG saving, `meta.json`, heat/battery/storage guards, restart-safe resume notification, and a 1-minute Developer test.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Developer > Timelapse 1-minute test. Expected: permission prompt then preview.
b. Start. Expected: frames count rises every 2 s.
c. Put the phone on a stand for 1 minute. Expected: about 30 frames.
d. Swipe the app from recents while recording. Expected: notice with "Tap to resume" (or capture continues; report which).
e. Adb:

```powershell
adb shell run-as com.riseup.alarm ls files/timelapse
```

Expected: a folder of frame files.
