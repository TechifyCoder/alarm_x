package com.riseup.alarm.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class NextTriggerTest {

    private val utc = ZoneId.of("UTC")
    private val ny = ZoneId.of("America/New_York")
    private val kolkata = ZoneId.of("Asia/Kolkata")

    private val mondayBit = 1 shl 0
    private val wednesdayBit = 1 shl 2
    private val allDaysMask = 0x7F

    private fun millisOf(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun oneTime_nowEqualsAlarmTime_advancesToTomorrow() {
        val now = millisOf(2026, 12, 16, 7, 30, utc)
        val expected = millisOf(2026, 12, 17, 7, 30, utc)
        assertEquals(expected, computeNextTrigger(7, 30, 0, now, utc))
    }

    @Test
    fun repeating_nowEqualsAlarmTime_advancesToNextMatchingDay() {
        // 2026-12-16 is Wednesday.
        val now = millisOf(2026, 12, 16, 7, 30, utc)
        val expected = millisOf(2026, 12, 17, 7, 30, utc)
        assertEquals(expected, computeNextTrigger(7, 30, allDaysMask, now, utc))
    }

    @Test
    fun oneTime_nowOneMsBeforeAlarmTime_triggersToday() {
        val target = millisOf(2026, 12, 16, 7, 30, utc)
        assertEquals(target, computeNextTrigger(7, 30, 0, target - 1L, utc))
    }

    @Test
    fun repeating_nowOneMsBeforeAlarmTime_triggersToday() {
        val target = millisOf(2026, 12, 16, 7, 30, utc)
        assertEquals(target, computeNextTrigger(7, 30, allDaysMask, target - 1L, utc))
    }

    @Test
    fun monWedMask_onTuesday_triggersWednesday() {
        // 2026-12-15 is Tuesday.
        val now = millisOf(2026, 12, 15, 6, 0, utc)
        val expected = millisOf(2026, 12, 16, 7, 0, utc)
        assertEquals(expected, computeNextTrigger(7, 0, mondayBit or wednesdayBit, now, utc))
    }

    @Test
    fun monWedMask_onWednesdayAfterTime_triggersNextMonday() {
        // 2026-12-16 is Wednesday; next Monday is 2026-12-21.
        val now = millisOf(2026, 12, 16, 7, 1, utc)
        val expected = millisOf(2026, 12, 21, 7, 0, utc)
        assertEquals(expected, computeNextTrigger(7, 0, mondayBit or wednesdayBit, now, utc))
    }

    @Test
    fun everyDayMask_atMidnight0000_triggersNextDayMidnight() {
        val now = millisOf(2026, 12, 16, 0, 0, utc)
        val expected = millisOf(2026, 12, 17, 0, 0, utc)
        assertEquals(expected, computeNextTrigger(0, 0, allDaysMask, now, utc))
    }

    @Test
    fun everyDayMask_at2359_triggersNextDay2359() {
        val now = millisOf(2026, 12, 16, 23, 59, utc)
        val expected = millisOf(2026, 12, 17, 23, 59, utc)
        assertEquals(expected, computeNextTrigger(23, 59, allDaysMask, now, utc))
    }

    @Test
    fun sundayToMondayWrap_triggersMonday() {
        // 2026-12-20 is Sunday; 2026-12-21 is Monday.
        val now = millisOf(2026, 12, 20, 9, 0, utc)
        val expected = millisOf(2026, 12, 21, 8, 0, utc)
        assertEquals(expected, computeNextTrigger(8, 0, mondayBit, now, utc))
    }

    @Test
    fun monthAndYearEnd_2026_12_31_2359_rollsTo2027_01_01() {
        val now = millisOf(2026, 12, 31, 23, 59, utc)
        val expected = millisOf(2027, 1, 1, 23, 59, utc)
        assertEquals(expected, computeNextTrigger(23, 59, allDaysMask, now, utc))
    }

    @Test
    fun leapDay_2028_02_29_handlesBeforeAndAfter() {
        val feb28Late = millisOf(2028, 2, 28, 10, 0, utc)
        val feb29Alarm = millisOf(2028, 2, 29, 7, 0, utc)
        assertEquals(feb29Alarm, computeNextTrigger(7, 0, 0, feb28Late, utc))

        val feb29After = millisOf(2028, 2, 29, 7, 0, utc)
        val mar01Alarm = millisOf(2028, 3, 1, 7, 0, utc)
        assertEquals(mar01Alarm, computeNextTrigger(7, 0, 0, feb29After, utc))
    }

    @Test
    fun newYork_springForwardGap_2027_03_14_0230_shiftsForward() {
        val now = millisOf(2027, 3, 14, 1, 0, ny)
        val result = computeNextTrigger(2, 30, 0, now, ny)
        val zoned = Instant.ofEpochMilli(result).atZone(ny)
        assertEquals(2027, zoned.year)
        assertEquals(3, zoned.monthValue)
        assertEquals(14, zoned.dayOfMonth)
        assertEquals(3, zoned.hour)
        assertEquals(30, zoned.minute)
        assertEquals(-4 * 3600, zoned.offset.totalSeconds)
    }

    @Test
    fun newYork_fallBackOverlap_2026_11_01_0130_usesEarlierOffset() {
        val nowBeforeOverlap = Instant.parse("2026-11-01T05:00:00Z").toEpochMilli() // 01:00 EDT (-04:00)
        val result = computeNextTrigger(1, 30, 0, nowBeforeOverlap, ny)
        val zoned = Instant.ofEpochMilli(result).atZone(ny)
        // Earlier occurrence is 01:30 EDT (-04:00) = 05:30Z, not 01:30 EST (-05:00) = 06:30Z.
        assertEquals(Instant.parse("2026-11-01T05:30:00Z").toEpochMilli(), result)
        assertEquals(-4 * 3600, zoned.offset.totalSeconds)

        // If now is during the second 01:30 EST (-05:00), earlier offset already passed so advance to next day.
        val nowSecondOccurrence = Instant.parse("2026-11-01T06:30:00Z").toEpochMilli()
        val nextDayResult = computeNextTrigger(1, 30, 0, nowSecondOccurrence, ny)
        val nextZoned = Instant.ofEpochMilli(nextDayResult).atZone(ny)
        assertEquals(2, nextZoned.dayOfMonth)
        assertEquals(1, nextZoned.hour)
        assertEquals(30, nextZoned.minute)
        assertEquals(-5 * 3600, nextZoned.offset.totalSeconds)
    }

    @Test
    fun asiaKolkata_halfHourOffset_computesExactUtcMillis() {
        // 2026-12-16 05:00 IST (+05:30) = 2026-12-15T23:30:00Z
        val now = Instant.parse("2026-12-15T23:30:00Z").toEpochMilli()
        // 2026-12-16 06:15 IST (+05:30) = 2026-12-16T00:45:00Z
        val expected = Instant.parse("2026-12-16T00:45:00Z").toEpochMilli()
        assertEquals(expected, computeNextTrigger(6, 15, 0, now, kolkata))
    }
}
