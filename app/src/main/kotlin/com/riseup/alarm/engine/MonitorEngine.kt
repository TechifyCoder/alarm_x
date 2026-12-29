package com.riseup.alarm.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.riseup.alarm.AppConfig
import com.riseup.alarm.MainActivity
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val SCREEN_OFF_LIMIT_DEFAULT_MIN = 3
const val SCREEN_OFF_LIMIT_MIN = 3
const val SCREEN_OFF_LIMIT_MAX = 10
const val MONITOR_OVERRIDE_MAX_MIN = 180

const val MONITOR_CHANNEL_ID = "monitor"
const val MONITOR_NOTIFICATION_ID = 1002
const val MONITOR_END_REQUEST_CODE = -401
const val MONITOR_RELAPSE_REQUEST_CODE = -402
const val MONITOR_CAPTURE_LOST_REQUEST_CODE = -403
const val EXTRA_MONITOR_ENDS_AT = "monitorEndsAt"

const val LOG_SCREEN_OFF_LIMIT = "SCREEN_OFF_LIMIT"
const val LOG_SCREEN_ON_CANCEL = "SCREEN_ON_CANCEL"
const val LOG_MONITOR_DONE = "MONITOR_DONE"
const val LOG_RELAPSE_COMPLETED = "RELAPSE_COMPLETED"
const val LOG_CAPTURE_LOST = "E_CAPTURE_LOST"
private const val MONITOR_TAG = "Monitor"

fun clampScreenOffLimitMin(minutes: Int): Int =
    minutes.coerceIn(SCREEN_OFF_LIMIT_MIN, SCREEN_OFF_LIMIT_MAX)

fun clampMonitorOverrideMin(minutes: Int): Int =
    minutes.coerceIn(0, MONITOR_OVERRIDE_MAX_MIN)

fun resolveMonitorDurationMinutes(overrideMinutes: Int): Int =
    if (overrideMinutes > 0) clampMonitorOverrideMin(overrideMinutes) else AppConfig.MONITOR_DEFAULT_MINUTES

fun computeRelapseTriggerAt(
    offSinceMillis: Long,
    screenOffLimitMin: Int,
): Long = offSinceMillis + clampScreenOffLimitMin(screenOffLimitMin) * 60_000L

fun formatMonitorDurationHhMmSs(durationMillis: Long): String {
    val safeMillis = durationMillis.coerceAtLeast(0L)
    val totalSeconds = if (safeMillis == 0L) 0L else (safeMillis + 999L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatTimeLeftHms(durationMillis: Long): String {
    val safeMillis = durationMillis.coerceAtLeast(0L)
    val totalSeconds = if (safeMillis == 0L) 0L else (safeMillis + 999L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
}

fun shouldAutoEndAt(
    monitorEndsAtMillis: Long,
    nowMillis: Long,
): Boolean = monitorEndsAtMillis > 0L && nowMillis >= monitorEndsAtMillis

fun isCaptureLost(
    lastFrameAtMillis: Long,
    nowMillis: Long,
    isPaused: Boolean,
    thresholdSeconds: Int = AppConfig.CAPTURE_LOST_SECONDS,
): Boolean {
    if (isPaused || lastFrameAtMillis <= 0L) return false
    val thresholdMs = thresholdSeconds.coerceAtLeast(1).toLong() * 1_000L
    return (nowMillis - lastFrameAtMillis) >= thresholdMs
}

fun isTimelapseSessionActive(session: AlarmSession): Boolean =
    session.state == SessionState.MONITORING && session.monitorMode == MonitorMode.STAND

fun formatMonitorMinutesLeft(remainingMillis: Long): Int {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    if (safeMillis == 0L) return 0
    return ((safeMillis + 59_999L) / 60_000L).toInt()
}

fun shouldIgnoreMonitorEvent(state: SessionState): Boolean =
    state != SessionState.MONITORING

interface MonitorAlarmPort {
    fun scheduleMonitorEnd(monitorEndsAtMillis: Long, alarmId: Long)
    fun cancelMonitorEnd()
    fun scheduleRelapse(triggerAtMillis: Long, alarmId: Long)
    fun cancelRelapse()
    fun scheduleCaptureLostCheck(triggerAtMillis: Long, alarmId: Long) {}
    fun cancelCaptureLostCheck() {}
}

class AndroidMonitorAlarmPort(
    context: Context,
) : MonitorAlarmPort {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun scheduleMonitorEnd(monitorEndsAtMillis: Long, alarmId: Long) {
        cancelMonitorEnd()
        val pi = buildMonitorEndPendingIntent(
            monitorEndsAtMillis = monitorEndsAtMillis,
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
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, monitorEndsAtMillis, pi)
            } else {
                AppLog.log("E", MONITOR_TAG, ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, monitorEndsAtMillis, pi)
            }
            AppLog.log("I", MONITOR_TAG, "monitor end scheduled at=$monitorEndsAtMillis")
        } catch (_: SecurityException) {
            AppLog.log("E", MONITOR_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, monitorEndsAtMillis, pi)
            }
        }
    }

    override fun cancelMonitorEnd() {
        val pi = buildMonitorEndPendingIntent(
            monitorEndsAtMillis = 0L,
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    override fun scheduleRelapse(triggerAtMillis: Long, alarmId: Long) {
        cancelRelapse()
        val opIntent = buildRelapsePendingIntent(
            alarmId = alarmId,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ) ?: return
        val showIntent = PendingIntent.getActivity(
            appContext,
            MONITOR_RELAPSE_REQUEST_CODE,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            // AlarmClock is exempt from Doze so screen-off relapse fires on time.
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent),
                opIntent,
            )
            AppLog.log("I", MONITOR_TAG, "relapse alarm armed at=$triggerAtMillis")
        } catch (_: SecurityException) {
            AppLog.log("E", MONITOR_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, opIntent)
            }
        }
    }

    override fun cancelRelapse() {
        val pi = buildRelapsePendingIntent(
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    override fun scheduleCaptureLostCheck(triggerAtMillis: Long, alarmId: Long) {
        cancelCaptureLostCheck()
        val pi = buildCaptureLostPendingIntent(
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
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                AppLog.log("E", MONITOR_TAG, ERROR_EXACT_ALARM_DENIED)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (_: SecurityException) {
            AppLog.log("E", MONITOR_TAG, ERROR_EXACT_ALARM_DENIED)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }
    }

    override fun cancelCaptureLostCheck() {
        val pi = buildCaptureLostPendingIntent(
            alarmId = 0L,
            flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun buildCaptureLostPendingIntent(
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, CaptureLostReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, MONITOR_CAPTURE_LOST_REQUEST_CODE, intent, flags)
    }

    private fun buildMonitorEndPendingIntent(
        monitorEndsAtMillis: Long,
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, MonitorEndReceiver::class.java).apply {
            putExtra(EXTRA_MONITOR_ENDS_AT, monitorEndsAtMillis)
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, MONITOR_END_REQUEST_CODE, intent, flags)
    }

    private fun buildRelapsePendingIntent(
        alarmId: Long,
        flags: Int,
    ): PendingIntent? {
        val intent = Intent(appContext, MonitorRelapseReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(appContext, MONITOR_RELAPSE_REQUEST_CODE, intent, flags)
    }
}

class MonitorCoordinator(
    private val sessionRepository: SessionRepository,
    private val monitorStateStore: MonitorStateStore,
    private val monitorAlarmPort: MonitorAlarmPort,
    private val startMonitorService: () -> Unit,
    private val startRingingService: (Long) -> Unit,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", MONITOR_TAG, msg) },
    private val onMonitorEnteredHook: suspend (nowMillis: Long, alarmId: Long) -> Unit = { _, _ -> },
    private val onRelapseOrEndHook: suspend () -> Unit = {},
    private val onMonitorCompletedHook: suspend (AlarmSession) -> Unit = {},
    private val onStopCapture: () -> Unit = {},
    private val logError: (String) -> Unit = { code -> AppLog.log("E", MONITOR_TAG, code) },
) {
    private val mutex = Mutex()

    suspend fun onMonitorStarted(startedAt: Long, endsAt: Long, alarmId: Long) {
        mutex.withLock {
            val mode = sessionRepository.session.value.monitorMode
            monitorStateStore.saveMonitorWindow(startedAtMillis = startedAt, endsAtMillis = endsAt)
            monitorStateStore.setOffSinceMillis(0L)
            monitorAlarmPort.cancelRelapse()
            monitorAlarmPort.scheduleMonitorEnd(endsAt, alarmId)
            if (mode == MonitorMode.STAND) {
                monitorStateStore.saveStandSession(
                    modeName = MonitorMode.STAND.name,
                    lastFrameAtMillis = startedAt,
                    capturePaused = false,
                )
                monitorAlarmPort.scheduleCaptureLostCheck(
                    startedAt + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
                    alarmId,
                )
            } else {
                monitorStateStore.saveStandSession(
                    modeName = MonitorMode.SCREEN.name,
                    lastFrameAtMillis = 0L,
                    capturePaused = false,
                )
                monitorAlarmPort.cancelCaptureLostCheck()
            }
            startMonitorService()
            logInfo("monitor started endsAt=$endsAt alarmId=$alarmId")
        }
        onMonitorEnteredHook(startedAt, alarmId)
    }

    suspend fun onStandCaptureStarted(
        sessionId: String,
        useFront: Boolean,
        nowMillis: Long = clockMillis(),
    ) = mutex.withLock {
        val session = sessionRepository.refresh()
        if (session.state != SessionState.MONITORING || session.monitorMode != MonitorMode.STAND) {
            return@withLock
        }
        monitorStateStore.saveStandSession(
            modeName = MonitorMode.STAND.name,
            sessionId = sessionId,
            useFront = useFront,
            lastFrameAtMillis = nowMillis,
            capturePaused = false,
        )
        monitorAlarmPort.scheduleCaptureLostCheck(
            nowMillis + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
            session.alarmId,
        )
    }

    suspend fun onStandFrameSaved(
        nowMillis: Long = clockMillis(),
        scheduleAlarm: Boolean = true,
    ) = mutex.withLock {
        val session = sessionRepository.refresh()
        if (session.state != SessionState.MONITORING || session.monitorMode != MonitorMode.STAND) {
            return@withLock
        }
        monitorStateStore.updateCaptureHeartbeat(lastFrameAtMillis = nowMillis, paused = false)
        if (scheduleAlarm) {
            monitorAlarmPort.scheduleCaptureLostCheck(
                nowMillis + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
                session.alarmId,
            )
        }
    }

    suspend fun onStandPauseChanged(
        paused: Boolean,
        nowMillis: Long = clockMillis(),
    ) = mutex.withLock {
        val session = sessionRepository.refresh()
        if (session.state != SessionState.MONITORING || session.monitorMode != MonitorMode.STAND) {
            return@withLock
        }
        monitorStateStore.updateCaptureHeartbeat(lastFrameAtMillis = nowMillis, paused = paused)
        if (paused) {
            monitorAlarmPort.cancelCaptureLostCheck()
        } else {
            monitorAlarmPort.scheduleCaptureLostCheck(
                nowMillis + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
                session.alarmId,
            )
        }
    }

    suspend fun evaluateCaptureLost(nowMillis: Long = clockMillis()): Boolean {
        var finishedSession: AlarmSession? = null
        var relapsed = false
        mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MONITORING || session.monitorMode != MonitorMode.STAND) {
                monitorAlarmPort.cancelCaptureLostCheck()
                return@withLock
            }
            if (shouldAutoEndAt(session.monitorEndsAt, nowMillis)) {
                if (completeMonitorUnlocked(session)) {
                    finishedSession = session
                }
                return@withLock
            }
            val prefs = monitorStateStore.current()
            if (prefs.capturePaused) {
                return@withLock
            }
            val baseline = maxOf(prefs.lastFrameAtMillis, prefs.monitorStartedAtMillis)
            if (!isCaptureLost(baseline, nowMillis, isPaused = false)) {
                return@withLock
            }
            if (session.monitorEndsAt > 0L) {
                monitorStateStore.saveMonitorEndsAt(session.monitorEndsAt)
            }
            monitorStateStore.saveStandSession(
                modeName = MonitorMode.STAND.name,
                lastFrameAtMillis = 0L,
                capturePaused = false,
            )
            monitorStateStore.setOffSinceMillis(0L)
            monitorAlarmPort.cancelCaptureLostCheck()
            monitorAlarmPort.cancelRelapse()
            monitorAlarmPort.cancelMonitorEnd()
            onStopCapture()
            val reduction = sessionRepository.apply(SessionEvent.Relapse(nowMillis))
            if (reduction is SessionReduction.Ok) {
                logError(LOG_CAPTURE_LOST)
                startRingingService(session.alarmId)
                relapsed = true
            }
        }
        val completed = finishedSession
        if (completed != null) {
            onRelapseOrEndHook()
            onMonitorCompletedHook(completed)
            return true
        }
        if (relapsed) {
            onRelapseOrEndHook()
        }
        return relapsed
    }

    suspend fun abortMonitorForEmergency() = mutex.withLock {
        monitorAlarmPort.cancelRelapse()
        monitorAlarmPort.cancelMonitorEnd()
        monitorAlarmPort.cancelCaptureLostCheck()
        monitorStateStore.clearActiveMonitorState()
    }

    suspend fun onServiceStartEvaluate(isScreenInteractive: Boolean): Boolean {
        var notifyEnded = false
        val result = mutex.withLock {
            val session = sessionRepository.refresh()
            if (shouldIgnoreMonitorEvent(session.state)) {
                monitorAlarmPort.cancelRelapse()
                monitorAlarmPort.cancelMonitorEnd()
                return@withLock false
            }
            val now = clockMillis()
            if (session.monitorEndsAt > 0L) {
                monitorStateStore.saveMonitorEndsAt(session.monitorEndsAt)
                if (now >= session.monitorEndsAt) {
                    notifyEnded = completeMonitorUnlocked(session)
                    return@withLock false
                }
                monitorAlarmPort.scheduleMonitorEnd(session.monitorEndsAt, session.alarmId)
            }

            if (session.monitorMode == MonitorMode.STAND) {
                val prefs = monitorStateStore.current()
                if (!prefs.capturePaused) {
                    val baseline = maxOf(prefs.lastFrameAtMillis, prefs.monitorStartedAtMillis)
                    if (isCaptureLost(baseline, now, isPaused = false)) {
                        notifyEnded = triggerCaptureLostUnlocked(session, now)
                        return@withLock false
                    }
                    if (baseline > 0L) {
                        monitorAlarmPort.scheduleCaptureLostCheck(
                            baseline + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
                            session.alarmId,
                        )
                    }
                }
            }

            if (isScreenInteractive) {
                monitorAlarmPort.cancelRelapse()
                monitorStateStore.setOffSinceMillis(0L)
            } else {
                val prefs = monitorStateStore.current()
                val offSince = if (prefs.offSinceMillis > 0L) prefs.offSinceMillis else now
                if (prefs.offSinceMillis == 0L) {
                    monitorStateStore.setOffSinceMillis(offSince)
                }
                val triggerAt = computeRelapseTriggerAt(offSince, prefs.screenOffLimitMin)
                if (now >= triggerAt) {
                    notifyEnded = triggerRelapseUnlocked(session, now)
                    return@withLock false
                }
                monitorAlarmPort.scheduleRelapse(triggerAt, session.alarmId)
            }
            true
        }
        if (notifyEnded) onRelapseOrEndHook()
        return result
    }

    suspend fun onScreenOff(nowMillis: Long = clockMillis()): Boolean = mutex.withLock {
        val session = sessionRepository.refresh()
        if (shouldIgnoreMonitorEvent(session.state)) return@withLock false

        val prefs = monitorStateStore.current()
        val offSince = if (prefs.offSinceMillis > 0L) prefs.offSinceMillis else nowMillis
        if (prefs.offSinceMillis == 0L) {
            monitorStateStore.setOffSinceMillis(offSince)
        }
        val triggerAt = computeRelapseTriggerAt(offSince, prefs.screenOffLimitMin)
        monitorAlarmPort.scheduleRelapse(triggerAt, session.alarmId)
        logInfo("screen off offSince=$offSince relapseAt=$triggerAt")
        true
    }

    suspend fun onScreenOn(): Boolean = mutex.withLock {
        monitorAlarmPort.cancelRelapse()
        val prefs = monitorStateStore.current()
        val hadOffInterval = prefs.offSinceMillis > 0L
        if (hadOffInterval) {
            monitorStateStore.setOffSinceMillis(0L)
            logInfo(LOG_SCREEN_ON_CANCEL)
        }
        hadOffInterval
    }

    suspend fun onRelapseAlarmFired(
        nowMillis: Long = clockMillis(),
        isScreenInteractive: Boolean,
    ): Boolean {
        val triggered = mutex.withLock {
            val session = sessionRepository.refresh()
            if (shouldIgnoreMonitorEvent(session.state)) {
                monitorAlarmPort.cancelRelapse()
                return@withLock false
            }
            if (isScreenInteractive) {
                monitorStateStore.setOffSinceMillis(0L)
                logInfo("relapse ignored because screen is interactive")
                return@withLock false
            }
            triggerRelapseUnlocked(session, nowMillis)
        }
        if (triggered) onRelapseOrEndHook()
        return triggered
    }

    suspend fun onMonitorEndFired(expectedEndsAt: Long? = null): Boolean {
        var finishedSession: AlarmSession? = null
        val completed = mutex.withLock {
            val session = sessionRepository.refresh()
            if (shouldIgnoreMonitorEvent(session.state)) return@withLock false
            if (expectedEndsAt != null && session.monitorEndsAt > 0L && session.monitorEndsAt != expectedEndsAt) {
                return@withLock false
            }
            val ok = completeMonitorUnlocked(session)
            if (ok) finishedSession = session
            ok
        }
        if (completed) {
            onRelapseOrEndHook()
            finishedSession?.let { onMonitorCompletedHook(it) }
        }
        return completed
    }

    suspend fun returnFromRelapseMissionToMonitoring(): Boolean {
        var enteredPair: Pair<Long, Long>? = null
        var endedMonitor = false
        val ok = mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MISSIONS_DONE || session.ringReason != RingReason.RELAPSE) {
                return@withLock false
            }
            val prefs = monitorStateStore.current()
            val now = clockMillis()
            val restoredMode = if (prefs.savedMonitorMode == MonitorMode.STAND.name) {
                MonitorMode.STAND
            } else {
                MonitorMode.SCREEN
            }
            val preservedEndsAt = if (prefs.savedMonitorEndsAtMillis > 0L) {
                prefs.savedMonitorEndsAtMillis
            } else {
                now + resolveMonitorDurationMinutes(prefs.monitorOverrideMin) * 60_000L
            }
            logInfo(LOG_RELAPSE_COMPLETED)
            if (preservedEndsAt <= now) {
                monitorAlarmPort.cancelRelapse()
                monitorAlarmPort.cancelMonitorEnd()
                monitorAlarmPort.cancelCaptureLostCheck()
                monitorStateStore.clearActiveMonitorState()
                logInfo(LOG_MONITOR_DONE)
                endedMonitor = sessionRepository.apply(SessionEvent.Finish) is SessionReduction.Ok
                if (endedMonitor) {
                    onMonitorCompletedHook(session.copy(monitorMode = restoredMode))
                }
                return@withLock endedMonitor
            }
            val started = sessionRepository.apply(
                SessionEvent.StartMonitor(preservedEndsAt, mode = restoredMode),
            )
            if (started is SessionReduction.Ok) {
                monitorStateStore.setOffSinceMillis(0L)
                monitorAlarmPort.cancelRelapse()
                monitorAlarmPort.scheduleMonitorEnd(preservedEndsAt, session.alarmId)
                if (restoredMode == MonitorMode.STAND) {
                    monitorStateStore.updateCaptureHeartbeat(lastFrameAtMillis = now, paused = false)
                    monitorAlarmPort.scheduleCaptureLostCheck(
                        now + AppConfig.CAPTURE_LOST_SECONDS.toLong() * 1_000L,
                        session.alarmId,
                    )
                } else {
                    monitorAlarmPort.cancelCaptureLostCheck()
                }
                startMonitorService()
                enteredPair = now to session.alarmId
                logInfo("relapse resumed monitoring endsAt=$preservedEndsAt mode=${restoredMode.name}")
                return@withLock true
            }
            false
        }
        enteredPair?.let { (now, alarmId) -> onMonitorEnteredHook(now, alarmId) }
        if (endedMonitor) onRelapseOrEndHook()
        return ok
    }

    suspend fun handleBootInterruptAndRelapse(session: AlarmSession): Boolean = mutex.withLock {
        monitorAlarmPort.cancelRelapse()
        monitorAlarmPort.cancelMonitorEnd()
        monitorAlarmPort.cancelCaptureLostCheck()
        monitorStateStore.setOffSinceMillis(0L)
        onStopCapture()
        val interrupted = sessionRepository.apply(SessionEvent.BootInterrupted)
        if (interrupted !is SessionReduction.Ok) return@withLock false
        val fired = sessionRepository.apply(SessionEvent.Fire(alarmId = session.alarmId, now = clockMillis()))
        if (fired is SessionReduction.Ok) {
            logInfo(LOG_SCREEN_OFF_LIMIT)
            startRingingService(session.alarmId)
            return@withLock true
        }
        false
    }

    suspend fun handleBootMonitorComplete(): Boolean {
        var finishedSession: AlarmSession? = null
        val completed = mutex.withLock {
            val session = sessionRepository.refresh()
            if (session.state != SessionState.MONITORING) return@withLock false
            val ok = completeMonitorUnlocked(session)
            if (ok) finishedSession = session
            ok
        }
        if (completed) {
            onRelapseOrEndHook()
            finishedSession?.let { onMonitorCompletedHook(it) }
        }
        return completed
    }

    private suspend fun triggerCaptureLostUnlocked(session: AlarmSession, nowMillis: Long): Boolean {
        if (session.monitorEndsAt > 0L) {
            monitorStateStore.saveMonitorEndsAt(session.monitorEndsAt)
        }
        monitorStateStore.saveStandSession(
            modeName = MonitorMode.STAND.name,
            lastFrameAtMillis = 0L,
            capturePaused = false,
        )
        monitorStateStore.setOffSinceMillis(0L)
        monitorAlarmPort.cancelCaptureLostCheck()
        monitorAlarmPort.cancelRelapse()
        monitorAlarmPort.cancelMonitorEnd()
        onStopCapture()
        val reduction = sessionRepository.apply(SessionEvent.Relapse(nowMillis))
        if (reduction is SessionReduction.Ok) {
            logError(LOG_CAPTURE_LOST)
            startRingingService(session.alarmId)
            return true
        }
        return false
    }

    private suspend fun triggerRelapseUnlocked(session: AlarmSession, nowMillis: Long): Boolean {
        if (session.monitorEndsAt > 0L) {
            monitorStateStore.saveMonitorEndsAt(session.monitorEndsAt)
        }
        monitorStateStore.saveStandSession(modeName = session.monitorMode.name)
        monitorStateStore.setOffSinceMillis(0L)
        monitorAlarmPort.cancelCaptureLostCheck()
        monitorAlarmPort.cancelRelapse()
        monitorAlarmPort.cancelMonitorEnd()
        if (session.monitorMode == MonitorMode.STAND) {
            onStopCapture()
        }
        val reduction = sessionRepository.apply(SessionEvent.Relapse(nowMillis))
        if (reduction is SessionReduction.Ok) {
            logInfo(LOG_SCREEN_OFF_LIMIT)
            startRingingService(session.alarmId)
            return true
        }
        return false
    }

    private suspend fun completeMonitorUnlocked(session: AlarmSession): Boolean {
        monitorAlarmPort.cancelCaptureLostCheck()
        monitorAlarmPort.cancelRelapse()
        monitorAlarmPort.cancelMonitorEnd()
        monitorStateStore.clearActiveMonitorState()
        logInfo(LOG_MONITOR_DONE)
        return sessionRepository.apply(SessionEvent.MonitorDone) is SessionReduction.Ok
    }
}
