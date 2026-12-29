package com.riseup.alarm.engine

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.AppConfig
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val TL_START_REQUEST_CODE = 2007
const val EXTRA_TL_START_DEADLINE = "tlStartDeadline"
const val EXTRA_FROM_TL_START = "from_tl_start"

const val TL_START_CHANNEL_ID = "tl_start"
const val TL_START_NOTIFICATION_ID = 1011
const val TL_START_CAMERA_MAX_TRIES = 3

private const val TL_START_TAG = "TlStart"

fun clampTlStartWindowSec(seconds: Int): Int =
    seconds.coerceIn(SettingsStore.MIN_TL_START_WINDOW_SEC, SettingsStore.MAX_TL_START_WINDOW_SEC)

fun computeTlStartDeadline(
    nowMillis: Long,
    windowSec: Int = AppConfig.TL_START_WINDOW_SEC,
): Long = nowMillis + clampTlStartWindowSec(windowSec).toLong() * 1_000L

fun formatTlStartCountdown(remainingMillis: Long): String {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    val totalSeconds = if (safeMillis == 0L) 0L else (safeMillis + 999L) / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

suspend fun tryOpenCameraWithRetries(
    maxTries: Int = TL_START_CAMERA_MAX_TRIES,
    attempt: suspend (Int) -> Boolean,
): Boolean {
    val safeTries = maxTries.coerceAtLeast(1)
    for (index in 1..safeTries) {
        if (attempt(index)) return true
    }
    return false
}

interface TimelapseStartAlarmPort {
    fun scheduleTlStartDeadline(deadlineMillis: Long, alarmId: Long)
    fun cancelTlStartDeadline()
}

class AndroidTimelapseStartAlarmPort(
    context: Context,
) : TimelapseStartAlarmPort {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun scheduleTlStartDeadline(deadlineMillis: Long, alarmId: Long) {
        cancelTlStartDeadline()
        val pi = buildPendingIntent(
            deadlineMillis = deadlineMillis,
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMillis, pi)
            } else {
                AppLog.log("E", TL_START_TAG, ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMillis, pi)
            }
            AppLog.log("I", TL_START_TAG, "tl start deadline scheduled at=$deadlineMillis")
        } catch (_: SecurityException) {
            AppLog.log("E", TL_START_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMillis, pi)
            }
        }
    }

    override fun cancelTlStartDeadline() {
        val pi = buildPendingIntent(
            deadlineMillis = 0L,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun buildPendingIntent(
        deadlineMillis: Long,
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, TlStartReceiver::class.java).apply {
            putExtra(EXTRA_TL_START_DEADLINE, deadlineMillis)
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, TL_START_REQUEST_CODE, intent, flags)
    }
}

object TimelapseStartNotifier {
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            TL_START_CHANNEL_ID,
            context.getString(R.string.notification_channel_tl_start),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun showNotification(context: Context) {
        ensureChannel(context)
        if (!hasPostNotificationPermission(context)) {
            AppLog.log("E", TL_START_TAG, ERROR_NOTIFICATION_DENIED)
            return
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.canUseFullScreenIntent().also { allowed ->
                if (!allowed) AppLog.log("E", TL_START_TAG, ERROR_FSI_DENIED)
            }
        } else {
            true
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_FROM_TL_START, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            TL_START_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, TL_START_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.tl_start_notif_body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setVibrate(null)
            .setDefaults(0)
            .setContentIntent(pendingOpen)

        if (canFullScreen) {
            builder.setFullScreenIntent(pendingOpen, true)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(TL_START_NOTIFICATION_ID, builder.build())
        }.onFailure {
            AppLog.log("E", TL_START_TAG, ERROR_NOTIFICATION_DENIED)
        }
    }

    fun cancelNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(TL_START_NOTIFICATION_ID)
    }

    private fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }
}

class TimelapseStartCoordinator(
    private val sessionRepository: SessionRepository,
    private val alarmPort: TimelapseStartAlarmPort,
    private val startRingingService: (Long) -> Unit,
    private val onMonitorStarted: suspend (startedAt: Long, endsAt: Long, alarmId: Long) -> Unit = { _, _, _ -> },
    private val startWindowSecProvider: suspend () -> Int = { AppConfig.TL_START_WINDOW_SEC },
    private val timelapseMinutesProvider: suspend () -> Int = { AppConfig.TL_MIN_DEFAULT },
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", TL_START_TAG, msg) },
    private val onPostNotification: () -> Unit = {},
    private val onCancelNotification: () -> Unit = {},
    private val alarmTimelapseMinutesProvider: suspend (Long) -> Int = { timelapseMinutesProvider() },
) {
    private val mutex = Mutex()

    suspend fun startTlWait(deadlineMillis: Long? = null): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.MISSIONS_DONE &&
            current.state != SessionState.PREP &&
            current.state != SessionState.WAKE_WAIT &&
            current.state != SessionState.WAKE_CHECK
        ) {
            return@withLock false
        }
        val now = clockMillis()
        val deadline = deadlineMillis ?: computeTlStartDeadline(now, startWindowSecProvider())
        val reduction = sessionRepository.apply(SessionEvent.StartTlWait(deadline = deadline))
        if (reduction !is SessionReduction.Ok) return@withLock false
        alarmPort.scheduleTlStartDeadline(deadline, current.alarmId)
        onPostNotification()
        logInfo("TL_START waiting alarmId=${current.alarmId} deadline=$deadline")
        true
    }

    suspend fun startTl(mode: MonitorMode = MonitorMode.STAND): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.TL_START) return@withLock false
        val now = clockMillis()
        // At or after the deadline, the deadline receiver wins.
        if (current.tlStartDeadline > 0L && now >= current.tlStartDeadline) {
            return@withLock false
        }
        val minutes = alarmTimelapseMinutesProvider(current.alarmId).coerceAtLeast(1)
        val endsAt = now + minutes.toLong() * 60_000L
        val reduction = sessionRepository.apply(
            SessionEvent.TlStarted(monitorEndsAt = endsAt, mode = mode),
        )
        if (reduction !is SessionReduction.Ok) return@withLock false
        alarmPort.cancelTlStartDeadline()
        onCancelNotification()
        logInfo("TL_STARTED alarmId=${current.alarmId} mode=${mode.name} endsAt=$endsAt")
        onMonitorStarted(now, endsAt, current.alarmId)
        true
    }

    suspend fun onTlStartDeadlineExpired(expectedDeadline: Long? = null): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.TL_START) return@withLock false
        if (expectedDeadline != null &&
            current.tlStartDeadline > 0L &&
            current.tlStartDeadline != expectedDeadline
        ) {
            return@withLock false
        }
        val now = clockMillis()
        if (current.tlStartDeadline > 0L && now < current.tlStartDeadline) return@withLock false

        val reduction = sessionRepository.apply(SessionEvent.TlStartMissed(now = now))
        if (reduction !is SessionReduction.Ok) return@withLock false
        alarmPort.cancelTlStartDeadline()
        onCancelNotification()
        logInfo("TL_START missed, re-ringing alarmId=${current.alarmId}")
        startRingingService(current.alarmId)
        true
    }

    fun resumeTlStart(session: AlarmSession) {
        if (session.state != SessionState.TL_START || session.tlStartDeadline <= 0L) return
        alarmPort.scheduleTlStartDeadline(session.tlStartDeadline, session.alarmId)
        onPostNotification()
        logInfo("TL_START resumed alarmId=${session.alarmId} deadline=${session.tlStartDeadline}")
    }
}
