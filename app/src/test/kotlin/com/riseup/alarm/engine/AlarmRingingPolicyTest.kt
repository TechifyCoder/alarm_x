package com.riseup.alarm.engine

import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRingingPolicyTest {

    @Test
    fun shouldKeepRinging_onlyForRingingAndMission() {
        assertTrue(shouldKeepRinging(SessionState.RINGING))
        assertTrue(shouldKeepRinging(SessionState.MISSION))
        assertFalse(shouldKeepRinging(SessionState.IDLE))
        assertFalse(shouldKeepRinging(SessionState.MISSIONS_DONE))
        assertFalse(shouldKeepRinging(SessionState.PREP))
        assertFalse(shouldKeepRinging(SessionState.MONITORING))
        assertFalse(shouldKeepRinging(SessionState.COMPLETED))
        assertFalse(shouldKeepRinging(SessionState.INTERRUPTED))
    }

    @Test
    fun fireWhileRinging_rejectedAndPreventsSecondService() {
        val ringing = (reduce(null, SessionEvent.Fire(1L, 1000L)) as SessionReduction.Ok).session
        val duplicate = reduce(ringing, SessionEvent.Fire(2L, 2000L))
        assertEquals(SessionReduction.Rejected(ERROR_SESSION_ACTIVE), duplicate)
        assertFalse(shouldStartRingingService(sessionWasActive = true, serviceAlreadyRunning = false))
        assertFalse(shouldStartRingingService(sessionWasActive = false, serviceAlreadyRunning = true))
        assertTrue(shouldStartRingingService(sessionWasActive = false, serviceAlreadyRunning = false))
    }

    @Test
    fun finishFlow_stopsRingingPolicy() {
        val ringing = AlarmSession(alarmId = 1L, state = SessionState.RINGING, firedAt = 100L)
        assertTrue(shouldKeepRinging(ringing.state))

        val mission = (reduce(ringing, SessionEvent.StartMission) as SessionReduction.Ok).session
        assertTrue(shouldKeepRinging(mission.state))

        val done = (reduce(mission, SessionEvent.MissionDone(isLast = true)) as SessionReduction.Ok).session
        val completed = (reduce(done, SessionEvent.Finish) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, completed.state)
        assertFalse(shouldKeepRinging(completed.state))
    }

    @Test
    fun missionCounterIndices_clampsCleanly() {
        assertEquals(1 to 3, missionCounterIndices(missionIndex = 0, totalMissions = 3))
        assertEquals(2 to 3, missionCounterIndices(missionIndex = 1, totalMissions = 3))
        assertEquals(1 to 1, missionCounterIndices(missionIndex = 0, totalMissions = 0))
    }
}
