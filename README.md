# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.20`, versionCode `20`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the `specialUse` foreground `MonitorService`, screen-off relapse scheduling via `AlarmManager.setAlarmClock` (Doze-exempt), relapse mission flow preserving `monitorEndsAt`, `MonitorStatusScreen`, Settings screen-off limit (`3..10 min`), and Developer monitor length override.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Set monitor override to 5 minutes. Finish a test alarm and tap "Start studying now".
b. Lock the phone for 3 minutes. Expected: relapse alarm rings.
c. Finish the relapse missions. Expected: monitor continues with the old end time.
d. Lock for 2 minutes then unlock. Expected: no relapse.
e. Leave the phone unplugged and still on a table, locked, for 5 minutes. Expected: relapse still rings (Doze test).
f. Let the monitor end. Expected: "Session complete."
