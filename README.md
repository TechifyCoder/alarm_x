# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.17`, versionCode `17`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the guided "Turn on the shield" setup flow, Reliability checks for the accessibility shield and other accessibility apps, a brief `TYPE_ACCESSIBILITY_OVERLAY` guard view, and the "Shield during alarms" setting.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Open the guide, follow the steps. Expected: Reliability row turns OK.
b. Fire a test alarm and open Settings via the shade. Expected: a brief black overlay, then Riseup.
c. Turn "Shield during alarms" off and repeat. Expected: Settings opens normally.
d. Turn on another accessibility app. Expected: Reliability shows "Other accessibility apps: 1".
