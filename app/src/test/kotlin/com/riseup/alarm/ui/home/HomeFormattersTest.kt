package com.riseup.alarm.ui.home

import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.engine.NoOpAlarmScheduler
import com.riseup.alarm.engine.SCHEDULER_NOOP_MESSAGE
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class HomeFormattersTest {

    @Test
    fun formatCountdown_boundaries() {
        assertEquals("less than 1 min", formatCountdown(0L))
        assertEquals("less than 1 min", formatCountdown(59_000L))
        assertEquals("1 min", formatCountdown(60_000L))
        assertEquals("59 min", formatCountdown((59 * 60 + 59) * 1000L))
        assertEquals("1 h 00 min", formatCountdown(60 * 60 * 1000L))
        assertEquals("23 h 59 min", formatCountdown((23 * 3600 + 59 * 60) * 1000L))
        assertEquals("1 d 0 h", formatCountdown(24 * 3600 * 1000L))
        assertEquals("1 d 2 h", formatCountdown((26 * 3600 + 15 * 60) * 1000L))
    }

    @Test
    fun duplicateAlarm_labelBoundariesAndDisabledCopy() {
        val missions = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 2)))
        val shortAlarm = Alarm(
            id = 7L,
            hour = 6,
            minute = 30,
            repeatDaysMask = 0b0111111,
            label = "Morning",
            enabled = true,
            missionsJson = missions,
            createdAt = 100L,
        )
        val shortCopy = buildDuplicateAlarm(shortAlarm, nowMillis = 500L)
        assertEquals(0L, shortCopy.id)
        assertFalse(shortCopy.enabled)
        assertEquals("Morning copy", shortCopy.label)
        assertEquals(500L, shortCopy.createdAt)

        val fortyCharLabel = "a".repeat(40)
        val maxAlarm = shortAlarm.copy(label = fortyCharLabel)
        val maxCopy = buildDuplicateAlarm(maxAlarm, nowMillis = 600L)
        assertEquals(40, maxCopy.label.length)
        assertEquals(fortyCharLabel, maxCopy.label)
        assertFalse(maxCopy.enabled)
    }

    @Test
    fun findNextAlarm_ignoresDisabledAndPicksEarliest() {
        val utc = ZoneId.of("UTC")
        val now = Instant.parse("2026-12-16T05:00:00Z").toEpochMilli()
        val missions = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1)))
        val disabledEarlier = Alarm(
            id = 1L,
            hour = 5,
            minute = 15,
            label = "Off",
            enabled = false,
            missionsJson = missions,
            createdAt = 1L,
        )
        val later = Alarm(
            id = 2L,
            hour = 7,
            minute = 0,
            label = "Later",
            enabled = true,
            missionsJson = missions,
            createdAt = 2L,
        )
        val sooner = Alarm(
            id = 3L,
            hour = 6,
            minute = 0,
            label = "Sooner",
            enabled = true,
            missionsJson = missions,
            createdAt = 3L,
        )

        assertNull(findNextAlarm(listOf(disabledEarlier), now, utc))
        val summary = findNextAlarm(listOf(disabledEarlier, later, sooner), now, utc)
        assertEquals(3L, summary?.alarm?.id)
        assertEquals(Instant.parse("2026-12-16T06:00:00Z").toEpochMilli(), summary?.triggerMillis)
    }

    @Test
    fun noOpScheduler_logsExpectedMessage() {
        val logs = mutableListOf<String>()
        val scheduler = NoOpAlarmScheduler(logger = logs::add)
        scheduler.scheduleAll()
        scheduler.schedule(1L)
        scheduler.cancel(1L)
        assertEquals(
            listOf(SCHEDULER_NOOP_MESSAGE, SCHEDULER_NOOP_MESSAGE, SCHEDULER_NOOP_MESSAGE),
            logs,
        )
    }
}
