package com.riseup.alarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmValidationAndCodecTest {

    private fun alarmWith(
        hour: Int = 7,
        minute: Int = 0,
        label: String = "Morning",
        missions: List<MissionConfig> = listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)),
        prepMinutes: Int = 10,
        missionsJson: String = encodeMissions(missions),
    ): Alarm = Alarm(
        id = 1L,
        hour = hour,
        minute = minute,
        repeatDaysMask = 0b0011111,
        label = label,
        enabled = true,
        missionsJson = missionsJson,
        prepMinutes = prepMinutes,
        awakeMonitorEnabled = true,
        ringtoneUri = null,
        rampVolume = true,
        vibrate = true,
        createdAt = 1797413400000L,
    )

    @Test
    fun missionsCount_boundaries_0_1_3_4() {
        assertEquals(AlarmValidationError.E_NO_MISSION, validateAlarm(alarmWith(missions = emptyList())))
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Squats(10)))))
        assertNull(
            validateAlarm(
                alarmWith(
                    missions = listOf(
                        MissionConfig.Maths(MathsDifficulty.EASY, 1),
                        MissionConfig.Squats(5),
                        MissionConfig.Running(RunningMode.STRAIGHT, 25, 80),
                    ),
                ),
            ),
        )
        assertEquals(
            AlarmValidationError.E_TOO_MANY_MISSIONS,
            validateAlarm(
                alarmWith(
                    missions = listOf(
                        MissionConfig.Maths(MathsDifficulty.EASY, 1),
                        MissionConfig.Squats(5),
                        MissionConfig.Squats(10),
                        MissionConfig.Running(RunningMode.SPOT, 50, 150),
                    ),
                ),
            ),
        )
    }

    @Test
    fun labelLength_boundaries_40_41() {
        assertNull(validateAlarm(alarmWith(label = "a".repeat(40))))
        assertEquals(
            AlarmValidationError.E_LABEL_TOO_LONG,
            validateAlarm(alarmWith(label = "a".repeat(41))),
        )
    }

    @Test
    fun prepMinutes_boundaries_0_20_21() {
        assertNull(validateAlarm(alarmWith(prepMinutes = 0)))
        assertNull(validateAlarm(alarmWith(prepMinutes = 20)))
        assertEquals(AlarmValidationError.E_PREP_RANGE, validateAlarm(alarmWith(prepMinutes = 21)))
        assertEquals(AlarmValidationError.E_PREP_RANGE, validateAlarm(alarmWith(prepMinutes = -1)))
    }

    @Test
    fun timeRange_boundaries() {
        assertEquals(AlarmValidationError.E_TIME_RANGE, validateAlarm(alarmWith(hour = -1)))
        assertEquals(AlarmValidationError.E_TIME_RANGE, validateAlarm(alarmWith(hour = 24)))
        assertEquals(AlarmValidationError.E_TIME_RANGE, validateAlarm(alarmWith(minute = -1)))
        assertEquals(AlarmValidationError.E_TIME_RANGE, validateAlarm(alarmWith(minute = 60)))
    }

    @Test
    fun mathsCount_boundaries_0_1_10_11() {
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Maths(MathsDifficulty.EASY, 0)))),
        )
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1)))))
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Maths(MathsDifficulty.EXTREME, 10)))))
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Maths(MathsDifficulty.HARD, 11)))),
        )
    }

    @Test
    fun squatsReps_boundaries_4_5_30_31() {
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Squats(4)))),
        )
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Squats(5)))))
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Squats(30)))))
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Squats(31)))),
        )
    }

    @Test
    fun runningParams_validateAllowedSets() {
        assertNull(validateAlarm(alarmWith(missions = listOf(MissionConfig.Running(RunningMode.STRAIGHT, 200, 300)))))
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Running(RunningMode.SPOT, 75, 80)))),
        )
        assertEquals(
            AlarmValidationError.E_MISSION_PARAM,
            validateAlarm(alarmWith(missions = listOf(MissionConfig.Running(RunningMode.SPOT, 50, 100)))),
        )
    }

    @Test
    fun missionCodec_roundtrip_andSampleOutput() {
        val missions = listOf(
            MissionConfig.Maths(MathsDifficulty.MEDIUM, 3),
            MissionConfig.Squats(15),
            MissionConfig.Running(RunningMode.SPOT, 50, 150),
        )
        val encoded = encodeMissions(missions)
        val decoded = decodeMissions(encoded)
        assertEquals(missions, decoded)
        println("SAMPLE_MISSIONS_JSON=$encoded")
    }

    @Test
    fun corruptMissionsJson_returnsEmptyAndLogsCode() {
        val loggedCodes = mutableListOf<String>()
        assertTrue(decodeMissions("{not valid json", loggedCodes::add).isEmpty())
        assertTrue(decodeMissions("", loggedCodes::add).isEmpty())
        assertTrue(decodeMissions("""[{"type":"unknown"}]""", loggedCodes::add).isEmpty())
        assertEquals(
            listOf(ERROR_MISSIONS_DECODE, ERROR_MISSIONS_DECODE, ERROR_MISSIONS_DECODE),
            loggedCodes,
        )
    }
}
