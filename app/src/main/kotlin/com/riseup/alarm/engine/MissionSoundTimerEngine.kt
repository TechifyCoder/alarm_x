package com.riseup.alarm.engine

/**
 * Coordinates the mission sound-pause countdown, timeout sound return, re-pausing on the next
 * action, backup exact-alarm scheduling, and throttled touch persistence.
 *
 * All time checks use absolute UTC epoch millis so the state survives screen lock and process kill.
 */
class MissionSoundTimerEngine(
    val timeoutSec: Int,
    private val onMuteChange: (Boolean) -> Unit,
    private val onVibrateTimeout: () -> Unit,
    private val onScheduleBackupAlarm: (Long) -> Unit,
    private val onCancelBackupAlarm: () -> Unit,
    private val onPersistTouch: (Long) -> Unit,
    private val onUpdateUi: (deadlineMs: Long, durationMs: Long, muted: Boolean, timedOut: Boolean) -> Unit,
    private val onLog: (level: String, message: String) -> Unit,
) {
    private val durationMs: Long = timeoutSec.toLong() * 1_000L

    @Volatile
    var currentMuted: Boolean = false
        private set

    @Volatile
    var currentDeadlineMs: Long = 0L
        private set

    private var lastPersistedTouchMs: Long = 0L
    private var lastScheduledAlarmDeadlineMs: Long = 0L

    @Synchronized
    fun startOnMissionEnter(
        nowMs: Long,
        persistedLastProgressAt: Long,
        lastTouchMillis: Long,
    ) {
        val base = maxOf(persistedLastProgressAt, lastTouchMillis).takeIf { it > 0L } ?: nowMs
        val deadline = computeMissionDeadlineMs(base, 0L, timeoutSec)
        currentDeadlineMs = deadline
        currentMuted = true
        lastPersistedTouchMs = maxOf(persistedLastProgressAt, nowMs)
        onMuteChange(true)
        onUpdateUi(deadline, durationMs, true, false)
        lastScheduledAlarmDeadlineMs = deadline
        onScheduleBackupAlarm(deadline)
    }

    /**
     * Computes `muted = (now <= deadline)` when the service starts or restarts in `MISSION`.
     */
    @Synchronized
    fun restoreOnServiceStart(
        nowMs: Long,
        persistedLastProgressAt: Long,
        lastTouchMillis: Long,
    ): Boolean {
        val base = maxOf(persistedLastProgressAt, lastTouchMillis).takeIf { it > 0L } ?: nowMs
        val deadline = computeMissionDeadlineMs(base, 0L, timeoutSec)
        val shouldMute = isWithinMissionPauseWindow(nowMs, deadline)
        currentDeadlineMs = deadline
        currentMuted = shouldMute
        lastPersistedTouchMs = persistedLastProgressAt
        onUpdateUi(deadline, durationMs, shouldMute, !shouldMute)
        if (shouldMute) {
            lastScheduledAlarmDeadlineMs = deadline
            onScheduleBackupAlarm(deadline)
        } else {
            lastScheduledAlarmDeadlineMs = 0L
            onCancelBackupAlarm()
        }
        return shouldMute
    }

    @Synchronized
    fun onTouch(
        touchNowMs: Long,
        persistedLastProgressAt: Long,
    ) {
        val base = maxOf(persistedLastProgressAt, touchNowMs)
        val newDeadline = computeMissionDeadlineMs(base, 0L, timeoutSec)
        val wasUnmuted = !currentMuted
        currentDeadlineMs = newDeadline
        if (wasUnmuted) {
            currentMuted = true
            onMuteChange(true)
            onLog("I", LOG_SOUND_PAUSED_AGAIN)
        }
        onUpdateUi(newDeadline, durationMs, true, false)
        if (newDeadline > 0L && newDeadline != lastScheduledAlarmDeadlineMs) {
            lastScheduledAlarmDeadlineMs = newDeadline
            onScheduleBackupAlarm(newDeadline)
        }
        if ((touchNowMs - lastPersistedTouchMs) >= TOUCH_PERSIST_INTERVAL_MS) {
            lastPersistedTouchMs = touchNowMs
            onPersistTouch(touchNowMs)
        }
    }

    @Synchronized
    fun onPersistedProgressSeen(missionLastProgressAt: Long) {
        if (missionLastProgressAt <= 0L) return
        if (missionLastProgressAt > lastPersistedTouchMs) {
            lastPersistedTouchMs = missionLastProgressAt
        }
        val candidateDeadline = computeMissionDeadlineMs(missionLastProgressAt, 0L, timeoutSec)
        if (currentMuted && candidateDeadline > currentDeadlineMs) {
            currentDeadlineMs = candidateDeadline
            onUpdateUi(currentDeadlineMs, durationMs, true, false)
            if (currentDeadlineMs != lastScheduledAlarmDeadlineMs) {
                lastScheduledAlarmDeadlineMs = currentDeadlineMs
                onScheduleBackupAlarm(currentDeadlineMs)
            }
        }
    }

    /**
     * Evaluates the current deadline against [nowMs]. Returns `true` if a timeout just fired.
     */
    @Synchronized
    fun evaluateTick(
        nowMs: Long,
        persistedLastProgressAt: Long,
        lastTouchMillis: Long,
    ): Boolean {
        val base = maxOf(persistedLastProgressAt, lastTouchMillis).takeIf { it > 0L } ?: nowMs
        val computedDeadline = computeMissionDeadlineMs(base, 0L, timeoutSec)
        if (currentMuted && computedDeadline > currentDeadlineMs) {
            currentDeadlineMs = computedDeadline
        }

        if (currentMuted && isMissionTimedOut(nowMs, currentDeadlineMs)) {
            currentMuted = false
            lastScheduledAlarmDeadlineMs = 0L
            onMuteChange(false)
            onVibrateTimeout()
            onUpdateUi(currentDeadlineMs, durationMs, false, true)
            onLog("W", LOG_MISSION_TIMEOUT_SOUND)
            return true
        }

        if (currentMuted) {
            onUpdateUi(currentDeadlineMs, durationMs, true, false)
            if (currentDeadlineMs > 0L && currentDeadlineMs != lastScheduledAlarmDeadlineMs) {
                lastScheduledAlarmDeadlineMs = currentDeadlineMs
                onScheduleBackupAlarm(currentDeadlineMs)
            }
        }
        return false
    }
}
