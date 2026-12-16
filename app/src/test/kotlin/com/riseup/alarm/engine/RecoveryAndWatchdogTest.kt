package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.computeNextTrigger
import com.riseup.alarm.missions.SELF_TEST_MISSIONS
import com.riseup.alarm.reliability.ReliabilityStore
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryAndWatchdogTest {

    @Test
    fun decideBootRecovery_coversAllStatesAndExactEndBoundaries() {
        assertEquals(BootRecoveryAction.NoOp, decideBootRecovery(null, 1_000L))
        listOf(
            SessionState.IDLE,
            SessionState.COMPLETED,
            SessionState.INTERRUPTED,
            SessionState.MISSIONS_DONE,
        ).forEach { state ->
            assertEquals(
                "State $state should yield NoOp",
                BootRecoveryAction.NoOp,
                decideBootRecovery(AlarmSession(alarmId = 1L, state = state), 5_000L),
            )
        }

        assertEquals(
            BootRecoveryAction.ResumeRinging,
            decideBootRecovery(AlarmSession(alarmId = 1L, state = SessionState.RINGING), 5_000L),
        )
        assertEquals(
            BootRecoveryAction.ResumeRinging,
            decideBootRecovery(AlarmSession(alarmId = 1L, state = SessionState.MISSION), 5_000L),
        )

        val prepSession = AlarmSession(alarmId = 1L, state = SessionState.PREP, prepEndsAt = 10_000L)
        assertEquals(BootRecoveryAction.ResumePrep, decideBootRecovery(prepSession, 9_999L))
        assertEquals(BootRecoveryAction.FinishOrMonitor, decideBootRecovery(prepSession, 10_000L))
        assertEquals(BootRecoveryAction.FinishOrMonitor, decideBootRecovery(prepSession, 10_001L))

        val monitorSession = AlarmSession(
            alarmId = 1L,
            state = SessionState.MONITORING,
            monitorEndsAt = 20_000L,
        )
        assertEquals(
            BootRecoveryAction.InterruptAndRelapse,
            decideBootRecovery(monitorSession, 19_999L),
        )
        assertEquals(BootRecoveryAction.Complete, decideBootRecovery(monitorSession, 20_000L))
        assertEquals(BootRecoveryAction.Complete, decideBootRecovery(monitorSession, 20_001L))
    }

    @Test
    fun watchdog_rearmsAfterCancelAll_andNoOpsWhenTriggerMatches() = runTest {
        val utc = ZoneId.of("UTC")
        val now = Instant.parse("2026-12-16T06:00:00Z").toEpochMilli()
        val alarms = listOf(
            Alarm(id = 1L, hour = 7, minute = 30, repeatDaysMask = 0, enabled = true, missionsJson = "[]", createdAt = 1L),
            Alarm(id = 2L, hour = 8, minute = 0, repeatDaysMask = 0x7F, enabled = true, missionsJson = "[]", createdAt = 2L),
        )
        val expectedEarliest = computeNextTrigger(7, 30, 0, now, utc)

        var scheduleCalls = 0
        val logs = mutableListOf<String>()

        // Exact match -> does nothing
        val matchedRearmed = runWatchdogCheck(
            alarms = alarms,
            scheduledNextTriggerMillis = expectedEarliest,
            nowMillis = now,
            zoneId = utc,
            scheduleAll = { scheduleCalls++ },
            logInfo = logs::add,
        )
        assertFalse(matchedRearmed)
        assertEquals(0, scheduleCalls)
        assertTrue(logs.isEmpty())

        // After "Cancel all pending alarms" (scheduledNextTriggerMillis = null) -> re-arms and logs
        val cancelledRearmed = runWatchdogCheck(
            alarms = alarms,
            scheduledNextTriggerMillis = null,
            nowMillis = now,
            zoneId = utc,
            scheduleAll = { scheduleCalls++ },
            logInfo = logs::add,
        )
        assertTrue(cancelledRearmed)
        assertEquals(1, scheduleCalls)
        assertEquals(listOf(LOG_WATCHDOG_REARMED), logs)

        // Different trigger time -> also re-arms
        val mismatchRearmed = runWatchdogCheck(
            alarms = alarms,
            scheduledNextTriggerMillis = expectedEarliest + 60_000L,
            nowMillis = now,
            zoneId = utc,
            scheduleAll = { scheduleCalls++ },
            logInfo = logs::add,
        )
        assertTrue(mismatchRearmed)
        assertEquals(2, scheduleCalls)
    }

    @Test
    fun selfTest_passAndFailPaths_storeDeltaAndUseMathsEasy1() = runTest {
        val expected = 1_000_000L
        val passWithin = evaluateSelfTestResult(expected, expected + 400L)
        assertTrue(passWithin.passed)
        assertEquals(400L, passWithin.deltaMillis)

        assertTrue(evaluateSelfTestResult(expected, expected + 5_000L).passed)
        assertTrue(evaluateSelfTestResult(expected, expected - 5_000L).passed)
        assertFalse(evaluateSelfTestResult(expected, expected + 5_001L).passed)
        assertFalse(evaluateSelfTestResult(expected, expected - 5_001L).passed)

        val dir = Files.createTempDirectory("riseup_selftest").toFile()
        try {
            val store = ReliabilityStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "rel_self.preferences_pb") },
                ),
            )
            store.recordSelfTestResult(
                passed = passWithin.passed,
                deltaMs = passWithin.deltaMillis,
                recordedAtMs = passWithin.recordedAtMillis,
            )
            val saved = store.current()
            assertEquals(true, saved.lastSelfTestPassed)
            assertEquals(400L, saved.lastSelfTestDeltaMs)
        } finally {
            dir.deleteRecursively()
        }

        assertEquals(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1)), SELF_TEST_MISSIONS)
    }

    @Test
    fun processKillWhileRinging_restoresRingingService_andLogsTodoForFutureStates() = runTest {
        val dir = Files.createTempDirectory("riseup_proc_kill").toFile()
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "session_kill.preferences_pb") },
            )
            val repoBeforeKill = SessionRepository(
                dataStore = ds,
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            repoBeforeKill.apply(SessionEvent.Fire(alarmId = 77L, now = 5_000L))

            // Simulate process restart with new repository & RecoveryCoordinator while service is not running.
            val repoAfterRestart = SessionRepository(
                dataStore = ds,
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val startedIds = mutableListOf<Long>()
            val logs = mutableListOf<String>()
            var serviceRunning = false
            val coordinator = RecoveryCoordinator(
                sessionRepository = repoAfterRestart,
                clockMillis = { 10_000L },
                isServiceRunning = { serviceRunning },
                startRingingService = { id ->
                    startedIds += id
                    serviceRunning = true
                },
                logInfo = logs::add,
            )

            val firstAction = coordinator.recoverFromPersistedSession()
            assertEquals(BootRecoveryAction.ResumeRinging, firstAction)
            assertEquals(listOf(77L), startedIds)

            // Already running -> does not start duplicate service
            coordinator.recoverFromPersistedSession()
            assertEquals(listOf(77L), startedIds)

            // Future executor hooks log "TODO executor"
            coordinator.recoverForSession(
                AlarmSession(alarmId = 77L, state = SessionState.PREP, prepEndsAt = 50_000L),
            )
            assertTrue(logs.any { it.contains("TODO executor") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
