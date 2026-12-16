# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.14`, versionCode `14`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes the **Reliability Center** (`ReliabilityChecker`, score ring, Settings fix actions, OEM keep-alive guidance, save/enable gate dialog, and daily dismissible Home banner).

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Open Settings > Reliability on a fresh install. Expected: several "Needs fix" rows.
b. Tap Fix on each and grant. Expected: rows turn OK after returning.
c. Check the OEM card matches your phone brand.
d. Save an alarm while a critical item is missing. Expected: the gate dialog.
e. Dismiss the Home banner. Expected: it disappears until tomorrow.
