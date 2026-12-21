package com.riseup.alarm.engine

import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingBehaviorsTest {

    @Test
    fun extraLoud_boundariesAndRestartBehavior() {
        val ringAt = 100_000L
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 40, ringAt + 39_999L))
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 40, ringAt + 40_000L))

        // Limits 20 and 120
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 20, ringAt + 19_999L))
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 20, ringAt + 20_000L))
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 120, ringAt + 119_999L))
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 120, ringAt + 120_000L))

        // Disabled stays NORMAL
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, false, ringAt, 20, ringAt + 120_000L))

        // Service killed at 50 s and restarted -> switches immediately
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 40, ringAt + 50_000L))

        // Mission state does not trigger extra loud switch (stays in whichever mode it had)
        assertFalse(shouldSwitchToExtraLoud(SessionState.MISSION, true, ringAt, 20, ringAt + 60_000L))

        // Relapse starts in NORMAL and uses its own ringStartedAt
        assertEquals(AudioMode.NORMAL, initialAudioModeForReason(RingReason.ALARM))
        assertEquals(AudioMode.NORMAL, initialAudioModeForReason(RingReason.RELAPSE))

        val fired = (reduce(null, SessionEvent.Fire(1L, now = 10_000L)) as SessionReduction.Ok).session
        assertEquals(10_000L, fired.ringStartedAt)
        val monitoring = fired.copy(state = SessionState.MONITORING)
        val relapsed = (reduce(monitoring, SessionEvent.Relapse(now = 90_000L)) as SessionReduction.Ok).session
        assertEquals(90_000L, relapsed.ringStartedAt)
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, true, relapsed.ringStartedAt, 40, 129_999L))
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, relapsed.ringStartedAt, 40, 130_000L))

        // Debug override 10 s
        assertTrue(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 40, ringAt + 10_000L, debugOverrideSec = 10))
        assertFalse(shouldSwitchToExtraLoud(SessionState.RINGING, true, ringAt, 40, ringAt + 9_999L, debugOverrideSec = 10))
        RingingDebugOverrides.setNextExtraLoudSeconds(10)
        assertEquals(10, RingingDebugOverrides.consumeNextExtraLoudSeconds())
        assertNull(RingingDebugOverrides.consumeNextExtraLoudSeconds())
    }

    @Test
    fun labelVoice_emptyAndScheduleAndStates() {
        val ringAt = 1_000_000L
        assertFalse(shouldSpeakLabel(labelVoiceEnabled = true, label = "", state = SessionState.RINGING))
        assertFalse(shouldSpeakLabel(labelVoiceEnabled = true, label = "   ", state = SessionState.RINGING))
        assertFalse(shouldSpeakLabel(labelVoiceEnabled = false, label = "Study", state = SessionState.RINGING))
        assertTrue(shouldSpeakLabel(labelVoiceEnabled = true, label = "Study", state = SessionState.RINGING))
        assertTrue(shouldSpeakLabel(labelVoiceEnabled = true, label = "Study", state = SessionState.MISSION))
        assertFalse(shouldSpeakLabel(labelVoiceEnabled = true, label = "Study", state = SessionState.PREP))

        assertEquals(ringAt + 60_000L, nextLabelSpeechTimeMs(ringAt, ringAt))
        assertEquals(ringAt + 60_000L, nextLabelSpeechTimeMs(ringAt, ringAt + 59_999L))
        assertEquals(ringAt + 120_000L, nextLabelSpeechTimeMs(ringAt, ringAt + 60_000L))
        assertEquals(ringAt + 180_000L, nextLabelSpeechTimeMs(ringAt, ringAt + 120_000L))
    }

    @Test
    fun autoDismiss_scheduleReducerAndIgnoredStates() {
        val ringAt = 2_000_000L
        assertNull(computeAutoDismissTriggerMs(ringAt, 0))
        assertEquals(ringAt + 60_000L, computeAutoDismissTriggerMs(ringAt, 1))
        assertEquals(ringAt + 30L * 60_000L, computeAutoDismissTriggerMs(ringAt, 30))

        assertTrue(shouldHandleAutoDismissFire(SessionState.RINGING))
        assertFalse(shouldHandleAutoDismissFire(SessionState.MISSION))
        assertFalse(shouldHandleAutoDismissFire(SessionState.PREP))
        assertFalse(shouldHandleAutoDismissFire(SessionState.MONITORING))

        val ringing = AlarmSession(alarmId = 1L, state = SessionState.RINGING, firedAt = ringAt, ringStartedAt = ringAt)
        val ok = reduce(ringing, SessionEvent.AutoDismiss(ringAt + 60_000L))
        assertTrue(ok is SessionReduction.Ok)
        val completed = (ok as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, completed.state)
        assertEquals(EndReason.AUTO_DISMISSED, completed.endReason)

        val nonRinging = listOf(
            SessionState.IDLE,
            SessionState.MISSION,
            SessionState.MISSIONS_DONE,
            SessionState.PREP,
            SessionState.MONITORING,
            SessionState.COMPLETED,
            SessionState.INTERRUPTED,
        )
        nonRinging.forEach { state ->
            val rejected = reduce(AlarmSession(alarmId = 1L, state = state), SessionEvent.AutoDismiss(ringAt))
            assertTrue("Expected reject for $state", rejected is SessionReduction.Rejected)
        }
    }

    @Test
    fun configurableRamp_usesRampSeconds() {
        assertEquals(0.3f, computeConfigurableRampVolume(0L, true, 15), 0.001f)
        assertEquals(0.65f, computeConfigurableRampVolume(7_500L, true, 15), 0.01f)
        assertEquals(1.0f, computeConfigurableRampVolume(15_000L, true, 15), 0.001f)
        assertEquals(0.3f, computeConfigurableRampVolume(0L, true, 600), 0.001f)
        assertEquals(1.0f, computeConfigurableRampVolume(600_000L, true, 600), 0.001f)
        assertEquals(1.0f, computeConfigurableRampVolume(0L, false, 15), 0.001f)
    }

    @Test
    fun legacySessionJsonWithoutRingStartedAt_decodesCleanly() {
        val legacyJson = """{"alarmId":5,"state":"RINGING","firedAt":42000}"""
        val decoded = decodeSession(legacyJson)
        assertEquals(5L, decoded.alarmId)
        assertEquals(SessionState.RINGING, decoded.state)
        assertEquals(42_000L, decoded.firedAt)
        assertEquals(0L, decoded.ringStartedAt)
        assertEquals(42_000L, resolveRingStartMillis(decoded))
    }

    @Test
    fun sirenSweepPcm_generatesNonSilent44k1SecondBuffer() {
        val pcm = generateSirenSweepPcm()
        assertEquals(BEEP_SAMPLE_RATE_HZ, pcm.size)
        assertNotNull(pcm.firstOrNull { it != 0.toShort() })
    }
}
