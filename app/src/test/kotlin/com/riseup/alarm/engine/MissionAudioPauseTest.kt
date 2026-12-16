package com.riseup.alarm.engine

import com.riseup.alarm.session.SessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionAudioPauseTest {

    @Test
    fun pausesFor10SecondsOnlyOnRingingToMissionTransition() {
        assertEquals(10_000L, MISSION_START_AUDIO_PAUSE_MS)
        assertTrue(shouldPauseAudioOnTransition(SessionState.RINGING, SessionState.MISSION))
        assertFalse(shouldPauseAudioOnTransition(SessionState.MISSION, SessionState.MISSION))
        assertFalse(shouldPauseAudioOnTransition(SessionState.RINGING, SessionState.RINGING))
        assertFalse(shouldPauseAudioOnTransition(SessionState.MISSION, SessionState.MISSIONS_DONE))
        assertFalse(shouldPauseAudioOnTransition(SessionState.IDLE, SessionState.MISSION))
        assertFalse(shouldPauseAudioOnTransition(null, SessionState.MISSION))
    }
}
