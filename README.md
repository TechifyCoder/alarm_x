# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.9`, versionCode `9`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes the mission runner framework (`MissionRegistry`, `MissionHostScreen`) and the custom-keypad Maths mission with persistence and 90 s idle watchdog.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Make an alarm with Maths Easy x2 and Maths Medium x1. Fire a test alarm (or let the alarm fire).
b. Start mission, answer wrong once. Expected: shake and a new problem.
c. Answer the first mission correctly twice. Expected: moves to mission 2 of 2.
d. Lock the phone mid-mission, unlock. Expected: same screen, alarm still ringing.
e. Wait 90 s untouched. Expected: "Mission restarted."
f. Finish all. Expected: sound stops, session ends.
