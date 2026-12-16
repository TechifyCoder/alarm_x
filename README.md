# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.6`, versionCode `6`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Schedules alarms with `AlarmManager.setAlarmClock`, handles boot/package/time/timezone rescheduling, and includes the notification and exact-alarm permission flows.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Developer > "Fire test alarm in 10 s", lock the phone. Expected: notification after 10 s.
b. Create an alarm 2 minutes ahead, swipe Riseup from recents. Expected: notification at the time.
c. Run: `adb shell dumpsys alarm | grep -i riseup`. Expected: one entry per enabled alarm.
d. Reboot with an alarm set for 5 minutes later. Expected: it still fires.
e. Change the phone time zone. Expected: Home countdown changes.
