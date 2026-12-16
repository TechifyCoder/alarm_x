# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.21`, versionCode `21`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the screen-on inactivity rule (tightened to 5 min when other accessibility services are enabled), random-position "Tap {N}" wake-up check via `TYPE_ACCESSIBILITY_OVERLAY` (or heads-up notification fallback when accessibility is off), call postponement, Settings for screen-off limit (`3..10`), inactivity check (`5..20`), and study session length (`30, 45, 60, 90`).

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Set the inactivity check to 5 minutes. Start a monitor session and leave the screen on untouched.
b. At 5 minutes. Expected: the check with numbers at random positions.
c. Tap the right number. Expected: dismissed, timer restarts.
d. Trigger again and wait 30 s. Expected: relapse alarm.
e. Install an auto-clicker with a fixed tap point. Expected: the check still fails it.
f. Disable the shield service. Expected: "Reduced protection" and the notification path.
