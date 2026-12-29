# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.3.5`, versionCode `40`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `4`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), `lifecycle-service` (`2.10.0`), and ZXing Core (`3.6.0`, Apache-2.0, offline). Alarms now support QR and barcode missions (`MissionConfig.Qr`) storing only a SHA-256 hex hash of the scanned code, scanning at up to 5 frames per second on the Y luminance plane via ZXing `MultiFormatReader`, showing the torch switch when hardware flash is present, vibrating 200 ms with `"That is not the right code."` for 2 s on wrong codes, counting every decoded scan toward the 40 s sound pause timer, falling back to `Maths MEDIUM x3` (`E_MISSION_FALLBACK`) after 3 camera-open failures, and providing a standalone `"Try it"` preview without an alarm.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Print a QR code or show one on another screen. Add the mission and register it.
b. Fire a test alarm and tap Start task. Expected: camera opens, the alarm is paused.
c. Scan a different code. Expected: "That is not the right code."
d. Scan the right code. Expected: the mission completes.
e. Deny the camera permission and try to add the mission. Expected: blocked with a clear message.
