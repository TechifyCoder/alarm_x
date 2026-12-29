package com.riseup.alarm.engine

import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionTimeoutAndMuteTest {

    @Test
    fun deadline_boundariesAndProgressExtension() {
        val start = 100_000L
        val deadline = computeMissionDeadlineMs(start, 0L, 40)
        assertEquals(start + 40_000L, deadline)
        assertFalse(isMissionTimedOut(start + 39_999L, deadline))
        assertFalse(isMissionTimedOut(start + 40_000L, deadline))
        assertTrue(isWithinMissionPauseWindow(start + 40_000L, deadline))
        assertTrue(isMissionTimedOut(start + 40_001L, deadline))

        // Progress at 39 s moves deadline forward by another 40 s
        val extended = computeMissionDeadlineMs(start, start + 39_000L, 40)
        assertEquals(start + 79_000L, extended)
        assertFalse(isMissionTimedOut(start + 40_000L, extended))
        assertFalse(isMissionTimedOut(start + 79_000L, extended))
        assertTrue(isMissionTimedOut(start + 79_001L, extended))

        // Relapse always uses 40 s even if alarm configured 20 s or 120 s
        assertEquals(40, effectiveMissionTimeoutSec(20, RingReason.RELAPSE))
        assertEquals(40, effectiveMissionTimeoutSec(120, RingReason.RELAPSE))
        assertEquals(20, effectiveMissionTimeoutSec(20, RingReason.ALARM))
        assertEquals(120, effectiveMissionTimeoutSec(120, RingReason.ALARM))
    }

    @Test
    fun processRestartAndRepeatedTimeouts_keepPersistedDeadlineAndKeepProgress() {
        val fired = (reduce(null, SessionEvent.Fire(1L, now = 1_000L)) as SessionReduction.Ok).session
        val started = (reduce(fired, SessionEvent.StartMissionAt(now = 10_000L, usedMute = true)) as SessionReduction.Ok).session
        assertEquals(10_000L, started.missionLastProgressAt)
        assertEquals(1, started.muteCount)

        val progressed = (reduce(started, SessionEvent.MissionProgress("""{"solved":2}""", now = 20_000L)) as SessionReduction.Ok).session
        assertEquals(20_000L, progressed.missionLastProgressAt)
        // Simulated process kill at 30 s -> persisted deadline stays 20_000 + 40_000 = 60_000
        MissionActivityClock.reset()
        assertEquals(60_000L, computeMissionDeadlineMs(progressed.missionLastProgressAt, MissionActivityClock.lastTouchMillis, 40))

        // Timeout no longer resets progress or bumps missionLastProgressAt
        val reset1 = (reduce(progressed, SessionEvent.MissionTimeoutReset(now = 60_001L)) as SessionReduction.Ok).session
        assertEquals("""{"solved":2}""", reset1.missionProgressJson)
        assertEquals(20_000L, reset1.missionLastProgressAt)
        assertEquals(SessionState.MISSION, reset1.state)

        // Second timeout keeps progress and persisted timestamp intact
        val reset2 = (reduce(reset1, SessionEvent.MissionTimeoutReset(now = 100_001L)) as SessionReduction.Ok).session
        assertEquals("""{"solved":2}""", reset2.missionProgressJson)
        assertEquals(20_000L, reset2.missionLastProgressAt)
        assertEquals(SessionState.MISSION, reset2.state)
    }

    @Test
    fun mutePolicy_alwaysPausesDuringMissionsAndResetsOnFire() {
        // Always pauses during missions regardless of legacy muteDuringMission/maxMuteCount values
        assertTrue(shouldMuteOnMissionStart(muteDuringMission = true, maxMuteCount = 2, currentMuteCount = 0))
        assertFalse(isMuteLimitExhausted(muteDuringMission = true, maxMuteCount = 2, currentMuteCount = 0))
        assertTrue(shouldMuteOnMissionStart(muteDuringMission = true, maxMuteCount = 2, currentMuteCount = 2))
        assertFalse(isMuteLimitExhausted(muteDuringMission = true, maxMuteCount = 2, currentMuteCount = 2))
        assertTrue(shouldMuteOnMissionStart(muteDuringMission = false, maxMuteCount = 0, currentMuteCount = 0))
        assertFalse(isMuteLimitExhausted(muteDuringMission = false, maxMuteCount = 2, currentMuteCount = 2))

        // Fire / Relapse reset muteCount and missionLastProgressAt to 0
        val completed = AlarmSession(alarmId = 1L, state = SessionState.COMPLETED, muteCount = 2)
        val refired = (reduce(completed, SessionEvent.Fire(2L, now = 5_000L)) as SessionReduction.Ok).session
        assertEquals(0, refired.muteCount)
        assertEquals(0L, refired.missionLastProgressAt)
    }

    @Test
    fun legacySessionJsonWithoutNewFields_decodesCleanly() {
        val decoded = decodeSession("""{"alarmId":3,"state":"MISSION","firedAt":1234}""")
        assertEquals(0L, decoded.missionLastProgressAt)
        assertEquals(0, decoded.muteCount)
    }
}
