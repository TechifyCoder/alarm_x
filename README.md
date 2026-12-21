# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.6`, versionCode `28`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Adds optional snooze (off by default) with a persisted `SNOOZED` state, ringing-screen snooze button and remaining count, exact wake-up alarm via `AlarmManager.setAlarmClock`, silent `alarm_snooze` notification, `SnoozedScreen`, shield bypass, and boot recovery.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Alarm with Snooze on, 1 minute, limit 2. Fire a test alarm. Expected: snooze button and "2 snoozes left".
b. Tap Snooze. Expected: sound stops, snoozed screen, notification.
c. Wait. Expected: rings again after 1 minute.
d. Snooze twice. Expected: third ring has no snooze button.
e. Swipe the app away while snoozed. Expected: still rings.
f. Reboot while snoozed. Expected: rings on time.

Verify wake lock and foreground service release while snoozed:

```powershell
adb shell dumpsys power | Select-String "riseup:ringing"
adb shell dumpsys activity services com.riseup.alarm
```
