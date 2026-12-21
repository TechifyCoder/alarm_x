package com.riseup.alarm.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val ERROR_ALARM_LOCKED = "E_ALARM_LOCKED"
const val ERROR_ALARM_LOCKED_MESSAGE = "This alarm is locked until it rings."

private val LOCK_TIME_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val LOCK_TIME_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

class AlarmLockedException(
    val triggerMillis: Long,
    message: String = ERROR_ALARM_LOCKED_MESSAGE,
) : IllegalStateException(message)

/**
 * Debug-only in-memory toggle allowing testers to bypass pre-ring lock enforcement.
 * Only exposed in the `src/debug` Developer menu; remains `false` in release builds.
 */
object PreRingLockDebugOverride {
    private val _ignoreLockFlow = MutableStateFlow(false)
    val ignoreLockFlow: StateFlow<Boolean> = _ignoreLockFlow.asStateFlow()

    val ignoreLock: Boolean
        get() = _ignoreLockFlow.value

    fun setIgnoreLock(enabled: Boolean) {
        _ignoreLockFlow.value = enabled
    }
}

/**
 * Returns `true` when [alarm] is enabled, has `preRingLockMin > 0`, and [nowMillis]
 * falls within `[trigger - preRingLockMin * 60_000, trigger)` in [zoneId].
 */
fun isAlarmLocked(
    alarm: Alarm,
    nowMillis: Long,
    zoneId: ZoneId,
): Boolean = lockedUntil(alarm, nowMillis, zoneId) != null

/**
 * Returns the upcoming trigger epoch millis when [alarm] is inside its pre-ring lock
 * window, or `null` otherwise.
 */
fun lockedUntil(
    alarm: Alarm,
    nowMillis: Long,
    zoneId: ZoneId,
): Long? {
    if (!alarm.enabled || alarm.preRingLockMin <= 0) return null
    if (alarm.hour !in 0..23 || alarm.minute !in 0..59 || alarm.repeatDaysMask !in 0..0x7F) {
        return null
    }
    val trigger = computeNextTrigger(
        hour = alarm.hour,
        minute = alarm.minute,
        repeatDaysMask = alarm.repeatDaysMask,
        nowMillis = nowMillis,
        zoneId = zoneId,
    )
    val lockStart = trigger - alarm.preRingLockMin.toLong() * 60_000L
    return if (nowMillis >= lockStart && nowMillis < trigger) trigger else null
}

fun formatLockUntilTime(
    triggerMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
    is24Hour: Boolean = false,
): String {
    val formatter = if (is24Hour) LOCK_TIME_24H else LOCK_TIME_12H
    return Instant.ofEpochMilli(triggerMillis).atZone(zoneId).format(formatter)
}
