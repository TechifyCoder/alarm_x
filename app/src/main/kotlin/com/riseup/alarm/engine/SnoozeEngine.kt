package com.riseup.alarm.engine

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val SNOOZE_CHANNEL_ID = "alarm_snooze"
const val SNOOZE_NOTIFICATION_ID = 1004
const val SNOOZE_REQUEST_CODE = 2004
const val EXTRA_SNOOZE_UNTIL = "snoozeUntil"
const val EXTRA_SNOOZE_ALARM_ID = "alarmId"
const val MIN_SNOOZE_MINUTES = 1
const val MAX_SNOOZE_MINUTES = 30
private const val SNOOZE_TAG = "Snooze"

private val SNOOZE_TIME_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val SNOOZE_TIME_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

fun canSnooze(
    snoozeEnabled: Boolean,
    snoozeLimit: Int,
    snoozeCount: Int,
): Boolean = snoozeEnabled && (snoozeLimit == 0 || snoozeCount < snoozeLimit)

/**
 * Returns remaining snoozes for limited alarms, or `null` when [snoozeLimit] is `0` (unlimited).
 */
fun remainingSnoozes(
    snoozeLimit: Int,
    snoozeCount: Int,
): Int? = if (snoozeLimit == 0) {
    null
} else {
    (snoozeLimit - snoozeCount).coerceAtLeast(0)
}

fun computeSnoozeUntilMs(
    nowMillis: Long,
    snoozeMinutes: Int,
): Long = nowMillis + snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES).toLong() * 60_000L

fun shouldTriggerSnoozeEnd(
    session: AlarmSession,
    nowMillis: Long,
): Boolean = session.state == SessionState.SNOOZED &&
    session.snoozeUntil > 0L &&
    nowMillis >= session.snoozeUntil

fun formatSnoozeWakeTime(
    untilMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    is24Hour: Boolean = false,
): String {
    val formatter = if (is24Hour) SNOOZE_TIME_24H else SNOOZE_TIME_12H
    return Instant.ofEpochMilli(untilMillis).atZone(zoneId).format(formatter)
}

fun formatSnoozeCountdownMmSs(remainingMs: Long): String {
    val totalSeconds = (remainingMs.coerceAtLeast(0L) / 1_000L).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

object SnoozeScheduler {
    fun schedule(context: Context, alarmId: Long, snoozeUntilMillis: Long): Boolean {
        if (snoozeUntilMillis <= 0L) return false
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancel(appContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            AppLog.log("E", SNOOZE_TAG, ERROR_EXACT_ALARM_DENIED)
            return false
        }
        val showIntent = PendingIntent.getActivity(
            appContext,
            SNOOZE_REQUEST_CODE,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val operation = buildPendingIntent(appContext, alarmId, snoozeUntilMillis)
        val info = AlarmManager.AlarmClockInfo(snoozeUntilMillis, showIntent)
        return try {
            alarmManager.setAlarmClock(info, operation)
            AppLog.log("I", SNOOZE_TAG, "snooze scheduled alarmId=$alarmId until=$snoozeUntilMillis")
            true
        } catch (err: SecurityException) {
            AppLog.log("E", SNOOZE_TAG, "$ERROR_EXACT_ALARM_DENIED ${err.javaClass.simpleName}")
            false
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val existing = PendingIntent.getBroadcast(
            appContext,
            SNOOZE_REQUEST_CODE,
            Intent(appContext, SnoozeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildPendingIntent(
        context: Context,
        alarmId: Long,
        snoozeUntilMillis: Long,
    ): PendingIntent {
        val intent = Intent(context, SnoozeReceiver::class.java).apply {
            putExtra(EXTRA_SNOOZE_ALARM_ID, alarmId)
            putExtra(EXTRA_SNOOZE_UNTIL, snoozeUntilMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            SNOOZE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

object SnoozeNotificationHelper {
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            SNOOZE_CHANNEL_ID,
            context.getString(R.string.notification_channel_snoozed_alarm),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun showSnoozedNotification(context: Context, snoozeUntilMillis: Long) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                AppLog.log("E", SNOOZE_TAG, ERROR_NOTIFICATION_DENIED)
                return
            }
        }
        val is24Hour = DateFormat.is24HourFormat(context)
        val wakeText = formatSnoozeWakeTime(snoozeUntilMillis, ZoneId.systemDefault(), is24Hour)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            SNOOZE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, SNOOZE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_snoozed_body, wakeText))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setSilent(true)
            .setSound(null)
            .setContentIntent(pendingOpen)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(SNOOZE_NOTIFICATION_ID, notification)
        }.onFailure {
            AppLog.log("E", SNOOZE_TAG, ERROR_NOTIFICATION_DENIED)
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(SNOOZE_NOTIFICATION_ID)
    }
}

class SnoozeCoordinator(
    private val sessionRepository: SessionRepository,
    private val scheduleAlarm: (alarmId: Long, snoozeUntilMillis: Long) -> Unit,
    private val cancelAlarm: () -> Unit,
    private val showNotification: (snoozeUntilMillis: Long) -> Unit,
    private val cancelNotification: () -> Unit,
    private val startRingingService: (Long) -> Unit,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", SNOOZE_TAG, msg) },
) {
    suspend fun snoozeCurrentAlarm(snoozeMinutes: Int): Boolean {
        val now = clockMillis()
        val until = computeSnoozeUntilMs(now, snoozeMinutes)
        val reduction = sessionRepository.apply(SessionEvent.Snooze(now = now, until = until))
        if (reduction !is SessionReduction.Ok) return false
        scheduleAlarm(reduction.session.alarmId, until)
        showNotification(until)
        logInfo("snoozed alarmId=${reduction.session.alarmId} until=$until count=${reduction.session.snoozeCount}")
        return true
    }

    suspend fun wakeNow(): Boolean {
        val now = clockMillis()
        val session = sessionRepository.refresh()
        if (session.state != SessionState.SNOOZED) return false
        return applySnoozeEndAndRing(now)
    }

    suspend fun endSnoozeIfDue(nowMillis: Long = clockMillis()): Boolean {
        val session = sessionRepository.refresh()
        if (!shouldTriggerSnoozeEnd(session, nowMillis)) return false
        return applySnoozeEndAndRing(nowMillis)
    }

    fun resumeSnooze(session: AlarmSession) {
        if (session.state != SessionState.SNOOZED || session.snoozeUntil <= 0L) return
        scheduleAlarm(session.alarmId, session.snoozeUntil)
        showNotification(session.snoozeUntil)
        logInfo("snooze resumed alarmId=${session.alarmId} until=${session.snoozeUntil}")
    }

    fun cancelSnoozeArtifacts() {
        cancelAlarm()
        cancelNotification()
    }

    private suspend fun applySnoozeEndAndRing(nowMillis: Long): Boolean {
        val reduction = sessionRepository.apply(SessionEvent.SnoozeEnd(now = nowMillis))
        if (reduction !is SessionReduction.Ok) return false
        cancelAlarm()
        cancelNotification()
        startRingingService(reduction.session.alarmId)
        logInfo("snooze ended alarmId=${reduction.session.alarmId}")
        return true
    }
}
