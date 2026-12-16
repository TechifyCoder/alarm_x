package com.riseup.alarm.engine

import android.app.AlarmManager
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.riseup.alarm.AppContainer
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.computeNextTrigger
import com.riseup.alarm.diag.AppLog
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

const val WATCHDOG_WORK_NAME = "alarm_watchdog"
const val WATCHDOG_ONCE_WORK_NAME = "alarm_watchdog_once"
const val WATCHDOG_INTERVAL_MINUTES = 15L
const val LOG_WATCHDOG_REARMED = "watchdog re-armed"
private const val WATCHDOG_TAG = "AlarmWatchdog"

sealed interface WatchdogDecision {
    data object Match : WatchdogDecision
    data class NeedsRearm(val expectedTriggerMillis: Long) : WatchdogDecision
}

fun computeEarliestEnabledTriggerMillis(
    alarms: List<Alarm>,
    nowMillis: Long,
    zoneId: ZoneId,
): Long? {
    var earliest: Long? = null
    for (alarm in alarms) {
        if (!alarm.enabled) continue
        if (alarm.hour !in 0..23 || alarm.minute !in 0..59 || alarm.repeatDaysMask !in 0..0x7F) {
            continue
        }
        val trigger = computeNextTrigger(
            hour = alarm.hour,
            minute = alarm.minute,
            repeatDaysMask = alarm.repeatDaysMask,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )
        if (earliest == null || trigger < earliest) {
            earliest = trigger
        }
    }
    return earliest
}

fun evaluateWatchdogDecision(
    alarms: List<Alarm>,
    scheduledNextTriggerMillis: Long?,
    nowMillis: Long,
    zoneId: ZoneId,
): WatchdogDecision {
    val expected = computeEarliestEnabledTriggerMillis(alarms, nowMillis, zoneId)
        ?: return WatchdogDecision.Match
    return if (scheduledNextTriggerMillis == null || scheduledNextTriggerMillis != expected) {
        WatchdogDecision.NeedsRearm(expected)
    } else {
        WatchdogDecision.Match
    }
}

suspend fun runWatchdogCheck(
    alarms: List<Alarm>,
    scheduledNextTriggerMillis: Long?,
    nowMillis: Long,
    zoneId: ZoneId,
    scheduleAll: suspend () -> Unit,
    logInfo: (String) -> Unit = { msg -> AppLog.log("I", WATCHDOG_TAG, msg) },
): Boolean {
    return when (evaluateWatchdogDecision(alarms, scheduledNextTriggerMillis, nowMillis, zoneId)) {
        WatchdogDecision.Match -> false
        is WatchdogDecision.NeedsRearm -> {
            scheduleAll()
            logInfo(LOG_WATCHDOG_REARMED)
            true
        }
    }
}

object AlarmWatchdogRunner {
    suspend fun runOnce(context: Context): Boolean {
        val appContext = context.applicationContext
        AppContainer.init(appContext)
        val alarms = runCatching { AppContainer.alarmRepository.observeAll().first() }
            .getOrDefault(emptyList())
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val nextScheduled = runCatching { alarmManager?.nextAlarmClock?.triggerTime }.getOrNull()
        return runWatchdogCheck(
            alarms = alarms,
            scheduledNextTriggerMillis = nextScheduled,
            nowMillis = System.currentTimeMillis(),
            zoneId = ZoneId.systemDefault(),
            scheduleAll = { AppContainer.realAlarmScheduler.scheduleAllAndAwait() },
        )
    }
}

class AlarmWatchdogWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        AlarmWatchdogRunner.runOnce(applicationContext)
        return Result.success()
    }
}

object AlarmWatchdogScheduler {
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<AlarmWatchdogWorker>(
            WATCHDOG_INTERVAL_MINUTES,
            TimeUnit.MINUTES,
        ).build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WATCHDOG_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }

    fun enqueueOneTime(context: Context) {
        val request = OneTimeWorkRequestBuilder<AlarmWatchdogWorker>().build()
        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WATCHDOG_ONCE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
