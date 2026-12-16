# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.16`, versionCode `16`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the accessibility-based shield (`RiseupAccessibilityService`), `ShieldPolicy` enforcement with call/timeout/test-mode safety valves, and `InteractionClock`.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Enable the service manually (prompt 17 adds a guide): Settings > Accessibility > Riseup.
b. Developer > Shield test mode, then fire a test alarm.
c. Try opening Settings from the notification shade. Expected: the shade closes, Riseup stays in front.
d. Try Recents and the power menu. Expected: returns to Riseup.
e. Make a phone call to the device during ringing. Expected: the call screen is usable.
f. Safety: adb shell settings put secure enabled_accessibility_services "" turns the service off.
