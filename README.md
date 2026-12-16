# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.3`, versionCode `3`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Scheduling currently uses `NoOpAlarmScheduler`; no permissions, no network, no background services, and no sensors are included yet.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Install. Expected: empty state.
b. Create rows via the debug seed (Settings > Add sample alarms, creating 5:30 Mon-Sat Maths and 7:00 Sunday Maths). Expected: two cards.
c. Toggle one off and on. Expected: hero card updates.
d. Swipe delete, tap Undo. Expected: card returns in place.
e. Force-close and reopen. Expected: data persists.
f. Largest font size. Expected: no clipping.
