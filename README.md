# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.5`, versionCode `5`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes local ring-buffer logging (`AppLog`), hidden Developer menu / Diagnostics, and the persisted `AlarmSession` state machine.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Install. Settings > tap version 7 times. Expected: Developer appears.
b. Open Diagnostics. Expected: log lines visible.
c. Tap "Copy last 200 lines" and paste somewhere. Expected: text is copied.
d. Tap "Clear log". Expected: list empty.
