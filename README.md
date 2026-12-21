# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.11`, versionCode `33`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), and `lifecycle-service` (`2.10.0`). Turns saved study timelapse frames into an H.264 30 fps MP4 (`MediaCodec` Surface + `MediaMuxer` + `MediaStore`/`FileProvider`), displays thumbnails/Play/Share on Session complete, recovers unfinished frame folders on Home, and exposes `"Keep original frames"` in Settings.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Developer > Timelapse 1-minute test, then stop. Expected: encode progress, then a video in Gallery > Riseup.
b. Play it. Expected: about 1 second of motion per 15 frames.
c. Start another test and kill the app while encoding. Expected: the Home card appears on reopen.
d. Tap "Finish it". Expected: video appears, frames removed.
e. Turn on "Keep original frames". Expected: frames remain after encoding.
