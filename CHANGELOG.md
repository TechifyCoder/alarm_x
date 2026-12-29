# Changelog

All notable changes to Riseup are documented here and kept in sync with `app/src/main/assets/version_history.json`. See [docs/RELEASE_NOTES_RULE.md](docs/RELEASE_NOTES_RULE.md).

## [0.3.6] - 2026-12-29
### Added
- [verified] Added MissionConfig.Photo(label, photoId), PhotoStorage (private 320 px quality-80 ref1.jpg/ref2.jpg with mission/alarm delete cleanup), E_PHOTO_MISSING and E_PHOTO_LABEL validation, and PhotoOutlineIcon on Home cards.
- [verified] Added pure-Kotlin PhotoMatcher (32x32 equalized grayscale, 64-bit dHash Hamming <= 18, 8x8 block Pearson correlation >= 0.70, dark/blank rejection with stdDev < 15 or mean < 25, Match percent and Needs threshold formatting).
- [partial] Added PhotoCameraCapture, live 2-photo registration with Retake and 30-char label, PhotoMissionRunner (latest camera frame, unlimited retries, 40 s tap tracking, 3-try Maths MEDIUM x3 fallback), DevConfig PHOTO_HAMMING_MAX/PHOTO_CORR_MIN sliders, and Developer Photo Lab.
- [verified] Added PhotoMissionTest covering synthetic identical/brightness/blur/random/rotated/dark/blank cases, 18/19 and 0.70/0.699 boundaries, folder deletion, 30/31-char labels, permission denied state, 40 s rule, and 3-try fallback recovery.

### Changed
- [verified] Updated MissionRegistry, AlarmDraft, EditAlarmViewModel, EditAlarmSections, EditAlarmScreen, HomeComponents, HomeScreen, MissionPickerSheet, SettingsScreen, RiseupNavigation, strings.xml, and README.md for 0.3.6.

### Fixed

### Known limits
- [verified] Simple image math only: a photo of a picture of the place can pass, very similar places can pass, and lighting or furniture changes can reject the right place; QR is more reliable.
- [partial] Real-phone 16-shot measurements (same spot, different room, low light, small angle), live CameraX capture, and hardware vibration could not be collected because no phone or emulator is attached.

## [0.3.5] - 2026-12-29
### Added
- [verified] Added MissionConfig.Qr(label, codeHash) using SHA-256 hex (raw text never stored), E_QR_MISSING and E_QR_LABEL validation, QrOutlineIcon on Home cards, and com.google.zxing:core 3.6.0.
- [partial] Added CameraX registration sheet (QR_CODE, EAN_13, EAN_8, UPC_A, UPC_E, CODE_128, CODE_39, DATA_MATRIX), in-context camera rationale/denied settings guard, live QrMissionRunner (<= 5 fps Y-plane decode, flash-gated torch, 200 ms wrong vibrate and 2 s banner, 40 s pause-rule touches), 3-try Maths MEDIUM x3 fallback, and standalone Try it preview.
- [verified] Added QrMissionTest covering SHA-256 hash matching, non-storage of raw text, 30/31 char labels, duplicate code registration, rotated/angled QR and barcode luminance decode, 5 fps throttle, camera permission states, mid-mission kill recovery, 3-try fallback, and 40 s pause timer.

### Changed
- [verified] Updated MissionRegistry, EditAlarmSections, EditAlarmScreen, MissionPickerSheet, AlarmDraft, HomeComponents, strings.xml, and README.md for 0.3.5.

### Fixed

### Known limits
- [verified] Someone can scan a picture of the code from another device. Place the code far from the bed.
- [partial] Live CameraX YUV_420_888 PreviewView, physical torch LED control, OS permission dialogs, and hardware 200 ms vibration require a connected Android phone.

## [0.3.4] - 2026-12-29
### Added
- [verified] Added Alarm.timelapseMinutes (default 30, 30 to 240 min), Room MIGRATION_3_4 (DB v4), E_TL_RANGE validation, and Study timelapse step-5 length stepper.
- [verified] Added 60 s capture-lost watchdog (CaptureLostReceiver, E_CAPTURE_LOST relapse returning to STAND at the same monitorEndsAt, paused cleanly during heat/battery/storage pauses).
- [verified] Added hidden Settings Emergency exit row (visible only during active timelapse) with 60 s hold screen, monthly passes, streak reset, and partial MP4 encoding plus TimelapseAutoStopAndEmergencyTest.

### Changed
- [verified] Removed Stop timelapse button, low-storage STAND downgrade, and early-stop paths; StudyStandScreen now shows Time left h:mm:ss, This timelapse ends by itself., and consumes Back.
- [verified] Updated timelapse notification to Recording your study timelapse until h:mm. with no actions and replaced TL_MIN_DEFAULT with alarm.timelapseMinutes at start.

### Fixed

### Known limits
- [verified] Force stop, uninstall, and hard power-off still end a session and are detected after the fact rather than prevented.
- [partial] On-device swipe-away camera behavior, exact MonitorEndReceiver/CaptureLostReceiver wakeups, and live partial MP4 muxing require a connected Android phone.

## [0.3.3] - 2026-12-29
### Added
- [verified] Added AppConfig.TL_PREP_MIN (10), TL_START_WINDOW_SEC (120), TL_MIN_DEFAULT (30), SettingsStore.tlStartWindowSec (60 to 300 s), AlarmValidationError.E_PREP_RANGE_TL, and Settings Start window controls.
- [verified] Added SessionState.TL_START, AlarmSession.tlStartDeadline, RingReason.START_MISSED, and SessionEvents StartTlWait, TlStarted, and TlStartMissed in SessionReducer.
- [verified] Added TimelapseStartEngine, TlStartReceiver exact deadline alarm, TimelapseStartNotifier high-importance full-screen prompt, RecoveryCoordinator TL_START resume or re-ring recovery, and TimelapsePrepStartTest.

### Changed
- [verified] Raised AppConfig.PREP_MAX_MINUTES to 30, updated Create/Edit prep slider to 10 to 30 min with helper when timelapse is on and 0 to 20 min when off.
- [verified] Updated decideAfterPrep to route timelapse alarms (after Wake Up Check if on) to StartTlWait, re-ring missed deadlines with original missions skipping prep, and turned TimelapseSetupScreen into the required Start timelapse gate with 3-try camera SCREEN fallback.

### Fixed

### Known limits
- [partial] On-device prep-end chime and screen wake, lock-screen fullScreenIntent display, TlStartReceiver wakeup timing, and 3-try CameraX failure fallback require a connected Android phone.

## [0.3.2] - 2026-12-29
### Added
- [verified] Added MissionSoundTimerEngine, SessionEvent.MissionTouch, and MissionActivityClock.touchEvents for immediate re-pausing and 5 s throttled touch persistence.
- [verified] Added MISSION_TIMEOUT_SOUND and SOUND_PAUSED_AGAIN logging plus absolute-deadline countdown text in MissionHostScreen.
- [verified] Added MissionSoundPauseRuleTest covering 39.999/40.000/40.001 s boundaries, 10-minute tap streaks, kept Maths progress, Squats/Running touch keeping sound paused, 20/120 s limits, and 30 s/50 s process-kill restarts.

### Changed
- [verified] Changed StartMission to always pause alarm sound and vibration immediately and made the pause window inclusive up to now <= deadline.
- [verified] Changed mission timeout handling so sound returns in the current mode (NORMAL or EXTRA_LOUD) with 600 ms vibration while keeping all mission progress intact.
- [verified] Hid Mute during mission and Max mutes from Edit Alarm Advanced settings (keeping DB columns ignored) and updated Mission time limit helper text.

### Fixed

### Known limits
- [verified] Any mission tap, step, or squat counts as activity and does not prove the user is awake.
- [partial] On-device lock-screen timing, MissionTimeoutReceiver wakeups, and live speaker audio behavior require a connected Android phone.

## [0.2.11] - 2026-12-21
### Added
- [verified] Added AlarmSession.timelapseUri, SessionEvent.SetTimelapseUri, and SettingsStore.keepOriginalFrames (default false).
- [verified] Added TimelapseEncodeLogic and TimelapseEncodeService (foreground specialUse, channel timelapse_encode, H.264 MediaCodec Surface encoder at 30 fps, MediaMetadataRetriever verification, MediaStore API 29+ / ExternalFiles+FileProvider API 26-28).
- [verified] Added TimelapseEncodeScreen (Making your timelapse progress + Cancel + retry) and shared SessionCompleteSummaryContent with thumbnail, Play, Share, and Done.
- [verified] Added HomeScreen unfinished timelapse recovery card (Finish it and Delete confirm dialog) plus orphaned IS_PENDING gallery cleanup on startup.
- [verified] Added TimelapseEncodeTest covering 90-frame duration, 1800-frame single-bitmap memory bound, 0 frames, corrupt JPEG skip, odd dimensions, storage full, cancel, restart, API 28 path, and Play/Share intents.

### Changed
- [verified] Fixed TimelapseService.onDestroy to keep meta.json finished=false until TimelapseEncodeService completes and wired test-end auto-encode.
- [verified] Hooked MonitorCoordinator.onMonitorCompletedHook and DebugMonitorFinishAction to stop capture and encode automatically when finishing in STAND mode.
- [verified] Added FileProvider paths, timelapse_encode queries, and TimelapseEncodeRoute in navigation and MainActivity.

### Fixed

### Known limits
- [verified] Encoding time depends on device hardware; 1,800 frames can take several minutes and some galleries index new videos with a short delay.
- [partial] Live hardware MediaCodec/MediaMuxer encoding, MediaMetadataRetriever thumbnailing, and gallery playback require a connected Android phone.

## [0.2.10] - 2026-12-21
### Added
- [verified] Added CameraX 1.7.0 (camera-core, camera-camera2, camera-lifecycle, camera-view) and lifecycle-service 2.10.0 dependencies plus CAMERA and FOREGROUND_SERVICE_CAMERA permissions.
- [verified] Added MonitorMode (SCREEN/STAND), SetMonitorMode event, and SettingsStore timelapseIntervalSec (2-5 s) and timelapseFrameSize (640/960).
- [verified] Added TimelapseLogic, TimelapseFrameEncoder (YUV_420_888 to rotated even-sized JPEG at quality 70), and TimelapseService (LifecycleService, foreground type camera, meta.json flush every 20 frames, restart-safe resume notification).
- [verified] Added TimelapseSetupScreen (Front/Back chips, PreviewView, 300 MB storage check), StudyStandScreen (0.01 brightness, KEEP_SCREEN_ON, double-tap brighten 10 s, Stop timelapse), Settings controls, and Developer 1-minute test.
- [verified] Added TimelapseLogicTest covering 60 s/2 s frame rate, even portrait/landscape sizing, storage/heat/battery guards, meta.json, restart safety, and MonitorMode reducer.

### Changed
- [verified] Wired MonitorCoordinator onMonitorEnteredHook in AppContainer to enter STAND mode when timelapseEnabled and camera is permitted/available, else fall back to SCREEN with E_CAMERA_UNAVAILABLE.
- [verified] Added TimelapseSetupRoute and StudyStandRoute in RiseupRoutes/RiseupNavigation, EXTRA_OPEN_STUDY_STAND in MainActivity, and fallback banner on MonitorStatusScreen.

### Fixed

### Known limits
- [verified] Some OEM phones stop camera capture when the app is killed; long sessions consume battery and heat and should stay charging.
- [partial] On-device camera preview, 30-frame capture, swipe-from-recents restart behavior, and screen-off capture require a connected Android phone.

## [0.2.9] - 2026-12-21
### Added
- [verified] Added WakeUpCheckUiLogic.kt (normalizeWakePhrase, isWakePhraseMatch, formatters, 300 ms tap guard, paste blocker, WakeWaitUiActionBus).
- [verified] Added WakeUpCheckNotifications.kt with silent wake_wait (IMPORTANCE_LOW, Turn off now action) and wake_check (IMPORTANCE_HIGH, null sound, no vibration, full-screen intent) channels.
- [verified] Added WakeWaitScreen (countdown, Turn off now phrase sheet with no paste/autocorrect/autofill, Emergency) and WakeCheckPromptScreen (100 s bar, 300 ms tap guard, Back consumed, Time is up., Emergency).
- [verified] Added WakeUpCheckUiTest covering phrase normalization/edge cases, tap guard, 99.9 s vs 100.0 s race, double tap, turn-off, and mid-check process restore.

### Changed
- [verified] Extended WakeUpCheckFlowCoordinator with turnOffFromWakeWait, confirmAwake (deadline-wins mutex), and notification callbacks wired in AppContainer.
- [verified] Updated MainActivity to route and silently wake screen for WAKE_CHECK, stop AlarmRingingService in WAKE_WAIT/WAKE_CHECK, and open Turn off now sheet from notification action.
- [verified] Added WakeWaitRoute and WakeCheckPromptRoute in RiseupRoutes/RiseupNavigation and cleared wake notifications on state exit.

### Fixed

### Known limits
- [verified] A very sleepy person can still tap Yes, I am up; Wake Up Check reduces falling back asleep rather than proving alertness.
- [partial] On-device silent full-screen wake, dumpsys notification channel verification, and 130% font rendering require a connected Android phone.

## [0.2.8] - 2026-12-21
### Added
- [verified] Added SessionState WAKE_WAIT/WAKE_CHECK, RingReason.WAKE_CHECK, wakeWaitEndsAt/wakeCheckDeadline fields, and StartWakeWait/WakeWaitEnded/WakeCheckFailed events.
- [verified] Added WakeUpCheckEngine (WAKE_CHECK_SECONDS=100, WAKE_PHRASE, decideAfterPrep, AndroidWakeUpCheckAlarmPort, WakeUpCheckFlowCoordinator) plus WakeWaitReceiver and WakeCheckDeadlineReceiver.
- [verified] Added BootRecoveryAction ResumeWakeWait, WakeWaitEndAndPrompt, ResumeWakeCheck, and WakeCheckFailAndRing wired in AppContainer.
- [verified] Added Developer menu items Skip wake wait now and Wake wait = 1 minute (debug).
- [verified] Added WakeUpCheckLogicTest covering reducer rows, 2x2 decideAfterPrep table, exact boundaries, reboot recovery, EXTRA_LOUD re-ring with original missions, and cycle restart.

### Changed
- [verified] Updated RingingBehaviorLogic.initialAudioModeForReason so RingReason.WAKE_CHECK starts in AudioMode.EXTRA_LOUD and MissionTimeoutLogic so it uses 40 s.
- [verified] Routed PrepTransitionCoordinator, MissionHostViewModel, and MissionsDoneScreen through decideAfterPrep; WAKE_CHECK completion skips MissionsDone and Prep.
- [verified] Updated ShieldPolicy.isEnforcedSessionState and RiseupNavigation for WAKE_WAIT and WAKE_CHECK.
- [verified] Updated SessionReducerTest validByState map with WAKE_WAIT and WAKE_CHECK to satisfy its SessionState.entries loop.

### Fixed

### Known limits
- [verified] showWakeCheckPrompt() is a stub logging "TODO prompt 31"; Wake Up Check UI and notifications are deferred to the next prompt.
- [partial] On-device wait timer, re-ring, cycle repeat, and reboot recovery require a connected Android phone.

## [0.2.7] - 2026-12-21
### Added
- [verified] Added PreRingLock.kt (isAlarmLocked, lockedUntil, formatLockUntilTime, AlarmLockedException, PreRingLockDebugOverride).
- [verified] Added Locked until chip, disabled switch, lock snackbar, and swipe snap-back on HomeScreen/HomeComponents.
- [verified] Added locked banner, read-only controls, disabled Save, and touch-absorbing TimePicker guard on EditAlarmScreen.
- [verified] Added debug-only Ignore pre-ring lock switch in src/debug DebugSettingsExtras with no-op stub in src/release.
- [verified] Added PreRingLockTest covering exact boundaries, 600 min daily lock, disabled/one-time alarms, DST, timezone changes, repository refusals, and Edit save race.

### Changed
- [verified] Updated AlarmRepository update, setEnabled, and deleteById to return Result<Unit> and added system bypass methods.
- [verified] Updated AlarmReceiverLogic one-time post-fire disable path to call AlarmRepository.setEnabledSystem.

### Fixed

### Known limits
- [verified] Pre-ring lock is friction, not security; users can create another alarm, change the clock, force stop, or uninstall.
- [partial] On-device wait-for-window, swipe snap-back, and read-only TimePicker interaction require a connected Android phone.

## [0.2.6] - 2026-12-21
### Added
- [verified] Added SessionState.SNOOZED, snoozeCount and snoozeUntil fields, and Snooze/SnoozeEnd reducer events and rows.
- [verified] Added SnoozeEngine (pure helpers, SnoozeScheduler with setAlarmClock, alarm_snooze silent notification, SnoozeCoordinator) and SnoozeReceiver.
- [verified] Added SnoozedScreen, SnoozedRoute, ringing screen snooze button with remaining count, and BootRecoveryAction ResumeSnooze/SnoozeEndAndRing.
- [verified] Added SnoozeTest covering reducer rows, illegal transitions, limits, exact timing, process kill, boot recovery, shield bypass, and legacy JSON.

### Changed
- [verified] Updated ShieldPolicy.isEnforcedSessionState to leave SNOOZED unenforced and AlarmReceiver/AlarmRingingService to clear stale snooze artifacts.
- [verified] Updated SessionReducerTest validByState map with SessionState.SNOOZED to satisfy its exhaustive SessionState.entries loop.

### Fixed

### Known limits
- [not found] Not found in code: wake_sessions table and computeStreak function (snoozes do not affect any streak).
- [partial] On-device swipe-away, reboot, wake-lock release, and silent notification checks require a connected Android phone.

## [0.2.5] - 2026-12-21
### Added
- [verified] Added missionLastProgressAt and muteCount fields to AlarmSession plus StartMissionAt and MissionTimeoutReset events.
- [verified] Added MissionTimeoutLogic (MissionActivityClock, MissionUiBus, deadline and mute helpers) and MissionTimeoutReceiver/MissionTimeoutScheduler.
- [verified] Added mission countdown bar (accent to danger in last 10 s), mute status texts, and timeout banner in MissionHostScreen.
- [verified] Added MissionTimeoutAndMuteTest covering deadline boundaries, restart persistence, mute limits, repeated timeouts, and legacy JSON.

### Changed
- [verified] Removed local 90 s idle reset loops from Maths, Squats, Spot Running, and Straight Running runners in favor of AlarmRingingService.
- [verified] Updated 4 existing mission idle tests to read Alarm.missionTimeoutSec (default 40 s).
- [verified] Updated AlarmAudioPlayer.setMuted to stop and restore vibration along with audio gain.

### Fixed

### Known limits
- [partial] On-device locked-screen timeout and backup alarm behavior require a connected Android phone.

## [0.2.4] - 2026-12-21
### Added
- [verified] Added ringStartedAt, EndReason.AUTO_DISMISSED, and SessionEvent.AutoDismiss to AlarmSession and SessionReducer.
- [verified] Added RingingBehaviorLogic (AudioMode, 700-1100 Hz siren sweep PCM, extra loud deadline, configurable ramp, label schedule, auto-dismiss helpers).
- [verified] Added LabelVoiceSpeaker (TextToSpeech on USAGE_ALARM with 40% ducking and E_TTS_INIT logging) and AutoDismissReceiver/AutoDismissScheduler.
- [verified] Added Developer menu items for Fire test alarm now (full flow) and 10 s extra loud override for next alarm.
- [verified] Added RingingBehaviorsTest covering extra loud boundaries, restart timing, TTS schedule, auto stop, legacy JSON decode, and siren PCM.

### Changed
- [verified] Extended AlarmAudioPlayer with setMode(NORMAL/EXTRA_LOUD), setMuted, setDucking, stronger siren vibration, and alarm.rampSeconds.
- [verified] Wired extra loud deadline from ringStartedAt, TTS loop, and auto stop alarm into AlarmRingingService and registered AutoDismissReceiver.

### Fixed

### Known limits
- [not found] Not found in code: wake_sessions table and computeStreak function (EndReason.AUTO_DISMISSED is ready for when they are added).
- [verified] The extra loud siren is harsher rather than louder when STREAM_ALARM is already at maximum.
- [partial] On-device siren speaker routing, TTS voice playback, and auto-stop notification require a connected Android phone.

## [0.2.3] - 2026-12-21
### Added
- [verified] Added 15 new columns to Alarm entity with matching @ColumnInfo defaultValue entries and Room schema 3.json.
- [verified] Added RiseupDatabase MIGRATION_1_2 (no-op bridge) and MIGRATION_2_3 (15 ALTER TABLE statements) and registered them in AppContainer.
- [verified] Added 9 validation errors and range constants in AlarmValidation.kt for all new per-alarm fields.
- [verified] Added AdvancedAlarmSection.kt with grouped SettingRow items and bottom sheets (Ringing, Missions, Safety, After wake up).
- [verified] Added AdvancedAlarmSettingsTest covering validation boundaries, duplicate/undo preservation, schema v3 parity, and sheet process death.

### Changed
- [verified] Extended AlarmDraft, Alarm.toDraft, AlarmDraft.toAlarm, and EditAlarmViewModel with all 15 fields and activeAdvancedSheet in SavedStateHandle.
- [verified] Wired AdvancedAlarmSection and validation strings into EditAlarmScreen.kt.

### Fixed

### Known limits
- [verified] Repository had schema v1 only (1.json, no 2.json); MIGRATION_1_2 bridges v1 to v2 without modifying 1.json.
- [verified] Advanced values are saved only; ringing, snooze, lock, voice, check, and timelapse behaviors are excluded from this version.

## [0.2.2] - 2026-12-21
### Added
- [verified] Added SetupWizardLogic, SetupWizardViewModel, SetupWizardScreen, SetupWizardStepCard, and SetupWizardComponents (ToggleHint, SetupProgressBar, SetupReadyRing).
- [verified] Added dndConfirmed preference in ReliabilityStore and buildDndSettingsIntents / buildBatterySettingsFallbackIntents in ReliabilityIntents.
- [verified] Added CheckCircleOutlineIcon in RiseupIcons.kt and exact setup wizard strings in strings.xml.
- [verified] Added SetupWizardRoute in RiseupRoutes.kt and SetupWizardLogicTest covering the API x OEM x Running x Timelapse matrix and 12-word instruction limit.

### Changed
- [verified] Routed onboarding end, Reliability Center Setup guide button, ReliabilityGate Fix now, and Home banner to the setup wizard.
- [verified] Replaced Home banner text with Finish setup ({n} left) counting remaining setup steps.

### Fixed

### Known limits
- [verified] Autostart and Do Not Disturb cannot be detected automatically; Done reflects user confirmation.
- [partial] Camera wizard step logic is covered in the matrix test, while timelapse and camera permission do not exist in Riseup yet.
- [partial] On-device 130% font check and live Settings return flow require a connected Android phone.

## [0.2.1] - 2026-12-21
### Added
- [verified] Added dark and light green palette tokens including onAccent in RiseupTokens.kt and colors.xml.
- [verified] Added TimeLarge (40 sp ExtraBold, tnum) typography token and updated docs/UI_RULES.md.
- [verified] Added reduceMotion preference in SettingsStore and a Reduce motion switch in Settings.
- [verified] Added Maths, Squats, and Running 24 dp Compose outline icons in RiseupIcons.kt.
- [verified] Added adaptive launcher vector icon (green glyph on #0A100C), monochrome layer, and ic_stat_alarm icon.
- [verified] Added docs/RELEASE_NOTES_RULE.md, version_history.json, CHANGELOG.md, and VersionHistorySyncTest.
- [verified] [approximate] Added 10-second alarm audio and vibration pause on mission start (from commit ef9079f, originally 0.1.23).

### Changed
- [verified] Updated primary and secondary buttons to 56 dp pill shape with accent/onAccent and outline styles.
- [verified] Updated RingingScreen glow to pulse accent to accentAlt (danger to accent for RELAPSE) via graphicsLayer alpha.
- [verified] Polished AlarmCard with 88 dp min height, TimeLarge, repeat summary, mission icons, and textMuted when disabled.
- [verified] Hoisted Home countdown ticker into heroTimerState so only the hero card recomposes per tick.
- [verified] Switched all notification builders to R.drawable.ic_stat_alarm.
- [verified] Updated RiseupContrastTest to assert all required dark and light green palette contrast ratios.

### Fixed
- [verified] Stopped ringing glow animation when Reduce motion is enabled (static 60% alpha) or screen is not visible.
- [verified] Disabled Maths wrong-answer shake animation when Reduce motion is enabled.

### Known limits
- [verified] Light accentAlt (#65A30D) with white onAccent (#FFFFFF) is measured and printed for transparency.
- [not found] Not found in code: in-app Version history screen (deferred because this prompt excludes new screens).
- [partial] Cold start adb benchmark and on-device 130% font check require a connected Android phone.

## [0.2.0] - 2026-12-16
### Added
- [verified] [approximate] Added ShieldWindowFilterTest covering unfocused window filtering (squashed in ef9079f, originally 0.1.22).

### Changed
- [verified] [approximate] Updated RiseupAccessibilityService and ShieldPolicy to skip unfocused background windows and debounce overlay flashes.

### Fixed
- [verified] [approximate] Fixed repeated black overlay blinking loop observed on Redmi HyperOS during active alarms.

### Known limits
- [verified] Commit ef9079f combined 0.1.22 and 0.1.23 changes under versionCode 23; versionCode 22 is mapped to 0.2.0 per scheme.

## [0.1.21] - 2026-12-16
### Added
- [verified] Added InactivityCheckReceiver, WakeupCheckTimeoutReceiver, WakeupCheckLogic, and WakeupCheckCoordinator.
- [verified] Added WakeupCheckOverlayController (TYPE_ACCESSIBILITY_OVERLAY) and WakeupCheckScreen notification fallback.
- [verified] Added Settings controls for inactivity check (5 to 20 min) and study session length (30, 45, 60, 90 min).
- [verified] Added WakeupCheckTest unit tests.

### Changed
- [verified] Tightened inactivity limit to 5 min when other accessibility services are enabled.

### Fixed

### Known limits
- [verified] Without the accessibility service enabled, wake-up checks fall back to a heads-up notification.

## [0.1.20] - 2026-12-16
### Added
- [verified] Added MonitorService (specialUse), MonitorEngine, MonitorStateStore, MonitorRelapseReceiver, and MonitorEndReceiver.
- [verified] Added MonitorStatusScreen, relapse UI message, Settings screen-off limit (3 to 10 min), and MonitorEngineTest.

### Changed
- [verified] Updated relapse flow to skip prep and return to monitoring with the same monitorEndsAt deadline.

### Fixed

### Known limits
- [verified] Keeping the screen on with a looping video is addressed by the inactivity check in 0.1.21.

## [0.1.19] - 2026-12-16
### Added
- [verified] Added MissionsDoneScreen, PrepScreen, PrepEngine, PrepEndReceiver, SoftChimePlayer, and MonitorPlaceholderScreen.
- [verified] Added PrepFlowTest unit tests and clock-jump logging.

### Changed
- [verified] Connected ResumePrep and FinishOrMonitor hooks inside RecoveryCoordinator.

### Fixed

### Known limits
- [verified] Manual wall-clock changes can shorten or lengthen prep time.

## [0.1.18] - 2026-12-16
### Added
- [verified] Added EmergencyExitController, EmergencyExitComponents, and EmergencyExitTest.
- [verified] Added monthly pass tracking and rollover in SettingsStore plus Settings stepper (0 to 5).
- [verified] Added ACTION_DIAL tel:112 manifest query and dialer allowlist in ShieldPolicy.

### Changed

### Fixed

### Known limits
- [verified] Emergency exit is a safety valve and not a lock against intentional misuse.

## [0.1.17] - 2026-12-16
### Added
- [verified] Added ShieldGuideScreen, AccessibilityInspector, ShieldGuardOverlayController, and ShieldGuideAndOverlayTest.
- [verified] Added Shield during alarms switch in SettingsStore and SettingsScreen.

### Changed
- [verified] Added accessibility shield and other-accessibility-apps rows to ReliabilityScreen and links to OnboardingScreen.

### Fixed

### Known limits
- [verified] Android 13+ requires allowing restricted settings manually for sideloaded accessibility services.

## [0.1.16] - 2026-12-16
### Added
- [verified] Added RiseupAccessibilityService, ShieldPolicy, ShieldCoordinator, riseup_accessibility_service.xml, and ShieldPolicyTest.
- [verified] Added Developer Shield test mode (2 min).

### Changed
- [verified] Added Settings intent queries and accessibility service declaration to AndroidManifest.xml.

### Fixed

### Known limits
- [verified] Power-off, Safe mode, adb, or force-stop before an alarm starts can bypass the shield.

## [0.1.15] - 2026-12-16
### Added
- [verified] Added WorkManager (2.12.0), AlarmWatchdog, RecoveryCoordinator, and RecoveryAndWatchdogTest.
- [verified] Added 60-second alarm self-test in ReliabilityScreen and cancel/watchdog controls in Developer menu.

### Changed
- [verified] Updated RescheduleReceiver, RiseupApp, and MainActivity to invoke recovery checks.

### Fixed

### Known limits
- [verified] After Force stop in Android Settings, neither alarms nor the watchdog run until the app is reopened.

## [0.1.14] - 2026-12-16
### Added
- [verified] Added ReliabilityChecker, OemGuidance, ReliabilityIntents, ReliabilityStore, ReliabilityScreen, and ReliabilityCheckerTest.
- [verified] Added ReliabilityGateDialog and dismissible Home reliability banner.

### Changed
- [verified] Connected save and enable gating through ReliabilityGate and added Reliability entry points.

### Fixed

### Known limits
- [verified] OEM autostart cannot be verified programmatically and relies on manual user confirmation.

## [0.1.13] - 2026-12-16
### Added
- [verified] Added HeadingProvider, PdrTracker, StraightRunningController, StraightRunningMissionRunner, and SensorLabPathPlot.
- [verified] Added Settings height row (120 to 220 cm) and StraightRunningControllerTest.

### Changed
- [verified] Registered straight-line Running mission in MissionRegistry without Maths fallback.

### Fixed

### Known limits
- [verified] Magnets, metal, cases, and pocket carry can disturb compass heading accuracy.

## [0.1.12] - 2026-12-16
### Added
- [verified] Added StepFilter, SpotRunningController, SpotRunningMissionRunner, and EditAlarmPermissionGate.
- [verified] Added SpotRunningControllerTest and StepFilterAndCadenceTest.

### Changed
- [verified] Updated MissionRegistry to map SPOT running and SensorLabScreen to display accepted and rejected steps.

### Fixed

### Known limits
- [verified] Step filters reduce hand-shaking cheating but cannot completely eliminate it.

## [0.1.11] - 2026-12-16
### Added
- [verified] Added SquatDetector, SquatsMissionController, SquatsMissionRunner, and squat unit tests (DevConfigTest, SensorHubLogicTest).
- [verified] Added squat state and reject reason readout to SensorLabScreen.

### Changed
- [verified] Mapped Squats missions in MissionRegistry to SquatsMissionRunner.

### Fixed

### Known limits
- [verified] Default tilt (35 deg), gyro (2.5 rad/s), and peak (1.5 m/s2) thresholds may need tuning per phone in Sensor Lab.

## [0.1.10] - 2026-12-16
### Added
- [verified] Added SensorHub, SensorMetrics, DevConfig, DevConfigStore, DevConfigSection, SensorLabPermission, and SensorLabScreen.
- [verified] Added ACTIVITY_RECOGNITION permission declaration in AndroidManifest.xml.

### Changed
- [verified] Added Sensor Lab navigation route and Developer menu link.

### Fixed

### Known limits
- [verified] Sensor availability depends on device hardware.

## [0.1.9] - 2026-12-16
### Added
- [verified] Added MissionRegistry, MissionHostViewModel, MissionHostScreen, MathsProblem, MathsMissionController, and MathsMissionRunner.
- [verified] Added MathsMissionTest, MissionHostViewModelTest, and Developer Force finish session item.

### Changed
- [verified] Updated MissionPlaceholderRoute to launch MissionHostScreen.

### Fixed

### Known limits
- [verified] Squats and Running temporarily fell back to Maths until versions 0.1.11 to 0.1.13.

## [0.1.8] - 2026-12-16
### Added
- [verified] [approximate] Added AlarmAudioLogic, AlarmAudioPlayer, AlarmAudioLogicTest, and Developer 10 s audio preview (squashed in b90f149).

### Changed
- [verified] [approximate] Wired AlarmAudioPlayer and volume lock into AlarmRingingService and volume key blocking into MainActivity.

### Fixed

### Known limits
- [verified] Some OEMs override preferred speaker routing or volume panel locks.

## [0.1.7] - 2026-12-16
### Added
- [verified] Added AlarmRingingService (mediaPlayback), AlarmRingingPolicy, RingingScreen, MissionPlaceholderScreen, and AlarmRingingPolicyTest.

### Changed
- [verified] Updated MainActivity for lock-screen display and session-driven navigation in RiseupNavigation.

### Fixed

### Known limits
- [verified] Some phones show a heads-up notification instead of a full-screen activity due to OEM limits.

## [0.1.6] - 2026-12-16
### Added
- [verified] Added RealAlarmScheduler, AlarmReceiver, AlarmReceiverLogic, RescheduleReceiver, AlarmMetaStore, AlarmNotificationHelper, and PermissionDialogs.
- [verified] Added exact-alarm, boot-completed, and post-notifications manifest permissions and AlarmEngineTest.

### Changed
- [verified] Replaced NoOpAlarmScheduler with RealAlarmScheduler in AppContainer.

### Fixed

### Known limits
- [verified] Settings > Force stop cancels all alarms until Riseup is opened again.

## [0.1.5] - 2026-12-16
### Added
- [verified] Added AppLog (500-line ring buffer), DiagnosticsScreen, 7-tap Developer unlock in SettingsScreen, and AppLogTest.
- [verified] Added AlarmSession, SessionReducer, SessionRepository, SessionReducerTest, and SessionRepositoryTest.

### Changed
- [verified] Added DiagnosticsRoute to RiseupRoutes and RiseupNavigation.

### Fixed

### Known limits
- [verified] Session UI screens were added in later versions starting at 0.1.7.

## [0.1.4] - 2026-12-16
### Added
- [verified] Added AlarmDraft, EditAlarmViewModel, EditAlarmScreen, EditAlarmSections, MissionPickerSheet, ReliabilityGate, and EditAlarmViewModelTest.

### Changed
- [verified] Connected EditRoute to EditAlarmScreen in RiseupNavigation.

### Fixed

### Known limits
- [verified] Mission runners and real alarm scheduling arrived in subsequent versions.

## [0.1.3] - 2026-12-16
### Added
- [verified] Added HomeViewModel, HomeScreen, HomeComponents, HomeFormatters, AlarmSchedulerPort, NoOpAlarmScheduler, and debug sample alarm seed.
- [verified] Added HomeFormattersTest and HomeViewModelTest.

### Changed
- [verified] Connected HomeRoute to HomeScreen and SettingsRoute to SettingsScreen.

### Fixed

### Known limits
- [verified] Alarm scheduling remained a no-op until 0.1.6.

## [0.1.2] - 2026-12-16
### Added
- [verified] [approximate] Added Alarm, AlarmDao, AlarmRepository, RiseupDatabase (schema 1.json), MissionConfig, AlarmValidation, NextTrigger, SettingsStore, and AppContainer (squashed in cbec0bf).
- [verified] [approximate] Added AlarmRepositoryAndSettingsTest, AlarmValidationAndCodecTest, and NextTriggerTest.

### Changed
- [verified] [approximate] Initialized AppContainer in RiseupApp.onCreate.

### Fixed

### Known limits
- [verified] Commit cbec0bf combined 0.1.2 data layer and 0.1.3 Home UI under versionCode 3.

## [0.1.1] - 2026-12-16
### Added
- [verified] Added RiseupApp, AppConfig, RiseupTokens, Theme, RiseupIcons, RiseupRoutes, RiseupNavigation, PlaceholderScreen, and strings.xml.
- [verified] Added docs/UI_RULES.md and RiseupShellTest.

### Changed

### Fixed

### Known limits
- [verified] Contained placeholder screens only with zero permissions and no database or scheduling.
