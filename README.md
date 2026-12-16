# Riseup

Android skeleton for Riseup (`com.riseup.alarm`, version `0.1.1`, versionCode `1`), built with Kotlin, Jetpack Compose, Material 3, and Navigation 3. No permissions, no network, no database, no background services, and no sensors are included in this stage.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Install the debug APK on a real phone. Expected: opens on "Alarms".
b. Tap Settings and Alarms tabs. Expected: titles change, no crash.
c. Rotate the phone. Expected: stays portrait.
d. Settings > Apps > Riseup > Permissions. Expected: none listed.
e. Set font size to largest. Expected: no clipped text.
