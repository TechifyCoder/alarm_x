# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.3.6`, versionCode `41`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `4`), kotlinx-serialization-json, DataStore Preferences, WorkManager (`androidx.work:work-runtime-ktx:2.12.0`), CameraX (`1.7.0`), `lifecycle-service` (`2.10.0`), and ZXing Core (`3.6.0`, Apache-2.0, offline). Alarms now support a Photo match mission (`MissionConfig.Photo`) using simple offline image math (32 x 32 histogram-equalized grayscale, 64-bit dHash Hamming distance <= 18, and 8 x 8 block Pearson correlation >= 0.70 against two private 320 px reference JPEGs, with dark/blank frame rejection, unlimited retries, 40 s sound-pause tap tracking, 3-try `Maths MEDIUM x3` fallback, and Developer > Photo Lab + `DevConfig` threshold sliders).

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Add the mission, take two photos of your bathroom shelf and save.
b. Fire a test alarm, tap Start task. Expected: the camera opens, the alarm is paused.
c. Take a photo of your bed. Expected: fail with a low percent.
d. Take a photo of the shelf. Expected: pass.
e. Open Developer > Photo Lab and compare the numbers.
