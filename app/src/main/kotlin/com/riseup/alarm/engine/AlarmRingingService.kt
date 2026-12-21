package com.riseup.alarm.engine

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val EXTRA_FROM_ALARM = "from_alarm"
const val ERROR_FSI_DENIED = "E_FSI_DENIED"
const val RINGING_WAKE_LOCK_TAG = "riseup:ringing"
const val RINGING_WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
const val RINGING_NOTIFICATION_ID = 1001
private const val RINGING_TAG = "AlarmRingingService"

class AlarmRingingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var volumeLockJob: Job? = null
    private var missionPauseJob: Job? = null
    private var extraLoudJob: Job? = null
    private var labelVoiceJob: Job? = null
    private var missionTimeoutJob: Job? = null
    private var lastScheduledTimeoutDeadline: Long = 0L
    private var labelVoiceSpeaker: LabelVoiceSpeaker? = null
    private var lastObservedState: SessionState? = null
    private var lastObservedMuteCount: Int = 0
    private var activeAlarm: Alarm? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioPlayer: AlarmAudioPlayer? = null
    private var stopRequested = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppContainer.init(applicationContext)
        audioPlayer = AlarmAudioPlayer(applicationContext)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, RINGING_WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire(RINGING_WAKE_LOCK_TIMEOUT_MS)
        }
        AppLog.log("I", RINGING_TAG, "ringing service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopRequested = false
        val notification = buildRingingNotification()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        val startedForeground = runCatching {
            ServiceCompat.startForeground(this, RINGING_NOTIFICATION_ID, notification, fgsType)
        }.onFailure { error ->
            AppLog.log("E", RINGING_TAG, "E_FGS_START ${error.javaClass.simpleName}")
        }.isSuccess

        if (!startedForeground) {
            stopSafely()
            return START_NOT_STICKY
        }

        isRunning = true
        AppLog.log("I", RINGING_TAG, "ringing service started startId=$startId")

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                val initial = AppContainer.sessionRepository.refresh()
                if (!shouldKeepRinging(initial.state)) {
                    stopSafely()
                    return@launch
                }
                val alarm = resolveAlarmForSession(initial.alarmId)
                val ringStartedAt = resolveRingStartMillis(initial)
                val extraLoudOverrideSec = RingingDebugOverrides.consumeNextExtraLoudSeconds()
                val startMode = initialAudioModeForReason(initial.ringReason)
                val now = System.currentTimeMillis()
                val immediateExtraLoud = shouldSwitchToExtraLoud(
                    state = initial.state,
                    extraLoudEnabled = alarm.extraLoudEnabled,
                    ringStartedAtMs = ringStartedAt,
                    extraLoudAfterSec = alarm.extraLoudAfterSec,
                    nowMs = now,
                    debugOverrideSec = extraLoudOverrideSec,
                )
                activeAlarm = alarm
                lastObservedState = initial.state
                lastObservedMuteCount = initial.muteCount
                audioPlayer?.start(
                    alarm = alarm,
                    initialMode = if (immediateExtraLoud) AudioMode.EXTRA_LOUD else startMode,
                )
                startVolumeLockLoop()
                if (initial.state == SessionState.MISSION) {
                    val limitExhausted = isMuteLimitExhausted(
                        muteDuringMission = alarm.muteDuringMission,
                        maxMuteCount = alarm.maxMuteCount,
                        currentMuteCount = initial.muteCount,
                    )
                    val currentlyMuted = alarm.muteDuringMission && !limitExhausted && initial.muteCount > 0
                    if (currentlyMuted) {
                        audioPlayer?.setMuted(true)
                    }
                    MissionUiBus.updateMuteStatus(muted = currentlyMuted, limitExhausted = limitExhausted)
                    startMissionTimeoutMonitor(alarm)
                }
                if (!immediateExtraLoud && initial.state == SessionState.RINGING && alarm.extraLoudEnabled) {
                    scheduleExtraLoudSwitch(ringStartedAt, alarm.extraLoudAfterSec, extraLoudOverrideSec)
                }
                if (initial.state == SessionState.RINGING) {
                    AppContainer.snoozeCoordinator.cancelSnoozeArtifacts()
                    computeAutoDismissTriggerMs(ringStartedAt, alarm.autoDismissMin)?.let { dismissAt ->
                        AutoDismissScheduler.schedule(applicationContext, dismissAt, ringStartedAt)
                    }
                }
                if (shouldSpeakLabel(alarm.labelVoiceEnabled, alarm.label, initial.state)) {
                    startLabelVoiceLoop(ringStartedAt, alarm.label)
                }

                AppContainer.sessionRepository.session.collect { session ->
                    val prev = lastObservedState
                    val prevMuteCount = lastObservedMuteCount
                    lastObservedState = session.state
                    lastObservedMuteCount = session.muteCount
                    if (!shouldKeepRinging(session.state)) {
                        audioPlayer?.setMuted(false)
                        cancelBehaviorJobsAndAutoDismiss()
                        stopSafely()
                        return@collect
                    }
                    if (prev == SessionState.RINGING && session.state == SessionState.MISSION) {
                        AutoDismissScheduler.cancel(applicationContext)
                        extraLoudJob?.cancel()
                        extraLoudJob = null
                        val currentAlarm = activeAlarm ?: alarm
                        val usedMute = session.muteCount > prevMuteCount
                        val limitExhausted = isMuteLimitExhausted(
                            muteDuringMission = currentAlarm.muteDuringMission,
                            maxMuteCount = currentAlarm.maxMuteCount,
                            currentMuteCount = session.muteCount,
                        )
                        if (usedMute) {
                            missionPauseJob?.cancel()
                            audioPlayer?.setMuted(true)
                            MissionUiBus.updateMuteStatus(muted = true, limitExhausted = false)
                        } else if (limitExhausted) {
                            missionPauseJob?.cancel()
                            audioPlayer?.setMuted(false)
                            MissionUiBus.updateMuteStatus(muted = false, limitExhausted = true)
                        } else if (shouldPauseAudioOnTransition(prev, session.state)) {
                            missionPauseJob?.cancel()
                            audioPlayer?.pause()
                            missionPauseJob = serviceScope.launch {
                                delay(MISSION_START_AUDIO_PAUSE_MS)
                                if (!stopRequested &&
                                    isRunning &&
                                    AppContainer.sessionRepository.session.value.state == SessionState.MISSION
                                ) {
                                    activeAlarm?.let { audioPlayer?.resume(it) }
                                }
                            }
                        }
                        startMissionTimeoutMonitor(currentAlarm)
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        cancelBehaviorJobsAndAutoDismiss()
        volumeLockJob?.cancel()
        volumeLockJob = null
        observerJob?.cancel()
        observerJob = null
        audioPlayer?.stop()
        serviceScope.cancel()
        releaseWakeLockSafely()
        isRunning = false
        AppLog.log("I", RINGING_TAG, "ringing service destroyed")
        super.onDestroy()
    }

    private fun stopSafely() {
        if (stopRequested) return
        stopRequested = true
        cancelBehaviorJobsAndAutoDismiss()
        volumeLockJob?.cancel()
        volumeLockJob = null
        observerJob?.cancel()
        observerJob = null
        audioPlayer?.stop()
        releaseWakeLockSafely()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        stopSelf()
        AppLog.log("I", RINGING_TAG, "ringing service stopped")
    }

    private fun cancelBehaviorJobsAndAutoDismiss() {
        missionPauseJob?.cancel()
        missionPauseJob = null
        extraLoudJob?.cancel()
        extraLoudJob = null
        labelVoiceJob?.cancel()
        labelVoiceJob = null
        missionTimeoutJob?.cancel()
        missionTimeoutJob = null
        lastScheduledTimeoutDeadline = 0L
        labelVoiceSpeaker?.shutdown()
        labelVoiceSpeaker = null
        AutoDismissScheduler.cancel(applicationContext)
        MissionTimeoutScheduler.cancel(applicationContext)
        MissionUiBus.reset()
        MissionActivityClock.reset()
    }

    private fun startMissionTimeoutMonitor(alarm: Alarm) {
        if (missionTimeoutJob != null) return
        missionTimeoutJob = serviceScope.launch {
            while (isActive && !stopRequested && isRunning) {
                val session = AppContainer.sessionRepository.session.value
                if (session.state != SessionState.MISSION) break
                val now = System.currentTimeMillis()
                val timeoutSec = effectiveMissionTimeoutSec(alarm.missionTimeoutSec, session.ringReason)
                val base = maxOf(session.missionLastProgressAt, MissionActivityClock.lastTouchMillis)
                    .takeIf { it > 0L } ?: now
                val deadlineMs = computeMissionDeadlineMs(base, 0L, timeoutSec)
                MissionUiBus.updateTimer(deadlineMs, timeoutSec * 1_000L)
                if (deadlineMs != lastScheduledTimeoutDeadline) {
                    lastScheduledTimeoutDeadline = deadlineMs
                    MissionTimeoutScheduler.schedule(applicationContext, deadlineMs)
                }
                if (isMissionTimedOut(now, deadlineMs)) {
                    applyMissionTimeoutReset(now, alarm)
                }
                delay(MISSION_TIMEOUT_CHECK_INTERVAL_MS)
            }
        }
    }

    private suspend fun applyMissionTimeoutReset(now: Long, alarm: Alarm) {
        AppContainer.sessionRepository.apply(com.riseup.alarm.session.SessionEvent.MissionTimeoutReset(now))
        MissionActivityClock.touch(now)
        audioPlayer?.setMode(AudioMode.EXTRA_LOUD)
        audioPlayer?.setMuted(false)
        val exhausted = isMuteLimitExhausted(
            muteDuringMission = alarm.muteDuringMission,
            maxMuteCount = alarm.maxMuteCount,
            currentMuteCount = AppContainer.sessionRepository.session.value.muteCount,
        )
        MissionUiBus.updateMuteStatus(muted = false, limitExhausted = exhausted)
        MissionUiBus.postTimeout()
        vibrateTimeoutPulse(applicationContext)
        lastScheduledTimeoutDeadline = 0L
        AppLog.log("W", RINGING_TAG, LOG_MISSION_TIMEOUT)
    }

    private fun scheduleExtraLoudSwitch(
        ringStartedAtMs: Long,
        extraLoudAfterSec: Int,
        overrideSec: Int?,
    ) {
        extraLoudJob?.cancel()
        val deadlineMs = extraLoudDeadlineMs(ringStartedAtMs, extraLoudAfterSec, overrideSec)
        val waitMs = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        extraLoudJob = serviceScope.launch {
            if (waitMs > 0L) delay(waitMs)
            if (!stopRequested &&
                isRunning &&
                AppContainer.sessionRepository.session.value.state == SessionState.RINGING
            ) {
                audioPlayer?.setMode(AudioMode.EXTRA_LOUD)
            }
        }
    }

    private fun startLabelVoiceLoop(ringStartedAtMs: Long, label: String) {
        labelVoiceJob?.cancel()
        val speaker = LabelVoiceSpeaker(
            context = applicationContext,
            onDuckChange = { ducked -> audioPlayer?.setDucking(ducked) },
        )
        labelVoiceSpeaker = speaker
        labelVoiceJob = serviceScope.launch {
            while (isActive && !stopRequested && isRunning) {
                val now = System.currentTimeMillis()
                val nextSpeechMs = nextLabelSpeechTimeMs(ringStartedAtMs, now)
                val waitMs = (nextSpeechMs - now).coerceAtLeast(500L)
                delay(waitMs)
                val state = AppContainer.sessionRepository.session.value.state
                if (!stopRequested && isRunning && shouldSpeakLabel(true, label, state)) {
                    speaker.speak(label)
                } else if (!shouldKeepRinging(state)) {
                    break
                }
            }
        }
    }

    private suspend fun resolveAlarmForSession(alarmId: Long): Alarm {
        if (alarmId > 0L) {
            val loaded = withContext(Dispatchers.IO) {
                AppContainer.alarmRepository.getById(alarmId)
            }
            if (loaded != null) return loaded
        }
        return Alarm(
            id = alarmId,
            hour = 0,
            minute = 0,
            missionsJson = "[]",
            rampVolume = true,
            vibrate = true,
            createdAt = 0L,
        )
    }

    private fun startVolumeLockLoop() {
        if (volumeLockJob != null) return
        val throttle = VolumeLogThrottle()
        volumeLockJob = serviceScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(VOLUME_LOCK_INTERVAL_MS)
                if (!isRunning || stopRequested) break
                audioPlayer?.enforceMaxAlarmVolume(throttle)
            }
        }
    }

    private fun releaseWakeLockSafely() {
        val lock = wakeLock ?: return
        runCatching {
            if (lock.isHeld) {
                lock.release()
            }
        }
    }

    private fun buildRingingNotification(): Notification {
        AlarmNotificationHelper.ensureChannel(this)
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val canUseFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager.canUseFullScreenIntent().also { allowed ->
                if (!allowed) {
                    AppLog.log("E", RINGING_TAG, ERROR_FSI_DENIED)
                }
            }
        } else {
            true
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_FROM_ALARM, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            RINGING_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_ringing_body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)

        if (canUseFullScreen) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        }

        return builder.build()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, alarmId: Long) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, AlarmRingingService::class.java).apply {
                putExtra(EXTRA_ALARM_ID, alarmId)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { error ->
                AppLog.log("E", RINGING_TAG, "E_FGS_LAUNCH ${error.javaClass.simpleName}")
                AlarmNotificationHelper.showBootRingingFallbackNotification(appCtx, alarmId)
            }
        }

        suspend fun handleBackupMissionTimeout(context: Context) {
            val appCtx = context.applicationContext
            val session = AppContainer.sessionRepository.refresh()
            if (session.state != SessionState.MISSION) return
            val alarm = if (session.alarmId > 0L) {
                withContext(Dispatchers.IO) { AppContainer.alarmRepository.getById(session.alarmId) }
            } else {
                null
            }
            val timeoutSec = effectiveMissionTimeoutSec(
                alarm?.missionTimeoutSec ?: DEFAULT_MISSION_TIMEOUT_SEC,
                session.ringReason,
            )
            val deadline = computeMissionDeadlineMs(
                session.missionLastProgressAt,
                MissionActivityClock.lastTouchMillis,
                timeoutSec,
            )
            val now = System.currentTimeMillis()
            if (isMissionTimedOut(now, deadline)) {
                AppContainer.sessionRepository.apply(
                    com.riseup.alarm.session.SessionEvent.MissionTimeoutReset(now),
                )
                MissionActivityClock.touch(now)
                MissionUiBus.updateMuteStatus(muted = false, limitExhausted = false)
                MissionUiBus.postTimeout()
                vibrateTimeoutPulse(appCtx)
                AppLog.log("W", RINGING_TAG, LOG_MISSION_TIMEOUT)
                if (!isRunning) {
                    start(appCtx, session.alarmId)
                }
            }
        }

        private fun vibrateTimeoutPulse(context: Context) {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vib.hasVibrator()) return
            runCatching {
                vib.vibrate(VibrationEffect.createOneShot(MISSION_TIMEOUT_VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }
}
