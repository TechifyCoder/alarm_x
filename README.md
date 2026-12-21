# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.2.8`, versionCode `30`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP, database version `3`), kotlinx-serialization-json, DataStore Preferences, and WorkManager (`androidx.work:work-runtime-ktx:2.12.0`). Adds Wake Up Check state machine logic (`WAKE_WAIT`, `WAKE_CHECK`, `RingReason.WAKE_CHECK`), exact timers (`WakeWaitReceiver`, `WakeCheckDeadlineReceiver`), `decideAfterPrep` routing, `EXTRA_LOUD` re-ringing with original missions, boot recovery, and Developer menu debug controls.

## Rules

- UI rules: [docs/UI_RULES.md](docs/UI_RULES.md)
- Release notes rule: [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md)
- Version history: [CHANGELOG.md](CHANGELOG.md) and `app/src/main/assets/version_history.json`

## HOW TO TEST

a. Alarm with Maths x1, Wake Up Check on, wait 3 min, monitor off. Developer > wake wait 1 minute.
b. Finish the mission. Expected: state WAKE_WAIT (Diagnostics log).
c. Wait 1 minute. Expected: log "WAKE_CHECK started, deadline in 100 s".
d. Do nothing for 100 s. Expected: alarm rings again with the original mission.
e. Finish it. Expected: a new wait starts (cycle repeats).
f. Reboot during WAKE_WAIT. Expected: state resumes with the right remaining time.
