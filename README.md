# Riseup

Android app for Riseup (`com.riseup.alarm`, version `0.1.13`, versionCode `13`), built with Kotlin, Jetpack Compose, Material 3, Navigation 3, Room (KSP), kotlinx-serialization-json, and DataStore Preferences. Includes the **Straight-line Running** mission using pedestrian dead reckoning (`HeadingProvider` flat/upright orientation + `PdrTracker`), Settings `Height (cm)` stride calibration, circling & compass figure-8 hints, and live Sensor Lab path plot.

## UI rules

See [docs/UI_RULES.md](docs/UI_RULES.md).

## HOW TO TEST

a. Sensor Lab: walk 10 m straight with the phone in hand. Expected: path plot is a line, net about 10 m.
b. Walk in a circle 20 steps. Expected: net stays small, circling warning appears.
c. Create an alarm Running, Straight line, 25 m. Fire a test alarm and walk out of the room. Expected: ring fills, mission completes.
d. Walk back and forth in the room. Expected: progress does not complete.
e. Put the phone in a pocket and walk. Expected: note the result in the report.
f. Tune STRIDE_FACTOR or HEADING_SMOOTH_STEPS if distances are off by more than 20%.
