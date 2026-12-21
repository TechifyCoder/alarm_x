# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.9`, versionCode `31`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Adds Wake Up Check UI and silent notifications: `WakeWaitScreen` with phrase-gated "Turn off now" sheet, ongoing `wake_wait` notification, silent full-screen `wake_check` notification, and the 100-second `WakeCheckPromptScreen`.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Run the prompt 30 steps with wait 1 minute. At the wait screen type the wrong phrase. Expected: button stays disabled.
b. Type the right phrase. Expected: check turned off, next step starts.
c. Repeat, lock the phone, wait until the check. Expected: screen turns on silently, no sound.
d. Tap "Yes, I am up". Expected: session continues or completes.
e. Repeat and ignore it. Expected: loud alarm with the original mission at 100 s.

Verify the `wake_check` notification channel has no sound and no vibration:

```powershell
adb shell dumpsys notification --noredact | Select-String -Pattern "wake_check" -Context 0,8
```
