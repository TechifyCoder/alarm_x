# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.7`, versionCode `7`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes foreground ringing service (`mediaPlayback`, silent for now), full-screen alarm notification, lock-screen routing, `RingingScreen`, and `MissionPlaceholderScreen`.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Lock the phone, Developer > Fire test alarm. Expected: screen turns on with the ringing screen.
b. Press Home. Expected: notification stays; tapping it returns to ringing.
c. Swipe Riseup from recents. Expected: notification and service continue.
d. `adb shell am kill com.riseup.alarm`. Expected: ringing resumes.
e. Start mission then `[DEV]` Finish. Expected: notification disappears.
f. `adb shell dumpsys power | grep riseup`. Expected: no wake lock after finish.
