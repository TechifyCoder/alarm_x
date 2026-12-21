package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.missions.MissionHostViewModel
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.ERROR_ILLEGAL_TRANSITION
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.decodeSession
import com.riseup.alarm.session.reduce
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeWakeAlarmDao(initial: List<Alarm> = emptyList()) : AlarmDao {
    private val rows = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<Alarm>> = rows.map { it }
    override suspend fun getById(id: Long): Alarm? = rows.value.firstOrNull { it.id == id }
    override suspend fun insert(alarm: Alarm): Long {
        rows.value = rows.value.filterNot { it.id == alarm.id } + alarm
        return alarm.id
    }
    override suspend fun update(alarm: Alarm) {
        rows.value = rows.value.map { if (it.id == alarm.id) alarm else it }
    }
    override suspend fun deleteById(id: Long) {
        rows.value = rows.value.filterNot { it.id == id }
    }
    override suspend fun setEnabled(id: Long, enabled: Boolean) {
        rows.value = rows.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
    }
}

private class FakeWakeAlarmPort : WakeUpCheckAlarmPort {
    val scheduledWaitEnds = mutableListOf<Pair<Long, Long>>()
    val scheduledCheckDeadlines = mutableListOf<Pair<Long, Long>>()
    var cancelledWaitCount = 0
    var cancelledDeadlineCount = 0

    override fun scheduleWakeWaitEnd(endsAtMillis: Long, alarmId: Long) {
        scheduledWaitEnds += alarmId to endsAtMillis
    }
    override fun cancelWakeWaitEnd() {
        cancelledWaitCount++
    }
    override fun scheduleWakeCheckDeadline(deadlineMillis: Long, alarmId: Long) {
        scheduledCheckDeadlines += alarmId to deadlineMillis
    }
    override fun cancelWakeCheckDeadline() {
        cancelledDeadlineCount++
    }
}

class WakeUpCheckLogicTest {

    @Test
    fun constantsAndReducer_coverAllRowsAndIllegalCombinations() {
        assertEquals(100, WAKE_CHECK_SECONDS)
        assertEquals("I am awake and ready", WAKE_PHRASE)

        // MISSIONS_DONE + StartWakeWait -> WAKE_WAIT
        val fromDone = (reduce(AlarmSession(alarmId = 1L, state = SessionState.MISSIONS_DONE), SessionEvent.StartWakeWait(5_000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.WAKE_WAIT, fromDone.state)
        assertEquals(5_000L, fromDone.wakeWaitEndsAt)

        // PREP + StartWakeWait -> WAKE_WAIT
        val fromPrep = (reduce(AlarmSession(alarmId = 1L, state = SessionState.PREP), SessionEvent.StartWakeWait(6_000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.WAKE_WAIT, fromPrep.state)
        assertEquals(6_000L, fromPrep.wakeWaitEndsAt)

        // WAKE_WAIT + WakeWaitEnded -> WAKE_CHECK; second rejected
        val inCheck = (reduce(fromDone, SessionEvent.WakeWaitEnded(105_000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.WAKE_CHECK, inCheck.state)
        assertEquals(105_000L, inCheck.wakeCheckDeadline)
        assertEquals(SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION), reduce(inCheck, SessionEvent.WakeWaitEnded(200_000L)))

        // WAKE_WAIT + StartMonitor / Finish
        assertEquals(SessionState.MONITORING, (reduce(fromDone, SessionEvent.StartMonitor(99_000L)) as SessionReduction.Ok).session.state)
        val doneFromWait = (reduce(fromDone, SessionEvent.Finish) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, doneFromWait.state)
        assertEquals(EndReason.DONE, doneFromWait.endReason)

        // WAKE_CHECK + StartMonitor / Finish
        assertEquals(SessionState.MONITORING, (reduce(inCheck, SessionEvent.StartMonitor(99_000L)) as SessionReduction.Ok).session.state)
        val doneFromCheck = (reduce(inCheck, SessionEvent.Finish) as SessionReduction.Ok).session
        assertEquals(SessionState.COMPLETED, doneFromCheck.state)
        assertEquals(EndReason.DONE, doneFromCheck.endReason)

        // WAKE_CHECK + WakeCheckFailed -> RINGING (WAKE_CHECK, missionIndex 0, relapseCount+1, ringStartedAt = now); second rejected
        val failed = (reduce(inCheck.copy(missionIndex = 2, relapseCount = 1), SessionEvent.WakeCheckFailed(now = 110_000L)) as SessionReduction.Ok).session
        assertEquals(SessionState.RINGING, failed.state)
        assertEquals(RingReason.WAKE_CHECK, failed.ringReason)
        assertEquals(0, failed.missionIndex)
        assertEquals(2, failed.relapseCount)
        assertEquals(110_000L, failed.ringStartedAt)
        assertEquals(SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION), reduce(failed, SessionEvent.WakeCheckFailed(120_000L)))

        // EmergencyExit, BootInterrupted, and Fire rejection in WAKE_WAIT & WAKE_CHECK
        listOf(SessionState.WAKE_WAIT, SessionState.WAKE_CHECK).forEach { state ->
            val s = AlarmSession(alarmId = 1L, state = state)
            assertEquals(EndReason.EMERGENCY, (reduce(s, SessionEvent.EmergencyExit(false)) as SessionReduction.Ok).session.endReason)
            assertEquals(SessionState.INTERRUPTED, (reduce(s, SessionEvent.BootInterrupted) as SessionReduction.Ok).session.state)
            assertEquals(SessionReduction.Rejected(ERROR_SESSION_ACTIVE), reduce(s, SessionEvent.Fire(2L, 50L)))
        }

        // StartWakeWait rejected outside MISSIONS_DONE/PREP
        SessionState.entries.filter { it != SessionState.MISSIONS_DONE && it != SessionState.PREP }.forEach { state ->
            assertEquals(
                "StartWakeWait must be rejected in $state",
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
                reduce(AlarmSession(alarmId = 1L, state = state), SessionEvent.StartWakeWait(5_000L)),
            )
        }

        // Legacy JSON decode defaults
        val decoded = decodeSession("""{"alarmId":9,"state":"IDLE","firedAt":12}""")
        assertEquals(0L, decoded.wakeWaitEndsAt)
        assertEquals(0L, decoded.wakeCheckDeadline)
    }

    @Test
    fun decideAfterPrep_covers2x2TruthTableAndLengths() {
        val now = 1_000_000L
        // wakeCheck=true, monitor=true -> StartWakeWait
        assertEquals(
            AfterPrepDecision.StartWakeWait(now + 3 * 60_000L),
            decideAfterPrep(wakeUpCheckEnabled = true, wakeUpCheckWaitMin = 3, awakeMonitorEnabled = true, nowMillis = now, monitorDurationMinutes = 45),
        )
        // wakeCheck=true, monitor=false -> StartWakeWait (debug 1 min override)
        assertEquals(
            AfterPrepDecision.StartWakeWait(now + 60_000L),
            decideAfterPrep(wakeUpCheckEnabled = true, wakeUpCheckWaitMin = 10, awakeMonitorEnabled = false, nowMillis = now, monitorDurationMinutes = 45, debugForceOneMinuteWait = true),
        )
        // wakeCheck=false, monitor=true -> StartMonitor with requested duration
        assertEquals(
            AfterPrepDecision.StartMonitor(now + 90 * 60_000L),
            decideAfterPrep(wakeUpCheckEnabled = false, wakeUpCheckWaitMin = 5, awakeMonitorEnabled = true, nowMillis = now, monitorDurationMinutes = 90),
        )
        // wakeCheck=false, monitor=false -> Finish
        assertEquals(
            AfterPrepDecision.Finish,
            decideAfterPrep(wakeUpCheckEnabled = false, wakeUpCheckWaitMin = 5, awakeMonitorEnabled = false, nowMillis = now, monitorDurationMinutes = 60),
        )
        // Wait lengths 3, 5, 10
        assertEquals(AfterPrepDecision.StartWakeWait(now + 5 * 60_000L), decideAfterPrep(true, 5, false, now, 60))
        assertEquals(AfterPrepDecision.StartWakeWait(now + 10 * 60_000L), decideAfterPrep(true, 10, false, now, 60))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun boundariesRecoveryAndCycleRering_useOriginalMissionsAndExtraLoud() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val dir = Files.createTempDirectory("riseup_wakecheck_test").toFile()
        try {
            val hardMaths = listOf(MissionConfig.Maths(MathsDifficulty.HARD, 2))
            val alarm = Alarm(
                id = 55L,
                hour = 6,
                minute = 0,
                missionsJson = encodeMissions(hardMaths),
                wakeUpCheckEnabled = true,
                wakeUpCheckWaitMin = 3,
                awakeMonitorEnabled = false,
                createdAt = 1L,
            )
            val alarmRepo = AlarmRepository(FakeWakeAlarmDao(listOf(alarm)))
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "wake_check.preferences_pb") },
            )
            val sessionRepo = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            val alarmPort = FakeWakeAlarmPort()
            val logs = mutableListOf<String>()
            val startedRingingIds = mutableListOf<Long>()
            var now = 1_000_000L

            val coordinator = WakeUpCheckFlowCoordinator(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                alarmPort = alarmPort,
                startRingingService = { id -> startedRingingIds += id },
                clockMillis = { now },
                debugForceOneMinuteProvider = { true },
                logInfo = logs::add,
            )

            // Finish initial alarm mission -> WAKE_WAIT (1 min debug wait)
            sessionRepo.apply(SessionEvent.Fire(55L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coordinator.applyAfterPrep())
            val waitEndsAt = now + 60_000L
            assertEquals(SessionState.WAKE_WAIT, sessionRepo.refresh().state)
            assertEquals(waitEndsAt, sessionRepo.refresh().wakeWaitEndsAt)

            // Boundary: endsAt - 1 ms -> ignored & ResumeWakeWait
            now = waitEndsAt - 1L
            assertFalse(coordinator.onWakeWaitEnded(waitEndsAt))
            assertEquals(BootRecoveryAction.ResumeWakeWait, decideBootRecovery(sessionRepo.refresh(), now))

            // Boundary: endsAt -> WAKE_CHECK started (deadline in 100 s), logs prompt stub
            now = waitEndsAt
            assertEquals(BootRecoveryAction.WakeWaitEndAndPrompt, decideBootRecovery(sessionRepo.refresh(), now))
            assertTrue(coordinator.onWakeWaitEnded(waitEndsAt))
            val checkDeadline = waitEndsAt + 100_000L
            assertEquals(SessionState.WAKE_CHECK, sessionRepo.refresh().state)
            assertEquals(checkDeadline, sessionRepo.refresh().wakeCheckDeadline)
            assertTrue(logs.contains(LOG_WAKE_CHECK_STARTED))
            assertTrue(logs.contains(LOG_TODO_PROMPT_31))

            // Boundary: deadline - 1 ms -> ignored & ResumeWakeCheck
            now = checkDeadline - 1L
            assertFalse(coordinator.onWakeCheckDeadlineExpired(checkDeadline))
            assertEquals(BootRecoveryAction.ResumeWakeCheck, decideBootRecovery(sessionRepo.refresh(), now))

            // Process kill + reboot at deadline -> WakeCheckFailAndRing with original missions & EXTRA_LOUD
            now = checkDeadline
            val repoAfterKill = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            assertEquals(BootRecoveryAction.WakeCheckFailAndRing, decideBootRecovery(repoAfterKill.refresh(), now))
            assertTrue(coordinator.onWakeCheckDeadlineExpired(checkDeadline))
            val reringSession = sessionRepo.refresh()
            assertEquals(SessionState.RINGING, reringSession.state)
            assertEquals(RingReason.WAKE_CHECK, reringSession.ringReason)
            assertEquals(listOf(55L), startedRingingIds)
            assertEquals(AudioMode.EXTRA_LOUD, initialAudioModeForReason(reringSession.ringReason))
            assertEquals(DEFAULT_MISSION_TIMEOUT_SEC, effectiveMissionTimeoutSec(120, reringSession.ringReason))

            // MissionHostViewModel loads the alarm's own missions and finishing them loops straight back to WAKE_WAIT
            sessionRepo.apply(SessionEvent.StartMission)
            val vm = MissionHostViewModel(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                ioDispatcher = dispatcher,
                logError = {},
                onWakeCheckMissionCompleted = { coordinator.applyAfterPrep() },
            )
            vm.bindSession(sessionRepo.refresh())
            advanceUntilIdle()
            assertEquals(hardMaths, vm.uiState.value.missions)

            vm.onComplete()
            advanceUntilIdle()
            assertEquals(SessionState.WAKE_WAIT, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
            Dispatchers.resetMain()
        }
    }
}
