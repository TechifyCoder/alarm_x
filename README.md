# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.4`, versionCode `4`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Scheduling currently uses `NoOpAlarmScheduler`; no permissions, no network, no background services, and no sensors are included yet.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Add alarm, set 6:30, Weekdays, keep defaults, Save. Expected: appears on Home.
b. Open it, add Squats 15 and Running 50 m, reorder, remove one, Save. Expected: chips match.
c. Try saving with zero missions. Expected: error text.
d. Back with edits. Expected: discard dialog.
e. Pick a ringtone. Expected: title shown after Save.
