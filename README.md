# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.15`, versionCode `15`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes boot/process-death session recovery decisions, a 15-minute `alarm_watchdog` worker, Developer watchdog controls, and a 60-second alarm self-test in Reliability Center.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Reliability > Run 60-second alarm test, lock the phone, swipe the app away. Expected: rings at 60 s, result "Passed".
b. Developer > Cancel all pending alarms, then Run watchdog now. Expected: log "watchdog re-armed".
c. Start a test alarm, then reboot while it rings. Expected: ringing resumes after boot.
d. adb shell dumpsys jobscheduler | grep -i riseup. Expected: the watchdog job is listed.
