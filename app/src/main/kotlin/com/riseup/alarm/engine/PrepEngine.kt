package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val ERROR_CLOCK_JUMP = "E_CLOCK_JUMP"
const val PREP_CLOCK_JUMP_THRESHOLD_MS = 5_000L
const val PREP_END_REQUEST_CODE = -301
const val EXTRA_PREP_ENDS_AT = "prepEndsAt"
private const val PREP_TAG = "Prep"

/**
 * In-memory debug override toggled from Developer menu: "Prep = 1 minute (debug)".
 */
object PrepDebugOverrides {
    private val _forceOneMinutePrepFlow = MutableStateFlow(false)
    val forceOneMinutePrepFlow: StateFlow<Boolean> = _forceOneMinutePrepFlow.asStateFlow()

    val forceOneMinutePrep: Boolean
        get() = _forceOneMinutePrepFlow.value

    fun setForceOneMinutePrep(enabled: Boolean) {
        _forceOneMinutePrepFlow.value = enabled
    }
}

fun clampPrepMinutes(prepMinutes: Int): Int =
    prepMinutes.coerceIn(0, AppConfig.PREP_MAX_MINUTES)

fun computePrepEndsAt(
    nowMillis: Long,
    prepMinutes: Int,
): Long = nowMillis + clampPrepMinutes(prepMinutes) * 60_000L

fun computeMonitorEndsAt(
    nowMillis: Long,
    monitorMinutes: Int = AppConfig.MONITOR_DEFAULT_MINUTES,
): Long = nowMillis + monitorMinutes.coerceAtLeast(1) * 60_000L

/**
 * Computes mm:ss strictly from remaining time (`prepEndsAt - now`), rounding up
 * fractional seconds so `60_000 ms` formats as `01:00` and `0 ms` formats as `00:00`.
 */
fun formatPrepCountdownMmSs(remainingMillis: Long): String {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    val totalSeconds = if (safeMillis == 0L) 0L else (safeMillis + 999L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

fun hasWallClockJumped(
    prevWallMillis: Long,
    prevElapsedMillis: Long,
    nowWallMillis: Long,
    nowElapsedMillis: Long,
    thresholdMillis: Long = PREP_CLOCK_JUMP_THRESHOLD_MS,
): Boolean {
    val wallDelta = nowWallMillis - prevWallMillis
    val elapsedDelta = nowElapsedMillis - prevElapsedMillis
    return abs(wallDelta - elapsedDelta) > thresholdMillis
}

interface PrepAlarmPort {
    fun schedulePrepEnd(prepEndsAtMillis: Long, alarmId: Long)
    fun cancelPrepEnd()
}

class AndroidPrepAlarmPort(
    context: Context,
) : PrepAlarmPort {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun schedulePrepEnd(prepEndsAtMillis: Long, alarmId: Long) {
        cancelPrepEnd()
        val pi = buildPendingIntent(prepEndsAtMillis, alarmId, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            ?: return
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prepEndsAtMillis, pi)
            } else {
                AppLog.log("E", PREP_TAG, ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prepEndsAtMillis, pi)
            }
            AppLog.log("I", PREP_TAG, "prep end scheduled at=$prepEndsAtMillis")
        } catch (_: SecurityException) {
            AppLog.log("E", PREP_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prepEndsAtMillis, pi)
            }
        }
    }

    override fun cancelPrepEnd() {
        val pi = buildPendingIntent(
            prepEndsAtMillis = 0L,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun buildPendingIntent(
        prepEndsAtMillis: Long,
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, PrepEndReceiver::class.java).apply {
            putExtra(EXTRA_PREP_ENDS_AT, prepEndsAtMillis)
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, PREP_END_REQUEST_CODE, intent, flags)
    }
}

data class PrepAlarmOptions(
    val prepMinutes: Int,
    val awakeMonitorEnabled: Boolean,
    val wakeUpCheckEnabled: Boolean = false,
    val timelapseEnabled: Boolean = false,
)

class PrepTransitionCoordinator(
    private val alarmRepository: AlarmRepository,
    private val sessionRepository: SessionRepository,
    private val prepAlarmPort: PrepAlarmPort,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val onPrepEndCue: (Long) -> Unit = {},
    private val logError: (String) -> Unit = { code -> AppLog.log("E", PREP_TAG, code) },
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", PREP_TAG, msg) },
    private val monitorDurationMinutesProvider: suspend () -> Int = { AppConfig.MONITOR_DEFAULT_MINUTES },
    private val onMonitorStarted: suspend (startedAt: Long, endsAt: Long, alarmId: Long) -> Unit = { _, _, _ -> },
    private val applyAfterPrep: (suspend (AlarmSession) -> Boolean)? = null,
    private val debugForceOneMinutePrepProvider: () -> Boolean = { false },
) {
    private val mutex = Mutex()

    suspend fun loadOptionsForSession(alarmId: Long): PrepAlarmOptions {
        if (alarmId == SELF_TEST_ALARM_ID) {
            return PrepAlarmOptions(prepMinutes = 0, awakeMonitorEnabled = false)
        }
        if (alarmId == TEST_ALARM_ID) {
            return PrepAlarmOptions(
                prepMinutes = clampPrepMinutes(AppConfig.PREP_DEFAULT_MINUTES),
                awakeMonitorEnabled = true,
            )
        }
        if (alarmId <= 0L) {
            return PrepAlarmOptions(prepMinutes = 0, awakeMonitorEnabled = false)
        }
        val alarm = alarmRepository.getById(alarmId)
            ?: return PrepAlarmOptions(prepMinutes = 0, awakeMonitorEnabled = false)
        return PrepAlarmOptions(
            prepMinutes = clampPrepMinutes(alarm.prepMinutes),
            awakeMonitorEnabled = alarm.awakeMonitorEnabled,
            wakeUpCheckEnabled = alarm.wakeUpCheckEnabled,
            timelapseEnabled = alarm.timelapseEnabled,
        )
    }

    suspend fun applyImmediateFinishIfNoPrepOrMonitor(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.MISSIONS_DONE) return@withLock false
        val options = loadOptionsForSession(current.alarmId)
        if (options.prepMinutes == 0 &&
            !options.awakeMonitorEnabled &&
            !options.wakeUpCheckEnabled &&
            !options.timelapseEnabled
        ) {
            return@withLock sessionRepository.apply(SessionEvent.Finish) is SessionReduction.Ok
        }
        false
    }

    suspend fun startStudyingNow(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.MISSIONS_DONE) return@withLock false
        val customHandler = applyAfterPrep
        if (customHandler != null) {
            return@withLock customHandler(current)
        }
        val options = loadOptionsForSession(current.alarmId)
        val now = clockMillis()
        val endsAt = if (options.awakeMonitorEnabled) {
            computeMonitorEndsAt(now, monitorDurationMinutesProvider())
        } else {
            0L
        }
        val event = if (options.awakeMonitorEnabled) {
            SessionEvent.StartMonitor(endsAt)
        } else {
            SessionEvent.Finish
        }
        val ok = sessionRepository.apply(event) is SessionReduction.Ok
        if (ok && options.awakeMonitorEnabled) {
            onMonitorStarted(now, endsAt, current.alarmId)
        }
        ok
    }

    suspend fun takePrepTime(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.MISSIONS_DONE) return@withLock false
        val options = loadOptionsForSession(current.alarmId)
        val clamped = clampPrepMinutes(options.prepMinutes)
        if (clamped <= 0) return@withLock false
        val safePrepMinutes = if (debugForceOneMinutePrepProvider()) 1 else clamped

        val prepEndsAt = computePrepEndsAt(clockMillis(), safePrepMinutes)
        val reduction = sessionRepository.apply(SessionEvent.StartPrep(prepEndsAt))
        if (reduction is SessionReduction.Ok) {
            prepAlarmPort.schedulePrepEnd(prepEndsAt, current.alarmId)
            return@withLock true
        }
        false
    }

    suspend fun ensurePrepAlarmScheduled(session: AlarmSession) = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state == SessionState.PREP && clockMillis() < current.prepEndsAt) {
            prepAlarmPort.schedulePrepEnd(current.prepEndsAt, session.alarmId)
            logInfo("prep resumed endsAt=${current.prepEndsAt}")
        }
    }

    suspend fun completePrep(
        playChimeAndWake: Boolean,
        expectedPrepEndsAt: Long? = null,
    ): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        completePrepUnlocked(
            current = current,
            playChimeAndWake = playChimeAndWake,
            expectedPrepEndsAt = expectedPrepEndsAt,
        )
    }

    suspend fun handleWallClockChange(): Boolean = mutex.withLock {
        val current = sessionRepository.refresh()
        if (current.state != SessionState.PREP) return@withLock false
        logError(ERROR_CLOCK_JUMP)
        val now = clockMillis()
        if (now < current.prepEndsAt) {
            prepAlarmPort.schedulePrepEnd(current.prepEndsAt, current.alarmId)
            return@withLock false
        }
        completePrepUnlocked(
            current = current,
            playChimeAndWake = true,
            expectedPrepEndsAt = null,
        )
    }

    private suspend fun completePrepUnlocked(
        current: AlarmSession,
        playChimeAndWake: Boolean,
        expectedPrepEndsAt: Long?,
    ): Boolean {
        if (current.state != SessionState.PREP) {
            return false
        }
        if (expectedPrepEndsAt != null && current.prepEndsAt > 0L && current.prepEndsAt != expectedPrepEndsAt) {
            return false
        }
        prepAlarmPort.cancelPrepEnd()
        val options = loadOptionsForSession(current.alarmId)
        if (playChimeAndWake || options.timelapseEnabled) {
            onPrepEndCue(current.alarmId)
        }
        val customHandler = applyAfterPrep
        if (customHandler != null) {
            return customHandler(current)
        }
        val now = clockMillis()
        val endsAt = if (options.awakeMonitorEnabled) {
            computeMonitorEndsAt(now, monitorDurationMinutesProvider())
        } else {
            0L
        }
        val event = if (options.awakeMonitorEnabled) {
            SessionEvent.StartMonitor(endsAt)
        } else {
            SessionEvent.Finish
        }
        val ok = sessionRepository.apply(event) is SessionReduction.Ok
        if (ok && options.awakeMonitorEnabled) {
            onMonitorStarted(now, endsAt, current.alarmId)
        }
        return ok
    }
}
