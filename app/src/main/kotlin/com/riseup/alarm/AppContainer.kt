package com.riseup.alarm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.RiseupDatabase
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.riseupSettingsDataStore
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfigStore
import com.riseup.alarm.diag.riseupDevConfigDataStore
import com.riseup.alarm.engine.AlarmMetaStore
import com.riseup.alarm.engine.AlarmRingingService
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.AndroidInactivityAlarmPort
import com.riseup.alarm.engine.AndroidMonitorAlarmPort
import com.riseup.alarm.engine.AndroidPrepAlarmPort
import com.riseup.alarm.engine.AndroidTimelapseStartAlarmPort
import com.riseup.alarm.engine.InactivityAlarmPort
import com.riseup.alarm.engine.MonitorAlarmPort
import com.riseup.alarm.engine.MonitorCoordinator
import com.riseup.alarm.engine.MonitorService
import com.riseup.alarm.engine.MonitorStateStore
import com.riseup.alarm.engine.PrepAlarmPort
import com.riseup.alarm.engine.PrepDebugOverrides
import com.riseup.alarm.engine.PrepTransitionCoordinator
import com.riseup.alarm.engine.RealAlarmScheduler
import com.riseup.alarm.engine.RealReliabilityGate
import com.riseup.alarm.engine.RecoveryCoordinator
import com.riseup.alarm.engine.ReliabilityGate
import com.riseup.alarm.engine.SoftChimePlayer
import com.riseup.alarm.engine.SnoozeCoordinator
import com.riseup.alarm.engine.SnoozeNotificationHelper
import com.riseup.alarm.engine.SnoozeScheduler
import com.riseup.alarm.engine.AndroidWakeUpCheckAlarmPort
import com.riseup.alarm.engine.TimelapseStartAlarmPort
import com.riseup.alarm.engine.TimelapseStartCoordinator
import com.riseup.alarm.engine.TimelapseStartNotifier
import com.riseup.alarm.engine.WakeUpCheckAlarmPort
import com.riseup.alarm.engine.WakeUpCheckFlowCoordinator
import com.riseup.alarm.engine.WakeWaitAndCheckNotifier
import com.riseup.alarm.engine.WakeupCheckCoordinator
import com.riseup.alarm.engine.WakeupCheckNotificationHelper
import com.riseup.alarm.engine.resolveEffectiveMonitorMinutes
import com.riseup.alarm.engine.riseupMonitorDataStore
import com.riseup.alarm.shield.AccessibilityInspector
import com.riseup.alarm.shield.InteractionClock
import com.riseup.alarm.shield.RiseupAccessibilityService
import com.riseup.alarm.shield.isAudioCallModeActive
import com.riseup.alarm.shield.ShieldCoordinator
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.timelapse.LOG_CAMERA_UNAVAILABLE
import com.riseup.alarm.timelapse.TimelapseEncodeService
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.timelapse.TimelapseService
import com.riseup.alarm.timelapse.scanUnfinishedTimelapses
import com.riseup.alarm.engine.riseupAlarmMetaDataStore
import com.riseup.alarm.reliability.AndroidReliabilitySignalReader
import com.riseup.alarm.reliability.ReliabilityChecker
import com.riseup.alarm.reliability.ReliabilitySignalReader
import com.riseup.alarm.reliability.ReliabilityStore
import com.riseup.alarm.reliability.riseupReliabilityDataStore
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.riseupSessionDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

object AppContainer {
    lateinit var db: RiseupDatabase
        private set

    lateinit var alarmRepository: AlarmRepository
        private set

    lateinit var settingsStore: SettingsStore
        private set

    lateinit var sessionRepository: SessionRepository
        private set

    lateinit var alarmMetaStore: AlarmMetaStore
        private set

    lateinit var realAlarmScheduler: RealAlarmScheduler
        private set

    lateinit var scheduler: AlarmSchedulerPort
        private set

    lateinit var reliabilityGate: ReliabilityGate
        private set

    lateinit var devConfigStore: DevConfigStore
        private set

    lateinit var reliabilityStore: ReliabilityStore
        private set

    lateinit var reliabilityChecker: ReliabilityChecker
        private set

    lateinit var reliabilitySignalReader: ReliabilitySignalReader
        private set

    lateinit var recoveryCoordinator: RecoveryCoordinator
        private set
    lateinit var snoozeCoordinator: SnoozeCoordinator
        private set
    lateinit var prepAlarmPort: PrepAlarmPort
        private set
    lateinit var prepTransitionCoordinator: PrepTransitionCoordinator
        private set
    lateinit var monitorStateStore: MonitorStateStore
        private set
    lateinit var monitorAlarmPort: MonitorAlarmPort
        private set
    lateinit var monitorCoordinator: MonitorCoordinator
        private set
    lateinit var inactivityAlarmPort: InactivityAlarmPort
        private set
    lateinit var wakeupCheckCoordinator: WakeupCheckCoordinator
        private set
    lateinit var wakeUpCheckAlarmPort: WakeUpCheckAlarmPort
        private set
    lateinit var wakeUpCheckFlowCoordinator: WakeUpCheckFlowCoordinator
        private set
    lateinit var timelapseStartAlarmPort: TimelapseStartAlarmPort
        private set
    lateinit var timelapseStartCoordinator: TimelapseStartCoordinator
        private set
    lateinit var shieldCoordinator: ShieldCoordinator
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        if (::db.isInitialized) return
        val appContext = context.applicationContext
        AppLog.init(appContext.filesDir)
        AppLog.log("I", "App", "app started")
        val database = Room.databaseBuilder(
            appContext,
            RiseupDatabase::class.java,
            RiseupDatabase.DATABASE_NAME,
        )
            .addMigrations(
                RiseupDatabase.MIGRATION_1_2,
                RiseupDatabase.MIGRATION_2_3,
                RiseupDatabase.MIGRATION_3_4,
            )
            .build()
        db = database
        alarmRepository = AlarmRepository(database.alarmDao())
        settingsStore = SettingsStore(appContext.riseupSettingsDataStore)
        sessionRepository = SessionRepository(appContext.riseupSessionDataStore)
        alarmMetaStore = AlarmMetaStore(appContext.riseupAlarmMetaDataStore)
        devConfigStore = DevConfigStore(appContext.riseupDevConfigDataStore)
        reliabilityStore = ReliabilityStore(appContext.riseupReliabilityDataStore)
        shieldCoordinator = ShieldCoordinator()
        appScope.launch {
            settingsStore.settings
                .map { it.shieldDuringAlarms }
                .distinctUntilChanged()
                .collect { enabled ->
                    shieldCoordinator.setShieldSettingEnabled(enabled)
                }
        }
        val signalReader = AndroidReliabilitySignalReader(
            context = appContext,
            onOtherAccessibilityServices = { services ->
                shieldCoordinator.updateOtherAccessibilityServices(services)
            },
        )
        reliabilitySignalReader = signalReader
        reliabilityChecker = ReliabilityChecker(
            signalReader = signalReader,
            reliabilityStore = reliabilityStore,
            alarmRepository = alarmRepository,
        )
        val realScheduler = RealAlarmScheduler(
            context = appContext,
            repository = alarmRepository,
        )
        realAlarmScheduler = realScheduler
        scheduler = realScheduler
        reliabilityGate = RealReliabilityGate(reliabilityChecker)
        val androidPrepPort = AndroidPrepAlarmPort(appContext)
        prepAlarmPort = androidPrepPort
        monitorStateStore = MonitorStateStore(appContext.riseupMonitorDataStore)
        val androidInactivityPort = AndroidInactivityAlarmPort(appContext)
        inactivityAlarmPort = androidInactivityPort
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeupCheckCoordinator = WakeupCheckCoordinator(
            sessionRepository = sessionRepository,
            monitorStateStore = monitorStateStore,
            alarmPort = androidInactivityPort,
            isAccessibilityShieldEnabled = {
                AccessibilityInspector.isShieldEnabled(appContext) &&
                    RiseupAccessibilityService.isServiceConnected
            },
            otherAccessibilityServicesProvider = {
                AccessibilityInspector.inspect(appContext).otherAccessibilityServices
            },
            isScreenInteractive = { powerManager?.isInteractive ?: true },
            isCallActive = { isAudioCallModeActive(audioManager?.mode ?: AudioManager.MODE_NORMAL) },
            getLastInteractionAt = { InteractionClock.lastInteractionAt },
            setLastInteractionAt = { ts -> InteractionClock.recordInteraction(ts) },
            onTriggerRelapse = {
                monitorCoordinator.onRelapseAlarmFired(
                    nowMillis = System.currentTimeMillis(),
                    isScreenInteractive = false,
                )
            },
            onShowOverlay = { check, onTap ->
                RiseupAccessibilityService.showWakeupCheckOverlay(check, onTap)
            },
            onDismissOverlay = {
                RiseupAccessibilityService.dismissWakeupCheckOverlay()
            },
            onPostFallbackNotification = {
                WakeupCheckNotificationHelper.showFallbackNotification(appContext)
            },
            onCancelFallbackNotification = {
                WakeupCheckNotificationHelper.cancelFallbackNotification(appContext)
            },
            screenSizeDpProvider = {
                val dm = appContext.resources.displayMetrics
                val d = dm.density.coerceAtLeast(1f)
                (dm.widthPixels / d) to (dm.heightPixels / d)
            },
        ).also { coord ->
            coord.overlayTapListener = { tapped ->
                appScope.launch { coord.onAnswerTapped(tapped) }
            }
        }
        val androidMonitorPort = AndroidMonitorAlarmPort(appContext)
        monitorAlarmPort = androidMonitorPort
        monitorCoordinator = MonitorCoordinator(
            sessionRepository = sessionRepository,
            monitorStateStore = monitorStateStore,
            monitorAlarmPort = androidMonitorPort,
            startMonitorService = { MonitorService.start(appContext) },
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
            onMonitorEnteredHook = { now, alarmId ->
                wakeupCheckCoordinator.onMonitorStarted(now, alarmId)
                val currentSession = sessionRepository.session.value
                if (currentSession.monitorMode == MonitorMode.STAND) {
                    if (!TimelapseRuntime.snapshot.value.isRecording &&
                        !TimelapseRuntime.snapshot.value.openStudyStandRequested
                    ) {
                        val prefs = monitorStateStore.current()
                        val sid = prefs.savedTimelapseSessionId.ifBlank { "tl_$now" }
                        TimelapseRuntime.requestOpenStudyStand(
                            sessionId = sid,
                            useFrontCamera = prefs.savedTimelapseUseFront,
                        )
                    }
                } else {
                    val alarm = if (alarmId > 0L) alarmRepository.getById(alarmId) else null
                    if (alarm?.timelapseEnabled != true) {
                        TimelapseRuntime.markCameraFallbackVisible(false)
                    }
                }
            },
            onRelapseOrEndHook = {
                wakeupCheckCoordinator.onRelapseOrMonitorEnd()
            },
            onMonitorCompletedHook = { completedSession ->
                if (completedSession.monitorMode == MonitorMode.STAND) {
                    TimelapseService.stopCapture(appContext)
                    val sid = TimelapseRuntime.snapshot.value.sessionId.ifBlank {
                        scanUnfinishedTimelapses(appContext.filesDir).firstOrNull()?.sessionId.orEmpty()
                    }
                    TimelapseRuntime.stopSession()
                    if (sid.isNotBlank()) {
                        TimelapseEncodeService.start(appContext, sid)
                    }
                }
            },
            onStopCapture = {
                TimelapseService.stopCapture(appContext)
                TimelapseRuntime.stopSession()
            },
        )
        val androidTlStartPort = AndroidTimelapseStartAlarmPort(appContext)
        timelapseStartAlarmPort = androidTlStartPort
        timelapseStartCoordinator = TimelapseStartCoordinator(
            sessionRepository = sessionRepository,
            alarmPort = androidTlStartPort,
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
            onMonitorStarted = { startedAt, endsAt, alarmId ->
                monitorCoordinator.onMonitorStarted(startedAt, endsAt, alarmId)
            },
            startWindowSecProvider = {
                settingsStore.settings.first().tlStartWindowSec
            },
            alarmTimelapseMinutesProvider = { alarmId ->
                val overrideMin = monitorStateStore.current().monitorOverrideMin
                if (overrideMin > 0) {
                    overrideMin
                } else {
                    val alarm = if (alarmId > 0L) alarmRepository.getById(alarmId) else null
                    (alarm?.timelapseMinutes ?: AppConfig.TL_MIN_DEFAULT).coerceIn(
                        AppConfig.TL_MIN_MINUTES,
                        AppConfig.TL_MAX_MINUTES,
                    )
                }
            },
            onPostNotification = {
                TimelapseStartNotifier.showNotification(appContext)
            },
            onCancelNotification = {
                TimelapseStartNotifier.cancelNotification(appContext)
            },
        )
        val androidWakeUpCheckPort = AndroidWakeUpCheckAlarmPort(appContext)
        wakeUpCheckAlarmPort = androidWakeUpCheckPort
        wakeUpCheckFlowCoordinator = WakeUpCheckFlowCoordinator(
            alarmRepository = alarmRepository,
            sessionRepository = sessionRepository,
            alarmPort = androidWakeUpCheckPort,
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
            monitorDurationMinutesProvider = {
                val prefs = monitorStateStore.current()
                resolveEffectiveMonitorMinutes(prefs.monitorOverrideMin, prefs.studySessionLengthMin)
            },
            onMonitorStarted = { startedAt, endsAt, alarmId ->
                monitorCoordinator.onMonitorStarted(startedAt, endsAt, alarmId)
            },
            onPostWakeWaitNotification = { endsAt ->
                WakeWaitAndCheckNotifier.showWakeWaitNotification(appContext, endsAt)
            },
            onCancelWakeWaitNotification = {
                WakeWaitAndCheckNotifier.cancelWakeWaitNotification(appContext)
            },
            onPostWakeCheckNotification = {
                WakeWaitAndCheckNotifier.showWakeCheckNotification(appContext)
            },
            onCancelWakeCheckNotification = {
                WakeWaitAndCheckNotifier.cancelWakeCheckNotification(appContext)
            },
            startWindowSecProvider = {
                settingsStore.settings.first().tlStartWindowSec
            },
            onStartTlWait = { deadlineMillis, _ ->
                timelapseStartCoordinator.startTlWait(deadlineMillis = deadlineMillis)
            },
        )
        prepTransitionCoordinator = PrepTransitionCoordinator(
            alarmRepository = alarmRepository,
            sessionRepository = sessionRepository,
            prepAlarmPort = androidPrepPort,
            onPrepEndCue = {
                SoftChimePlayer.playOnce(appContext)
                SoftChimePlayer.wakeScreenBriefly(appContext)
            },
            monitorDurationMinutesProvider = {
                val prefs = monitorStateStore.current()
                resolveEffectiveMonitorMinutes(prefs.monitorOverrideMin, prefs.studySessionLengthMin)
            },
            onMonitorStarted = { startedAt, endsAt, alarmId ->
                monitorCoordinator.onMonitorStarted(startedAt, endsAt, alarmId)
            },
            applyAfterPrep = { session ->
                wakeUpCheckFlowCoordinator.applyAfterPrep(session)
            },
            debugForceOneMinutePrepProvider = { PrepDebugOverrides.forceOneMinutePrep },
        )
        snoozeCoordinator = SnoozeCoordinator(
            sessionRepository = sessionRepository,
            scheduleAlarm = { alarmId, until -> SnoozeScheduler.schedule(appContext, alarmId, until) },
            cancelAlarm = { SnoozeScheduler.cancel(appContext) },
            showNotification = { until -> SnoozeNotificationHelper.showSnoozedNotification(appContext, until) },
            cancelNotification = { SnoozeNotificationHelper.cancel(appContext) },
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
        )
        recoveryCoordinator = RecoveryCoordinator(
            sessionRepository = sessionRepository,
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
            onResumeSnooze = { session ->
                snoozeCoordinator.resumeSnooze(session)
            },
            onSnoozeEndAndRing = {
                snoozeCoordinator.endSnoozeIfDue()
            },
            onResumeWakeWait = { session ->
                wakeUpCheckFlowCoordinator.resumeWakeWait(session)
            },
            onWakeWaitEndAndPrompt = { session ->
                wakeUpCheckFlowCoordinator.onWakeWaitEnded(session.wakeWaitEndsAt.takeIf { it > 0L })
            },
            onResumeWakeCheck = { session ->
                wakeUpCheckFlowCoordinator.resumeWakeCheck(session)
            },
            onWakeCheckFailAndRing = { session ->
                wakeUpCheckFlowCoordinator.onWakeCheckDeadlineExpired(
                    session.wakeCheckDeadline.takeIf { it > 0L },
                )
            },
            onResumeTlStart = { session ->
                timelapseStartCoordinator.resumeTlStart(session)
            },
            onTlStartMissedAndRing = { session ->
                timelapseStartCoordinator.onTlStartDeadlineExpired(
                    session.tlStartDeadline.takeIf { it > 0L },
                )
            },
            onResumePrep = { session ->
                prepTransitionCoordinator.ensurePrepAlarmScheduled(session)
            },
            onFinishOrMonitor = { session ->
                prepTransitionCoordinator.completePrep(
                    playChimeAndWake = true,
                    expectedPrepEndsAt = session.prepEndsAt,
                )
            },
            onInterruptAndRelapse = { session ->
                monitorCoordinator.handleBootInterruptAndRelapse(session)
            },
            onCompleteMonitor = {
                monitorCoordinator.handleBootMonitorComplete()
            },
        )
    }
}
