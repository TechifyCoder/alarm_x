# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.3`, versionCode `25`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Adds 15 per-alarm advanced columns via Room migration (with `1.json` untouched and `3.json` exported), validation rules, and the "Advanced" settings section with bottom sheets in Create/Edit. Values are saved only; ringing/snooze/lock/check behaviors arrive in later prompts.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Update over the previous build. Expected: old alarms open fine with defaults.
b. Open Advanced, change each row, Save, reopen. Expected: values kept.
c. Enter an invalid value through the stepper limits. Expected: cannot exceed limits.
d. Duplicate an alarm. Expected: copy has the same advanced values.
