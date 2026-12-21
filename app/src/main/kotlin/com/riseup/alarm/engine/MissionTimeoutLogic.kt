package com.riseup.alarm.engine

import com.riseup.alarm.data.MISSION_TIMEOUT_SEC_RANGE
import com.riseup.alarm.session.RingReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val DEFAULT_MISSION_TIMEOUT_SEC = 40
const val MISSION_TIMEOUT_VIBRATE_MS = 600L
const val MISSION_TIMEOUT_DANGER_THRESHOLD_MS = 10_000L
const val MISSION_TIMEOUT_CHECK_INTERVAL_MS = 1_000L
const val MISSION_TIMEOUT_REQUEST_CODE = 2003
const val LOG_MISSION_TIMEOUT = "MISSION_TIMEOUT"
const val EXTRA_MISSION_TIMEOUT_DEADLINE = "mission_timeout_deadline"

/**
 * In-memory clock updated on every keypad tap, accepted squat rep, accepted step,
 * and confirmed answer while a mission is running.
 */
object MissionActivityClock {
    @Volatile
    var lastTouchMillis: Long = 0L
        private set

    fun touch(nowMillis: Long = System.currentTimeMillis()) {
        if (nowMillis > lastTouchMillis) {
            lastTouchMillis = nowMillis
        }
    }

    fun reset() {
        lastTouchMillis = 0L
    }
}

/**
 * Lightweight in-memory state shared from [AlarmRingingService] to [MissionHostScreen]
 * for the mission countdown bar, mute status copy, and one-shot timeout message.
 */
object MissionUiBus {
    private val _deadlineMs = MutableStateFlow(0L)
    val deadlineMs: StateFlow<Long> = _deadlineMs.asStateFlow()

    private val _timeoutDurationMs = MutableStateFlow(DEFAULT_MISSION_TIMEOUT_SEC * 1_000L)
    val timeoutDurationMs: StateFlow<Long> = _timeoutDurationMs.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _muteLimitExhausted = MutableStateFlow(false)
    val muteLimitExhausted: StateFlow<Boolean> = _muteLimitExhausted.asStateFlow()

    private val _timeoutMessageVisible = MutableStateFlow(false)
    val timeoutMessageVisible: StateFlow<Boolean> = _timeoutMessageVisible.asStateFlow()

    private val _timeoutGeneration = MutableStateFlow(0)
    val timeoutGeneration: StateFlow<Int> = _timeoutGeneration.asStateFlow()

    fun updateTimer(deadlineMs: Long, durationMs: Long) {
        _deadlineMs.value = deadlineMs
        _timeoutDurationMs.value = durationMs.coerceAtLeast(1_000L)
    }

    fun updateMuteStatus(muted: Boolean, limitExhausted: Boolean) {
        _isMuted.value = muted
        _muteLimitExhausted.value = limitExhausted
    }

    fun postTimeout() {
        _timeoutMessageVisible.value = true
        _timeoutGeneration.value += 1
    }

    fun clearTimeoutMessage() {
        _timeoutMessageVisible.value = false
    }

    fun reset() {
        _deadlineMs.value = 0L
        _timeoutDurationMs.value = DEFAULT_MISSION_TIMEOUT_SEC * 1_000L
        _isMuted.value = false
        _muteLimitExhausted.value = false
        _timeoutMessageVisible.value = false
    }
}

/**
 * Relapse and future wake-check missions always use 40 s.
 * Normal alarms use [alarmTimeoutSec] clamped to `20..120`.
 */
fun effectiveMissionTimeoutSec(alarmTimeoutSec: Int, ringReason: RingReason): Int = when (ringReason) {
    RingReason.ALARM -> alarmTimeoutSec.coerceIn(MISSION_TIMEOUT_SEC_RANGE)
    RingReason.RELAPSE,
    RingReason.WAKE_CHECK,
    -> DEFAULT_MISSION_TIMEOUT_SEC
}

fun computeMissionDeadlineMs(
    missionLastProgressAt: Long,
    lastTouchMillis: Long,
    missionTimeoutSec: Int,
): Long {
    val base = maxOf(missionLastProgressAt, lastTouchMillis)
    if (base <= 0L) return 0L
    return base + missionTimeoutSec.coerceIn(MISSION_TIMEOUT_SEC_RANGE).toLong() * 1_000L
}

fun isMissionTimedOut(nowMs: Long, deadlineMs: Long): Boolean =
    deadlineMs > 0L && nowMs >= deadlineMs

fun shouldMuteOnMissionStart(
    muteDuringMission: Boolean,
    maxMuteCount: Int,
    currentMuteCount: Int,
): Boolean = muteDuringMission && (maxMuteCount == 0 || currentMuteCount < maxMuteCount)

fun isMuteLimitExhausted(
    muteDuringMission: Boolean,
    maxMuteCount: Int,
    currentMuteCount: Int,
): Boolean = muteDuringMission && maxMuteCount > 0 && currentMuteCount >= maxMuteCount
