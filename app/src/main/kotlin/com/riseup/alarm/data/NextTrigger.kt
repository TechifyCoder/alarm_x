package com.riseup.alarm.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private const val ALL_WEEKDAYS_MASK = 0x7F

/**
 * Computes the earliest trigger instant (epoch millis UTC) strictly after [nowMillis]
 * at [hour]:[minute] in [zoneId].
 *
 * [repeatDaysMask] uses bit0 = Monday ... bit6 = Sunday; 0 means one-time.
 * DST spring-forward gaps shift forward via java.time resolution.
 * DST fall-back overlaps resolve to the earlier offset.
 */
fun computeNextTrigger(
    hour: Int,
    minute: Int,
    repeatDaysMask: Int,
    nowMillis: Long,
    zoneId: ZoneId,
): Long {
    require(hour in 0..23) { "Hour must be in 0..23" }
    require(minute in 0..59) { "Minute must be in 0..59" }
    require(repeatDaysMask in 0..ALL_WEEKDAYS_MASK) { "repeatDaysMask must be in 0..127" }

    val nowInstant = Instant.ofEpochMilli(nowMillis)
    val nowLocalDate = nowInstant.atZone(zoneId).toLocalDate()
    val alarmTime = LocalTime.of(hour, minute)

    fun triggerInstantOn(date: LocalDate): Instant =
        LocalDateTime.of(date, alarmTime)
            .atZone(zoneId)
            .toInstant()

    if (repeatDaysMask == 0) {
        val todayTrigger = triggerInstantOn(nowLocalDate)
        return if (todayTrigger.isAfter(nowInstant)) {
            todayTrigger.toEpochMilli()
        } else {
            triggerInstantOn(nowLocalDate.plusDays(1)).toEpochMilli()
        }
    }

    for (dayOffset in 0..7) {
        val candidateDate = nowLocalDate.plusDays(dayOffset.toLong())
        val dayBit = 1 shl (candidateDate.dayOfWeek.value - 1)
        if ((repeatDaysMask and dayBit) != 0) {
            val candidateInstant = triggerInstantOn(candidateDate)
            if (candidateInstant.isAfter(nowInstant)) {
                return candidateInstant.toEpochMilli()
            }
        }
    }

    error("Unreachable: non-zero repeatDaysMask always matches within 7 days")
}
