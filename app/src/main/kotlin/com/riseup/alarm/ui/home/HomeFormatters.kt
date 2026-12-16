package com.riseup.alarm.ui.home

import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MAX_ALARM_LABEL_LENGTH
import com.riseup.alarm.data.computeNextTrigger
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MS_PER_MINUTE = 60_000L
private const val MS_PER_HOUR = 3_600_000L
private const val MS_PER_DAY = 86_400_000L
private const val DUPLICATE_SUFFIX = " copy"

sealed interface CountdownFormat {
    data object LessThanOneMinute : CountdownFormat
    data class Minutes(val minutes: Long) : CountdownFormat
    data class HoursMinutes(val hours: Long, val minutes: Long) : CountdownFormat
    data class DaysHours(val days: Long, val hours: Long) : CountdownFormat
}

fun classifyCountdown(ms: Long): CountdownFormat {
    val safeMs = ms.coerceAtLeast(0L)
    return when {
        safeMs < MS_PER_MINUTE -> CountdownFormat.LessThanOneMinute
        safeMs < MS_PER_HOUR -> CountdownFormat.Minutes(safeMs / MS_PER_MINUTE)
        safeMs < MS_PER_DAY -> CountdownFormat.HoursMinutes(
            hours = safeMs / MS_PER_HOUR,
            minutes = (safeMs % MS_PER_HOUR) / MS_PER_MINUTE,
        )
        else -> CountdownFormat.DaysHours(
            days = safeMs / MS_PER_DAY,
            hours = (safeMs % MS_PER_DAY) / MS_PER_HOUR,
        )
    }
}

fun formatCountdown(ms: Long): String = when (val parts = classifyCountdown(ms)) {
    CountdownFormat.LessThanOneMinute -> "less than 1 min"
    is CountdownFormat.Minutes -> "${parts.minutes} min"
    is CountdownFormat.HoursMinutes -> String.format(Locale.US, "%d h %02d min", parts.hours, parts.minutes)
    is CountdownFormat.DaysHours -> "${parts.days} d ${parts.hours} h"
}

fun duplicateLabel(label: String): String =
    "$label$DUPLICATE_SUFFIX".take(MAX_ALARM_LABEL_LENGTH)

fun buildDuplicateAlarm(original: Alarm, nowMillis: Long): Alarm =
    original.copy(
        id = 0L,
        label = duplicateLabel(original.label),
        enabled = false,
        createdAt = nowMillis,
    )

data class NextAlarmSummary(
    val alarm: Alarm,
    val triggerMillis: Long,
)

fun findNextAlarm(
    alarms: List<Alarm>,
    nowMillis: Long,
    zoneId: ZoneId,
): NextAlarmSummary? {
    var best: NextAlarmSummary? = null
    for (alarm in alarms) {
        if (!alarm.enabled) continue
        if (alarm.hour !in 0..23 || alarm.minute !in 0..59) continue
        if (alarm.repeatDaysMask !in 0..0x7F) continue
        val triggerMillis = computeNextTrigger(
            hour = alarm.hour,
            minute = alarm.minute,
            repeatDaysMask = alarm.repeatDaysMask,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )
        if (best == null || triggerMillis < best.triggerMillis) {
            best = NextAlarmSummary(alarm = alarm, triggerMillis = triggerMillis)
        }
    }
    return best
}

private val FORMAT_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
private val FORMAT_12H: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

fun formatAlarmTime(hour: Int, minute: Int, is24Hour: Boolean): String {
    val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    return if (is24Hour) time.format(FORMAT_24H) else time.format(FORMAT_12H)
}
