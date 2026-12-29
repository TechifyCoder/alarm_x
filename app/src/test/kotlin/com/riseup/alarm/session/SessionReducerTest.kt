package com.riseup.alarm.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReducerTest {

    private fun sessionIn(
        state: SessionState,
        alarmId: Long = 1L,
        missionIndex: Int = 0,
        missionProgressJson: String = "",
        relapseCount: Int = 0,
    ) = AlarmSession(
        alarmId = alarmId,
        state = state,
        firedAt = 1000L,
        missionIndex = missionIndex,
        missionProgressJson = missionProgressJson,
        prepEndsAt = if (state == SessionState.PREP) 2000L else 0L,
        monitorEndsAt = if (state == SessionState.MONITORING) 3000L else 0L,
        relapseCount = relapseCount,
    )

    @Test
    fun fire_fromNullIdleCompletedInterrupted_entersRinging() {
        val sources = listOf(
            null,
            sessionIn(SessionState.IDLE, relapseCount = 2),
            sessionIn(SessionState.COMPLETED, relapseCount = 2),
            sessionIn(SessionState.INTERRUPTED, relapseCount = 2),
        )
        for (source in sources) {
            val result = reduce(source, SessionEvent.Fire(alarmId = 7L, now = 5000L))
            assertTrue(result is SessionReduction.Ok)
            val next = (result as SessionReduction.Ok).session
            assertEquals(7L, next.alarmId)
            assertEquals(SessionState.RINGING, next.state)
            assertEquals(5000L, next.firedAt)
            assertEquals(0, next.missionIndex)
            assertEquals(0, next.relapseCount)
            assertEquals(RingReason.ALARM, next.ringReason)
            assertEquals(EndReason.NONE, next.endReason)
        }
    }

    @Test
    fun fire_fromActiveStates_rejectedWithSessionActive() {
        val active = listOf(
            SessionState.RINGING,
            SessionState.MISSION,
            SessionState.MISSIONS_DONE,
            SessionState.PREP,
            SessionState.MONITORING,
        )
        for (state in active) {
            val source = sessionIn(state)
            val result = reduce(source, SessionEvent.Fire(alarmId = 9L, now = 6000L))
            assertEquals(SessionReduction.Rejected(ERROR_SESSION_ACTIVE), result)
            assertEquals(state, source.state)
        }
    }

    @Test
    fun ringing_startMission_entersMission() {
        val result = reduce(sessionIn(SessionState.RINGING), SessionEvent.StartMission)
        assertEquals(SessionState.MISSION, (result as SessionReduction.Ok).session.state)
    }

    @Test
    fun mission_progress_storesJson() {
        val result = reduce(
            sessionIn(SessionState.MISSION),
            SessionEvent.MissionProgress("""{"solved":2}"""),
        )
        val next = (result as SessionReduction.Ok).session
        assertEquals(SessionState.MISSION, next.state)
        assertEquals("""{"solved":2}""", next.missionProgressJson)
    }

    @Test
    fun mission_doneNotLast_incrementsIndexAndClearsJson() {
        val source = sessionIn(SessionState.MISSION, missionIndex = 0, missionProgressJson = """{"solved":3}""")
        val result = reduce(source, SessionEvent.MissionDone(isLast = false))
        val next = (result as SessionReduction.Ok).session
        assertEquals(SessionState.MISSION, next.state)
        assertEquals(1, next.missionIndex)
        assertEquals("", next.missionProgressJson)
    }

    @Test
    fun mission_doneLast_entersMissionsDone() {
        val result = reduce(
            sessionIn(SessionState.MISSION, missionIndex = 2, missionProgressJson = """{"reps":15}"""),
            SessionEvent.MissionDone(isLast = true),
        )
        val next = (result as SessionReduction.Ok).session
        assertEquals(SessionState.MISSIONS_DONE, next.state)
        assertEquals("", next.missionProgressJson)
    }

    @Test
    fun missionsDone_startPrep_startMonitor_finish() {
        val prep = (reduce(sessionIn(SessionState.MISSIONS_DONE), SessionEvent.StartPrep(9000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.PREP, prep.state)
        assertEquals(9000L, prep.prepEndsAt)

        val mon = (reduce(sessionIn(SessionState.MISSIONS_DONE), SessionEvent.StartMonitor(12000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.MONITORING, mon.state)
        assertEquals(12000L, mon.monitorEndsAt)

        val done = (reduce(sessionIn(SessionState.MISSIONS_DONE), SessionEvent.Finish) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, done.state)
        assertEquals(EndReason.DONE, done.endReason)
    }

    @Test
    fun prep_startMonitor_and_finish() {
        val mon = (reduce(sessionIn(SessionState.PREP), SessionEvent.StartMonitor(15000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.MONITORING, mon.state)
        assertEquals(15000L, mon.monitorEndsAt)

        val done = (reduce(sessionIn(SessionState.PREP), SessionEvent.Finish) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, done.state)
        assertEquals(EndReason.DONE, done.endReason)
    }

    @Test
    fun monitoring_relapse_and_monitorDone() {
        val relapse = (reduce(
            sessionIn(SessionState.MONITORING, missionIndex = 2, relapseCount = 1),
            SessionEvent.Relapse(now = 20000L),
        ) as SessionReduction.Ok).session
        assertEquals(SessionState.RINGING, relapse.state)
        assertEquals(RingReason.RELAPSE, relapse.ringReason)
        assertEquals(2, relapse.relapseCount)
        assertEquals(0, relapse.missionIndex)
        assertEquals(20000L, relapse.firedAt)
        println("SAMPLE_SESSION_JSON=${encodeSession(relapse)}")

        val done = (reduce(sessionIn(SessionState.MONITORING), SessionEvent.MonitorDone) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, done.state)
        assertEquals(EndReason.DONE, done.endReason)
    }

    @Test
    fun activeStates_emergencyExit_and_bootInterrupted() {
        val active = listOf(
            SessionState.RINGING,
            SessionState.MISSION,
            SessionState.MISSIONS_DONE,
            SessionState.PREP,
            SessionState.MONITORING,
        )
        for (state in active) {
            val emergency = (reduce(sessionIn(state), SessionEvent.EmergencyExit(beyondLimit = true)) as SessionReduction.Ok).session
            assertEquals(SessionState.COMPLETED, emergency.state)
            assertEquals(EndReason.EMERGENCY, emergency.endReason)
            assertTrue(emergency.emergencyBeyondLimit)

            val boot = (reduce(sessionIn(state), SessionEvent.BootInterrupted) as SessionReduction.Ok).session
            assertEquals(SessionState.INTERRUPTED, boot.state)
            assertEquals(EndReason.BOOT_INTERRUPTED, boot.endReason)
        }
    }

    @Test
    fun completedAndInterrupted_clear_returnsIdle() {
        assertEquals(
            SessionState.IDLE,
            (reduce(sessionIn(SessionState.COMPLETED), SessionEvent.Clear) as SessionReduction.Ok).session.state,
        )
        assertEquals(
            SessionState.IDLE,
            (reduce(sessionIn(SessionState.INTERRUPTED), SessionEvent.Clear) as SessionReduction.Ok).session.state,
        )
    }

    @Test
    fun startMissionTwice_secondRejected() {
        val first = reduce(sessionIn(SessionState.RINGING), SessionEvent.StartMission) as SessionReduction.Ok
        assertEquals(SessionState.MISSION, first.session.state)

        val second = reduce(first.session, SessionEvent.StartMission)
        assertEquals(SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION), second)
        assertEquals(SessionState.MISSION, first.session.state)
    }

    @Test
    fun allIllegalCombinations_returnRejectedWithoutMutatingState() {
        val allEvents = listOf(
            SessionEvent.Fire(1L, 100L),
            SessionEvent.StartMission,
            SessionEvent.MissionProgress("{}"),
            SessionEvent.MissionDone(false),
            SessionEvent.StartPrep(200L),
            SessionEvent.StartMonitor(300L),
            SessionEvent.StartTlWait(350L),
            SessionEvent.TlStarted(3_600L),
            SessionEvent.TlStartMissed(360L),
            SessionEvent.Relapse(400L),
            SessionEvent.MonitorDone,
            SessionEvent.Finish,
            SessionEvent.EmergencyExit(false),
            SessionEvent.BootInterrupted,
            SessionEvent.Clear,
        )
        val validByState: Map<SessionState, Set<String>> = mapOf(
            SessionState.IDLE to setOf("Fire"),
            SessionState.RINGING to setOf("StartMission", "EmergencyExit", "BootInterrupted"),
            SessionState.MISSION to setOf("MissionProgress", "MissionDone", "EmergencyExit", "BootInterrupted"),
            SessionState.MISSIONS_DONE to setOf("StartPrep", "StartMonitor", "StartTlWait", "Finish", "EmergencyExit", "BootInterrupted"),
            SessionState.PREP to setOf("StartMonitor", "StartTlWait", "Finish", "EmergencyExit", "BootInterrupted"),
            SessionState.MONITORING to setOf("Relapse", "MonitorDone", "EmergencyExit", "BootInterrupted"),
            SessionState.SNOOZED to setOf("EmergencyExit"),
            SessionState.WAKE_WAIT to setOf("StartMonitor", "StartTlWait", "Finish", "EmergencyExit", "BootInterrupted"),
            SessionState.WAKE_CHECK to setOf("StartMonitor", "StartTlWait", "Finish", "EmergencyExit", "BootInterrupted"),
            SessionState.TL_START to setOf("TlStarted", "TlStartMissed", "EmergencyExit", "BootInterrupted"),
            SessionState.COMPLETED to setOf("Fire", "Clear"),
            SessionState.INTERRUPTED to setOf("Fire", "Clear"),
        )

        for (state in SessionState.entries) {
            val allowed = validByState.getValue(state)
            for (event in allEvents) {
                if (event.logName !in allowed) {
                    val snapshot = sessionIn(state)
                    val result = reduce(snapshot, event)
                    val expectedCode = if (event is SessionEvent.Fire) {
                        ERROR_SESSION_ACTIVE
                    } else {
                        ERROR_ILLEGAL_TRANSITION
                    }
                    assertEquals(
                        "Expected rejection for $state + ${event.logName}",
                        SessionReduction.Rejected(expectedCode),
                        result,
                    )
                    assertEquals(state, snapshot.state)
                }
            }
        }
    }
}
