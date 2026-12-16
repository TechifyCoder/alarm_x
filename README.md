# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.18`, versionCode `18`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the "Emergency exit" bottom sheet reachable from ringing, mission, missions-done, and prep screens with monthly emergency passes, 30 s / 60 s hold progress rings backed by `SystemClock.elapsedRealtime`, and emergency `tel:112` dialer support while shielded.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Fire a test alarm. Tap "Emergency". Expected: sheet with the pass text.
b. Hold for 10 s then release. Expected: progress resets.
c. Hold 30 s. Expected: alarm stops, Home shows no ringing.
d. Set passes to 0 and repeat. Expected: 60 s hold and the streak-reset warning.
e. Tap "Call emergency number". Expected: dialer opens with 112.
