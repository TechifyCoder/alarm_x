package com.riseup.alarm.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmAudioLogicTest {

    @Test
    fun sourceFallback_triesAllSourcesInOrderUntilBeep() {
        val attempts = mutableListOf<AudioSourceType>()
        val infos = mutableListOf<String>()
        val warns = mutableListOf<String>()

        val result = selectFirstPlayableSource(
            candidates = listOf(
                AudioSourceType.ALARM_URI to {
                    attempts.add(AudioSourceType.ALARM_URI)
                    error("bad uri")
                },
                AudioSourceType.DEFAULT_ALARM to {
                    attempts.add(AudioSourceType.DEFAULT_ALARM)
                    null
                },
                AudioSourceType.DEFAULT_RINGTONE to {
                    attempts.add(AudioSourceType.DEFAULT_RINGTONE)
                    error("missing ringtone")
                },
                AudioSourceType.GENERATED_BEEP to {
                    attempts.add(AudioSourceType.GENERATED_BEEP)
                    "beep-track"
                },
            ),
            logInfo = infos::add,
            logWarn = warns::add,
        )

        assertNotNull(result)
        assertEquals(AudioSourceType.GENERATED_BEEP, result!!.first)
        assertEquals("beep-track", result.second)
        assertEquals(
            listOf(
                AudioSourceType.ALARM_URI,
                AudioSourceType.DEFAULT_ALARM,
                AudioSourceType.DEFAULT_RINGTONE,
                AudioSourceType.GENERATED_BEEP,
            ),
            attempts,
        )
        assertEquals(listOf("audio source=generated_beep"), infos)
        assertEquals(2, warns.size)
    }

    @Test
    fun sourceFallback_stopsAtFirstPlayableSource() {
        val attempts = mutableListOf<AudioSourceType>()
        val infos = mutableListOf<String>()

        val result = selectFirstPlayableSource(
            candidates = listOf(
                AudioSourceType.ALARM_URI to {
                    attempts.add(AudioSourceType.ALARM_URI)
                    null
                },
                AudioSourceType.DEFAULT_ALARM to {
                    attempts.add(AudioSourceType.DEFAULT_ALARM)
                    "default-alarm-player"
                },
                AudioSourceType.DEFAULT_RINGTONE to {
                    attempts.add(AudioSourceType.DEFAULT_RINGTONE)
                    "should-not-run"
                },
            ),
            logInfo = infos::add,
            logWarn = {},
        )

        assertEquals(AudioSourceType.DEFAULT_ALARM, result?.first)
        assertEquals(listOf(AudioSourceType.ALARM_URI, AudioSourceType.DEFAULT_ALARM), attempts)
        assertEquals(listOf("audio source=default_alarm"), infos)
    }

    @Test
    fun rampVolume_linearFrom0_3To1_0Over30Seconds() {
        assertEquals(0.3f, computeRampVolume(0L, rampVolume = true), 0.001f)
        assertEquals(0.3f, computeRampVolume(-500L, rampVolume = true), 0.001f)
        assertEquals(0.65f, computeRampVolume(15_000L, rampVolume = true), 0.001f)
        assertEquals(1.0f, computeRampVolume(30_000L, rampVolume = true), 0.001f)
        assertEquals(1.0f, computeRampVolume(45_000L, rampVolume = true), 0.001f)
        assertEquals(1.0f, computeRampVolume(0L, rampVolume = false), 0.001f)
    }

    @Test
    fun generatedBeep_is44100HzHalfOnHalfOffSquareWave() {
        val pcm = generateSquareWaveBeepPcm()
        assertEquals(44_100, pcm.size)
        assertTrue(pcm.take(22_050).all { it == 24_000.toShort() || it == (-24_000).toShort() })
        assertTrue(pcm.drop(22_050).all { it == 0.toShort() })
    }

    @Test
    fun volumeLogThrottle_logsAtMostOncePer10Seconds() {
        val throttle = VolumeLogThrottle(minIntervalMs = 10_000L)
        assertTrue(throttle.shouldLog(100_000L))
        assertFalse(throttle.shouldLog(101_000L))
        assertFalse(throttle.shouldLog(109_999L))
        assertTrue(throttle.shouldLog(110_000L))
    }

    @Test
    fun vibrationPattern_matchesSpecification() {
        assertEquals(listOf(0L, 800L, 600L), ALARM_VIBRATION_PATTERN.toList())
    }
}
