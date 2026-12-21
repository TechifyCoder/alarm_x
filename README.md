# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.7`, versionCode `29`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Adds pre-ring lock enforcement in `AlarmRepository` (`E_ALARM_LOCKED`), Home lock chip and swipe snap-back, read-only Create/Edit mode, and a debug-only Developer menu toggle to ignore the lock.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Create an alarm 12 minutes from now with lock 10 min. Expected: free to edit now.
b. Wait until 10 minutes before. Expected: chip appears, toggle disabled.
c. Try to swipe-delete and to open Edit. Expected: snackbar and read-only banner.
d. Let it ring and finish. Expected: unlocked again (daily alarm unlocked until the next window).
