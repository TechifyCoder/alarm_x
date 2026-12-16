package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.MainActivity
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.computeNextTrigger
import com.riseup.alarm.diag.AppLog
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

const val EXTRA_ALARM_ID = "alarmId"
const val EXTRA_SCHEDULED_AT = "scheduledAt"
const val EXTRA_TEST = "test"
const val SELF_TEST_ALARM_ID = -2L
const val SELF_TEST_DELAY_MS = 60_000L
const val SELF_TEST_TOLERANCE_MS = 5_000L
const val ERROR_EXACT_ALARM_DENIED = "E_EXACT_ALARM_DENIED"
private const val SCHEDULER_TAG = "AlarmScheduler"
private const val TEST_ALARM_DELAY_MS = 10_000L

data class SelfTestResult(
    val passed: Boolean,
    val deltaMillis: Long,
    val recordedAtMillis: Long,
)

fun evaluateSelfTestResult(
    expectedMillis: Long,
    actualMillis: Long,
): SelfTestResult {
    val delta = actualMillis - expectedMillis
    return SelfTestResult(
        passed = kotlin.math.abs(delta) <= SELF_TEST_TOLERANCE_MS,
        deltaMillis = delta,
        recordedAtMillis = actualMillis,
    )
}

private sealed interface SchedulerCommand {
    data class Schedule(val alarmId: Long) : SchedulerCommand
    data class Cancel(val alarmId: Long) : SchedulerCommand
    data class ScheduleAll(val ack: CompletableDeferred<Unit>? = null) : SchedulerCommand
    data object ScheduleTestIn10s : SchedulerCommand
    data class ScheduleSelfTestIn60s(val ack: CompletableDeferred<Boolean>? = null) : SchedulerCommand
    data class CancelAllPending(val ack: CompletableDeferred<Unit>? = null) : SchedulerCommand
}

class RealAlarmScheduler(
    context: Context,
    private val repository: AlarmRepository,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : AlarmSchedulerPort {

    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val commandChannel = Channel<SchedulerCommand>(capacity = Channel.UNLIMITED)

    private val _exactAlarmDenied = MutableStateFlow(false)
    val exactAlarmDenied: StateFlow<Boolean> = _exactAlarmDenied.asStateFlow()

    init {
        scope.launch {
            for (command in commandChannel) {
                when (command) {
                    is SchedulerCommand.Schedule -> scheduleInternalById(command.alarmId)
                    is SchedulerCommand.Cancel -> cancelInternal(command.alarmId)
                    is SchedulerCommand.ScheduleAll -> {
                        try {
                            scheduleAllInternal()
                        } finally {
                            command.ack?.complete(Unit)
                        }
                    }
                    SchedulerCommand.ScheduleTestIn10s -> scheduleTestInternal()
                    is SchedulerCommand.ScheduleSelfTestIn60s -> {
                        val scheduled = runCatching { scheduleSelfTestInternal() }.getOrDefault(false)
                        command.ack?.complete(scheduled)
                    }
                    is SchedulerCommand.CancelAllPending -> {
                        try {
                            cancelAllPendingInternal()
                        } finally {
                            command.ack?.complete(Unit)
                        }
                    }
                }
            }
        }
    }

    override fun scheduleAll() {
        commandChannel.trySend(SchedulerCommand.ScheduleAll())
    }

    suspend fun scheduleAllAndAwait() {
        val ack = CompletableDeferred<Unit>()
        commandChannel.send(SchedulerCommand.ScheduleAll(ack))
        ack.await()
    }

    override fun schedule(alarmId: Long) {
        commandChannel.trySend(SchedulerCommand.Schedule(alarmId))
    }

    override fun cancel(alarmId: Long) {
        commandChannel.trySend(SchedulerCommand.Cancel(alarmId))
    }

    fun scheduleTestAlarmIn10Seconds() {
        commandChannel.trySend(SchedulerCommand.ScheduleTestIn10s)
    }

    suspend fun scheduleSelfTestIn60Seconds(): Boolean {
        val ack = CompletableDeferred<Boolean>()
        commandChannel.send(SchedulerCommand.ScheduleSelfTestIn60s(ack))
        return ack.await()
    }

    suspend fun cancelAllPendingAlarmsAndAwait() {
        val ack = CompletableDeferred<Unit>()
        commandChannel.send(SchedulerCommand.CancelAllPending(ack))
        ack.await()
    }

    fun dismissExactAlarmDenied() {
        _exactAlarmDenied.value = false
    }

    fun canScheduleExact(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

    private suspend fun scheduleAllInternal() {
        val alarms = repository.observeAll().first()
        var enabledCount = 0
        for (alarm in alarms) {
            if (alarm.enabled) {
                scheduleInternal(alarm)
                enabledCount++
            } else {
                cancelInternal(alarm.id)
            }
        }
        AppLog.log("I", SCHEDULER_TAG, "scheduleAll count=$enabledCount")
    }

    private suspend fun scheduleInternalById(alarmId: Long) {
        val alarm = repository.getById(alarmId)
        cancelInternal(alarmId)
        if (alarm == null || !alarm.enabled) return
        scheduleAlarmClock(alarm)
    }

    private fun scheduleInternal(alarm: Alarm) {
        cancelInternal(alarm.id)
        if (!alarm.enabled) return
        scheduleAlarmClock(alarm)
    }

    private fun scheduleAlarmClock(alarm: Alarm) {
        if (!canScheduleExact()) {
            AppLog.log("E", SCHEDULER_TAG, ERROR_EXACT_ALARM_DENIED)
            _exactAlarmDenied.value = true
            return
        }
        if (alarm.hour !in 0..23 || alarm.minute !in 0..59 || alarm.repeatDaysMask !in 0..0x7F) {
            AppLog.log("E", SCHEDULER_TAG, "E_INVALID_ALARM_TIME id=${alarm.id}")
            return
        }
        val triggerAt = computeNextTrigger(
            hour = alarm.hour,
            minute = alarm.minute,
            repeatDaysMask = alarm.repeatDaysMask,
            nowMillis = clockMillis(),
            zoneId = zoneIdProvider(),
        )
        setAlarmClockInternal(alarm.id, triggerAt)
        AppLog.log("I", SCHEDULER_TAG, "scheduled alarm id=${alarm.id} triggerAt=$triggerAt")
    }

    private fun scheduleTestInternal() {
        cancelInternal(TEST_ALARM_ID)
        if (!canScheduleExact()) {
            AppLog.log("E", SCHEDULER_TAG, ERROR_EXACT_ALARM_DENIED)
            _exactAlarmDenied.value = true
            return
        }
        val triggerAt = clockMillis() + TEST_ALARM_DELAY_MS
        setAlarmClockInternal(TEST_ALARM_ID, triggerAt)
        AppLog.log("I", SCHEDULER_TAG, "scheduled test alarm triggerAt=$triggerAt")
    }

    private fun scheduleSelfTestInternal(): Boolean {
        cancelInternal(SELF_TEST_ALARM_ID)
        if (!canScheduleExact()) {
            AppLog.log("E", SCHEDULER_TAG, ERROR_EXACT_ALARM_DENIED)
            _exactAlarmDenied.value = true
            return false
        }
        val triggerAt = clockMillis() + SELF_TEST_DELAY_MS
        setAlarmClockInternal(SELF_TEST_ALARM_ID, triggerAt, extraTest = true)
        AppLog.log("I", SCHEDULER_TAG, "scheduled 60s self-test triggerAt=$triggerAt")
        return true
    }

    private suspend fun cancelAllPendingInternal() {
        val alarms = repository.observeAll().first()
        for (alarm in alarms) {
            cancelInternal(alarm.id)
        }
        cancelInternal(TEST_ALARM_ID)
        cancelInternal(SELF_TEST_ALARM_ID)
        AppLog.log("I", SCHEDULER_TAG, "cancelled all pending alarms count=${alarms.size}")
    }

    private fun setAlarmClockInternal(
        alarmId: Long,
        triggerAtMillis: Long,
        extraTest: Boolean = false,
    ) {
        val showIntent = PendingIntent.getActivity(
            appContext,
            alarmId.toInt(),
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val operation = buildAlarmOperationPendingIntent(alarmId, triggerAtMillis, extraTest)
        val info = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
        try {
            alarmManager.setAlarmClock(info, operation)
        } catch (_: SecurityException) {
            AppLog.log("E", SCHEDULER_TAG, ERROR_EXACT_ALARM_DENIED)
            _exactAlarmDenied.value = true
        }
    }

    private fun cancelInternal(alarmId: Long) {
        val operation = PendingIntent.getBroadcast(
            appContext,
            alarmId.toInt(),
            Intent(appContext, AlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )
        if (operation != null) {
            alarmManager.cancel(operation)
            operation.cancel()
        }
    }

    private fun buildAlarmOperationPendingIntent(
        alarmId: Long,
        scheduledAt: Long,
        extraTest: Boolean = false,
    ): PendingIntent {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_SCHEDULED_AT, scheduledAt)
            if (extraTest) {
                putExtra(EXTRA_TEST, true)
            }
        }
        return PendingIntent.getBroadcast(
            appContext,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
