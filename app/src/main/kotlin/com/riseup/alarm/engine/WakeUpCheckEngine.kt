package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.WAKE_UP_CHECK_WAIT_OPTIONS
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val WAKE_CHECK_SECONDS = 100
const val WAKE_PHRASE = "I am awake and ready"

const val WAKE_WAIT_REQUEST_CODE = 2005
const val WAKE_CHECK_DEADLINE_REQUEST_CODE = 2006
const val EXTRA_WAKE_WAIT_ENDS_AT = "wakeWaitEndsAt"
const val EXTRA_WAKE_CHECK_DEADLINE = "wakeCheckDeadline"

const val LOG_WAKE_CHECK_STARTED = "WAKE_CHECK started, deadline in 100 s"
const val LOG_TODO_PROMPT_31 = "TODO prompt 31"
private const val WAKE_CHECK_TAG = "WakeUpCheck"

/**
 * In-memory debug override toggled from Developer menu: "Wake wait = 1 minute (debug)".
 */
object WakeWaitDebugOverrides {
    private val _forceOneMinuteWaitFlow = MutableStateFlow(false)
    val forceOneMinuteWaitFlow: StateFlow<Boolean> = _forceOneMinuteWaitFlow.asStateFlow()

    val forceOneMinuteWait: Boolean
        get() = _forceOneMinuteWaitFlow.value

    fun setForceOneMinuteWait(enabled: Boolean) {
        _forceOneMinuteWaitFlow.value = enabled
    }
}

sealed interface AfterPrepDecision {
    data class StartWakeWait(val endsAtMillis: Long) : AfterPrepDecision
    data class StartTlWait(val deadlineMillis: Long) : AfterPrepDecision
    data class StartMonitor(val monitorEndsAtMillis: Long) : AfterPrepDecision
    data object Finish : AfterPrepDecision
}

fun decideAfterPrep(
    alarm: Alarm,
    nowMillis: Long,
    monitorDurationMinutes: Int = AppConfig.MONITOR_DEFAULT_MINUTES,
    debugForceOneMinuteWait: Boolean = WakeWaitDebugOverrides.forceOneMinuteWait,
    startWindowSec: Int = AppConfig.TL_START_WINDOW_SEC,
): AfterPrepDecision = decideAfterPrep(
    wakeUpCheckEnabled = alarm.wakeUpCheckEnabled,
    wakeUpCheckWaitMin = alarm.wakeUpCheckWaitMin,
    awakeMonitorEnabled = alarm.awakeMonitorEnabled,
    nowMillis = nowMillis,
    monitorDurationMinutes = monitorDurationMinutes,
    debugForceOneMinuteWait = debugForceOneMinuteWait,
    timelapseEnabled = alarm.timelapseEnabled,
    startWindowSec = startWindowSec,
)

fun decideAfterPrep(
    wakeUpCheckEnabled: Boolean,
    wakeUpCheckWaitMin: Int,
    awakeMonitorEnabled: Boolean,
    nowMillis: Long,
    monitorDurationMinutes: Int = AppConfig.MONITOR_DEFAULT_MINUTES,
    debugForceOneMinuteWait: Boolean = false,
    timelapseEnabled: Boolean = false,
    startWindowSec: Int = AppConfig.TL_START_WINDOW_SEC,
): AfterPrepDecision = when {
    wakeUpCheckEnabled -> {
        val waitMinutes = when {
            debugForceOneMinuteWait -> 1
            wakeUpCheckWaitMin in WAKE_UP_CHECK_WAIT_OPTIONS -> wakeUpCheckWaitMin
            else -> 5
        }
        AfterPrepDecision.StartWakeWait(nowMillis + waitMinutes.toLong() * 60_000L)
    }
    timelapseEnabled -> {
        val safeWindowSec = startWindowSec.coerceIn(
            SettingsStore.MIN_TL_START_WINDOW_SEC,
            SettingsStore.MAX_TL_START_WINDOW_SEC,
        )
        AfterPrepDecision.StartTlWait(nowMillis + safeWindowSec.toLong() * 1_000L)
    }
    awakeMonitorEnabled -> AfterPrepDecision.StartMonitor(
        computeMonitorEndsAt(nowMillis, monitorDurationMinutes),
    )
    else -> AfterPrepDecision.Finish
}

interface WakeUpCheckAlarmPort {
    fun scheduleWakeWaitEnd(endsAtMillis: Long, alarmId: Long)
    fun cancelWakeWaitEnd()
    fun scheduleWakeCheckDeadline(deadlineMillis: Long, alarmId: Long)
    fun cancelWakeCheckDeadline()
}

class AndroidWakeUpCheckAlarmPort(
    context: Context,
) : WakeUpCheckAlarmPort {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun scheduleWakeWaitEnd(endsAtMillis: Long, alarmId: Long) {
        cancelWakeWaitEnd()
        val pi = buildPendingIntent(
            receiverClass = WakeWaitReceiver::class.java,
            requestCode = WAKE_WAIT_REQUEST_CODE,
            extraKey = EXTRA_WAKE_WAIT_ENDS_AT,
            targetMillis = endsAtMillis,
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        scheduleExact(pi, endsAtMillis, "wake wait end")
    }

    override fun cancelWakeWaitEnd() {
        val pi = buildPendingIntent(
            receiverClass = WakeWaitReceiver::class.java,
            requestCode = WAKE_WAIT_REQUEST_CODE,
            extraKey = EXTRA_WAKE_WAIT_ENDS_AT,
            targetMillis = 0L,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    override fun scheduleWakeCheckDeadline(deadlineMillis: Long, alarmId: Long) {
        cancelWakeCheckDeadline()
        val pi = buildPendingIntent(
            receiverClass = WakeCheckDeadlineReceiver::class.java,
            requestCode = WAKE_CHECK_DEADLINE_REQUEST_CODE,
            extraKey = EXTRA_WAKE_CHECK_DEADLINE,
            targetMillis = deadlineMillis,
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        scheduleExact(pi, deadlineMillis, "wake check deadline")
    }

    override fun cancelWakeCheckDeadline() {
        val pi = buildPendingIntent(
            receiverClass = WakeCheckDeadlineReceiver::class.java,
            requestCode = WAKE_CHECK_DEADLINE_REQUEST_CODE,
            extraKey = EXTRA_WAKE_CHECK_DEADLINE,
            targetMillis = 0L,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun scheduleExact(pi: PendingIntent, triggerAtMillis: Long, label: String) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                AppLog.log("E", WAKE_CHECK_TAG, ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
            AppLog.log("I", WAKE_CHECK_TAG, "$label scheduled at=$triggerAtMillis")
        } catch (_: SecurityException) {
            AppLog.log("E", WAKE_CHECK_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }
    }

    private fun buildPendingIntent(
        receiverClass: Class<*>,
        requestCode: Int,
        extraKey: String,
        targetMillis: Long,
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, receiverClass).apply {
            putExtra(extraKey, targetMillis)
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
    }
}

class WakeUpCheckFlowCoordinator(
    private val alarmRepository: AlarmRepository,
    private val sessionRepository: SessionRepository,
    private val alarmPort: WakeUpCheckAlarmPort,
    private val startRingingService: (Long) -> Unit,
    private val monitorDurationMinutesProvider: suspend () -> Int = { AppConfig.MONITOR_DEFAULT_MINUTES },
    private val onMonitorStarted: suspend (startedAt: Long, endsAt: Long, alarmId: Long) -> Unit = { _, _, _ -> },
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val debugForceOneMinuteProvider: () -> Boolean = { WakeWaitDebugOverrides.forceOneMinuteWait },
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", WAKE_CHECK_TAG, msg) },
    private val onPostWakeWaitNotification: (Long) -> Unit = {},
    private val onCancelWakeWaitNotification: () -> Unit = {},
    private val onPostWakeCheckNotification: () -> Unit = {},
    private val onCancelWakeCheckNotification: () -> Unit = {},
    private val startWindowSecProvider: suspend () -> Int = { AppConfig.TL_START_WINDOW_SEC },
    private val onStartTlWait: suspend (deadlineMillis: Long, alarmId: Long) -> Boolean = { _, _ -> false },
) {
    private val mutex = Mutex()

    fun showWakeCheckPrompt() {
        logInfo(LOG_TODO_PROMPT_31)
        onPostWakeCheckNotification()
    }

    suspend fun applyAfterPrep(currentOverride: AlarmSession? = null): Boolean = mutex.withLock {
        val current = currentOverride ?: sessionRepository.refresh()
        if (current.state != SessionState.MISSIONS_DONE &&
            current.state != SessionState.PREP &&
            current.state != SessionState.WAKE_WAIT &&
            current.state != SessionState.WAKE_CHECK
        ) {
            return@withLock false
        }
        val now = clockMillis()
        val monitorMinutes = monitorDurationMinutesProvider()
        val decision = resolveDecision(current.alarmId, now, monitorMinutes)
        when (decision) {
            is AfterPrepDecision.StartWakeWait -> {
                val ok = sessionRepository.apply(SessionEvent.StartWakeWait(decision.endsAtMillis)) is SessionReduction.Ok
                if (ok) {
                    alarmPort.scheduleWakeWaitEnd(decision.endsAtMillis, current.alarmId)
                    onCancelWakeCheckNotification()
                    onPostWakeWaitNotification(decision.endsAtMillis)
                    logInfo("WAKE_WAIT started endsAt=${decision.endsAtMillis}")
                }
                ok
            }
            is AfterPrepDecision.StartTlWait -> {
                alarmPort.cancelWakeWaitEnd()
                alarmPort.cancelWakeCheckDeadline()
                onCancelWakeWaitNotification()
                onCancelWakeCheckNotification()
                onStartTlWait(decision.deadlineMillis, current.alarmId)
            }
            is AfterPrepDecision.StartMonitor -> {
                val ok = sessionRepository.apply(SessionEvent.StartMonitor(decision.monitorEndsAtMillis)) is SessionReduction.Ok
                if (ok) {
                    alarmPort.cancelWakeWaitEnd()
                    alarmPort.cancelWakeCheckDeadline()
                    onCancelWakeWaitNotification()
                    onCancelWakeCheckNotification()
                    onMonitorStarted(now, decision.monitorEndsAtMillis, current.alarmId)
                }
                ok
            }
            AfterPrepDecision.Finish -> {
                alarmPort.cancelWakeWaitEnd()
                alarmPort.cancelWakeCheckDeadline()
                onCancelWakeWaitNotification()
                onCancelWakeCheckNotification()
                sessionRepository.apply(SessionEvent.Finish) is SessionReduction.Ok
            }
        }
    }

    suspend fun onWakeWaitEnded(expectedEndsAt: Long? = null): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.WAKE_WAIT) return@withLock false
        if (expectedEndsAt != null && current.wakeWaitEndsAt > 0L && current.wakeWaitEndsAt != expectedEndsAt) {
            return@withLock false
        }
        val now = clockMillis()
        if (current.wakeWaitEndsAt > 0L && now < current.wakeWaitEndsAt) return@withLock false
        startWakeCheckUnlocked(current.alarmId, now)
    }

    suspend fun skipWakeWaitNow(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.WAKE_WAIT) return@withLock false
        startWakeCheckUnlocked(current.alarmId, clockMillis())
    }

    suspend fun onWakeCheckDeadlineExpired(expectedDeadline: Long? = null): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.WAKE_CHECK) return@withLock false
        if (expectedDeadline != null && current.wakeCheckDeadline > 0L && current.wakeCheckDeadline != expectedDeadline) {
            return@withLock false
        }
        val now = clockMillis()
        if (current.wakeCheckDeadline > 0L && now < current.wakeCheckDeadline) return@withLock false

        val reduction = sessionRepository.apply(SessionEvent.WakeCheckFailed(now = now))
        if (reduction !is SessionReduction.Ok) return@withLock false
        alarmPort.cancelWakeCheckDeadline()
        onCancelWakeCheckNotification()
        onCancelWakeWaitNotification()
        logInfo("WAKE_CHECK failed, re-ringing alarmId=${current.alarmId}")
        startRingingService(current.alarmId)
        true
    }

    suspend fun turnOffFromWakeWait(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.WAKE_WAIT) return@withLock false
        alarmPort.cancelWakeWaitEnd()
        alarmPort.cancelWakeCheckDeadline()
        onCancelWakeWaitNotification()
        onCancelWakeCheckNotification()
        resolveNextAfterCheckUnlocked(current)
    }

    suspend fun confirmAwake(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.WAKE_CHECK) return@withLock false
        val now = clockMillis()
        // Deadline receiver wins at or after wakeCheckDeadline.
        if (current.wakeCheckDeadline > 0L && now >= current.wakeCheckDeadline) {
            return@withLock false
        }
        alarmPort.cancelWakeWaitEnd()
        alarmPort.cancelWakeCheckDeadline()
        onCancelWakeWaitNotification()
        onCancelWakeCheckNotification()
        resolveNextAfterCheckUnlocked(current)
    }

    private suspend fun resolveNextAfterCheckUnlocked(current: AlarmSession): Boolean {
        val now = clockMillis()
        val monitorMinutes = monitorDurationMinutesProvider()
        val startWindowSec = startWindowSecProvider()
        val alarm = if (current.alarmId > 0L) alarmRepository.getById(current.alarmId) else null
        val decision = if (alarm != null) {
            decideAfterPrep(
                wakeUpCheckEnabled = false,
                wakeUpCheckWaitMin = alarm.wakeUpCheckWaitMin,
                awakeMonitorEnabled = alarm.awakeMonitorEnabled,
                nowMillis = now,
                monitorDurationMinutes = monitorMinutes,
                timelapseEnabled = alarm.timelapseEnabled,
                startWindowSec = startWindowSec,
            )
        } else if (current.alarmId == TEST_ALARM_ID) {
            decideAfterPrep(
                wakeUpCheckEnabled = false,
                wakeUpCheckWaitMin = 5,
                awakeMonitorEnabled = true,
                nowMillis = now,
                monitorDurationMinutes = monitorMinutes,
            )
        } else {
            AfterPrepDecision.Finish
        }
        return when (decision) {
            is AfterPrepDecision.StartTlWait -> onStartTlWait(decision.deadlineMillis, current.alarmId)
            is AfterPrepDecision.StartMonitor -> {
                val ok = sessionRepository.apply(SessionEvent.StartMonitor(decision.monitorEndsAtMillis)) is SessionReduction.Ok
                if (ok) {
                    onMonitorStarted(now, decision.monitorEndsAtMillis, current.alarmId)
                }
                ok
            }
            AfterPrepDecision.Finish,
            is AfterPrepDecision.StartWakeWait,
            -> sessionRepository.apply(SessionEvent.Finish) is SessionReduction.Ok
        }
    }

    fun resumeWakeWait(session: AlarmSession) {
        if (session.state != SessionState.WAKE_WAIT || session.wakeWaitEndsAt <= 0L) return
        alarmPort.scheduleWakeWaitEnd(session.wakeWaitEndsAt, session.alarmId)
        onPostWakeWaitNotification(session.wakeWaitEndsAt)
        logInfo("WAKE_WAIT resumed endsAt=${session.wakeWaitEndsAt}")
    }

    fun resumeWakeCheck(session: AlarmSession) {
        if (session.state != SessionState.WAKE_CHECK || session.wakeCheckDeadline <= 0L) return
        alarmPort.scheduleWakeCheckDeadline(session.wakeCheckDeadline, session.alarmId)
        logInfo("WAKE_CHECK resumed deadline=${session.wakeCheckDeadline}")
        showWakeCheckPrompt()
    }

    private suspend fun startWakeCheckUnlocked(alarmId: Long, now: Long): Boolean {
        val deadline = now + WAKE_CHECK_SECONDS.toLong() * 1_000L
        val reduction = sessionRepository.apply(SessionEvent.WakeWaitEnded(deadline = deadline))
        if (reduction !is SessionReduction.Ok) return false
        alarmPort.cancelWakeWaitEnd()
        onCancelWakeWaitNotification()
        alarmPort.scheduleWakeCheckDeadline(deadline, alarmId)
        logInfo(LOG_WAKE_CHECK_STARTED)
        showWakeCheckPrompt()
        return true
    }

    private suspend fun resolveDecision(
        alarmId: Long,
        nowMillis: Long,
        monitorMinutes: Int,
    ): AfterPrepDecision {
        if (alarmId == SELF_TEST_ALARM_ID) {
            return AfterPrepDecision.Finish
        }
        if (alarmId == TEST_ALARM_ID) {
            return decideAfterPrep(
                wakeUpCheckEnabled = false,
                wakeUpCheckWaitMin = 5,
                awakeMonitorEnabled = true,
                nowMillis = nowMillis,
                monitorDurationMinutes = monitorMinutes,
                debugForceOneMinuteWait = debugForceOneMinuteProvider(),
            )
        }
        if (alarmId <= 0L) {
            return AfterPrepDecision.Finish
        }
        val alarm = alarmRepository.getById(alarmId) ?: return AfterPrepDecision.Finish
        return decideAfterPrep(
            alarm = alarm,
            nowMillis = nowMillis,
            monitorDurationMinutes = monitorMinutes,
            debugForceOneMinuteWait = debugForceOneMinuteProvider(),
            startWindowSec = startWindowSecProvider(),
        )
    }
}
