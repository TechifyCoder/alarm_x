# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.2`, versionCode `24`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Includes the Alarmy-style step-by-step "Set up Riseup" wizard (`SetupWizardScreen`) replacing the checklist as the primary setup path while keeping the Reliability Center as the status page.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Clear app data and open Riseup. Expected: onboarding then the wizard.
b. Follow each step. Expected: Done appears after returning.
c. Revoke a permission in phone settings and reopen the wizard. Expected: that step is open again.
d. Tap "Test my alarm". Expected: rings in 60 seconds.
e. Check the Home banner count. Expected: matches steps left.
