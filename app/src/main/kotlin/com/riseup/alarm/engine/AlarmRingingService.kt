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
    private var lastObservedState: SessionState? = null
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
                activeAlarm = alarm
                lastObservedState = initial.state
                audioPlayer?.start(alarm)
                startVolumeLockLoop()

                AppContainer.sessionRepository.session.collect { session ->
                    val prev = lastObservedState
                    lastObservedState = session.state
                    if (!shouldKeepRinging(session.state)) {
                        missionPauseJob?.cancel()
                        missionPauseJob = null
                        stopSafely()
                        return@collect
                    }
                    if (shouldPauseAudioOnTransition(prev, session.state)) {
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
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        missionPauseJob?.cancel()
        missionPauseJob = null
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
        missionPauseJob?.cancel()
        missionPauseJob = null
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
            .setSmallIcon(R.drawable.ic_alarm_notification)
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
    }
}
