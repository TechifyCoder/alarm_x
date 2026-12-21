# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.1`, versionCode `23`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Recolored to the Riseup green theme (dark and light palettes with `onAccent`), with a `Reduce motion` setting, polished `AlarmCard` (`TimeLarge`, repeat summary, Compose mission icons), recomposition optimizations (hoisted countdown ticker, `@Immutable` models, `graphicsLayer` ringing glow), and adaptive launcher plus `ic_stat_alarm` notification vector icons.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Install over the previous build. Expected: green theme, data intact.
b. Open Home with 3 alarms. Expected: big times, icons, smooth scroll.
c. Fire a test alarm. Expected: green glow on the ringing screen.
d. Turn on Reduce motion and fire again. Expected: no pulse.
e. Look at the home screen of your phone. Expected: new launcher icon.
