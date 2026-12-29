package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.shield.ShieldEnvironment
import com.riseup.alarm.shield.ShieldPolicy
import com.riseup.alarm.shield.ShieldVerdict
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepFlowTest {

    private class FakeAlarmDao(alarms: List<Alarm> = emptyList()) : AlarmDao {
        private val items = MutableStateFlow(alarms)
        override fun observeAll(): Flow<List<Alarm>> = items.map { it }
        override suspend fun getById(id: Long): Alarm? = items.value.firstOrNull { it.id == id }
        override suspend fun insert(alarm: Alarm): Long {
            items.value = items.value.filterNot { it.id == alarm.id } + alarm
            return alarm.id
        }
        override suspend fun update(alarm: Alarm) {
            items.value = items.value.map { if (it.id == alarm.id) alarm else it }
        }
        override suspend fun deleteById(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }
        override suspend fun setEnabled(id: Long, enabled: Boolean) {
            items.value = items.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        }
    }

    private class FakePrepAlarmPort : PrepAlarmPort {
        val scheduled = mutableListOf<Pair<Long, Long>>()
        var cancelCalls = 0
        override fun schedulePrepEnd(prepEndsAtMillis: Long, alarmId: Long) {
            scheduled += prepEndsAtMillis to alarmId
        }
        override fun cancelPrepEnd() {
            cancelCalls += 1
        }
    }

    @Test
    fun prepMinutesClampingAndCountdownFormatting() {
        val now = 1_000_000L
        assertEquals(0, clampPrepMinutes(0))
        assertEquals(1, clampPrepMinutes(1))
        assertEquals(20, clampPrepMinutes(20))
        assertEquals(30, clampPrepMinutes(30))
        assertEquals(30, clampPrepMinutes(31))

        assertEquals(now, computePrepEndsAt(now, 0))
        assertEquals(now + 60_000L, computePrepEndsAt(now, 1))
        assertEquals(now + 30 * 60_000L, computePrepEndsAt(now, 30))
        assertEquals(now + 30 * 60_000L, computePrepEndsAt(now, 31))

        assertEquals("01:00", formatPrepCountdownMmSs(60_000L))
        assertEquals("01:00", formatPrepCountdownMmSs(59_990L))
        assertEquals("00:59", formatPrepCountdownMmSs(59_000L))
        assertEquals("00:40", formatPrepCountdownMmSs(40_000L))
        assertEquals("00:00", formatPrepCountdownMmSs(0L))
        assertEquals("00:00", formatPrepCountdownMmSs(-1_500L))
        assertEquals("30:00", formatPrepCountdownMmSs(30 * 60_000L))
    }

    @Test
    fun killMidPrepWith30sLeft_resumesCorrectRemainingAndStopsRingingWhenLeavingMission() = runTest {
        assertFalse(shouldKeepRinging(SessionState.MISSIONS_DONE))
        assertFalse(shouldKeepRinging(SessionState.PREP))
        assertFalse(shouldKeepRinging(SessionState.MONITORING))

        val dir = Files.createTempDirectory("riseup_prep_kill").toFile()
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "session.preferences_pb") },
            )
            val repo1 = SessionRepository(ds, backgroundScope, {}, {})
            val alarmDao = FakeAlarmDao(
                listOf(
                    Alarm(
                        id = 10L,
                        hour = 6,
                        minute = 0,
                        missionsJson = "[]",
                        prepMinutes = 1,
                        awakeMonitorEnabled = true,
                        createdAt = 1L,
                    ),
                ),
            )
            var now = 100_000L
            val port = FakePrepAlarmPort()
            val coordinator = PrepTransitionCoordinator(
                alarmRepository = AlarmRepository(alarmDao),
                sessionRepository = repo1,
                prepAlarmPort = port,
                clockMillis = { now },
            )

            repo1.apply(SessionEvent.Fire(10L, now))
            repo1.apply(SessionEvent.StartMission)
            repo1.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coordinator.takePrepTime())
            assertEquals(160_000L, port.scheduled.last().first)

            // Simulate kill and return 30 s later.
            now = 130_000L
            val repo2 = SessionRepository(ds, backgroundScope, {}, {})
            val resumed = mutableListOf<Long>()
            val recovery = RecoveryCoordinator(
                sessionRepository = repo2,
                clockMillis = { now },
                startRingingService = {},
                onResumePrep = { session -> resumed += session.prepEndsAt },
                onFinishOrMonitor = {},
            )
            assertEquals(BootRecoveryAction.ResumePrep, recovery.recoverFromPersistedSession())
            val remaining = repo2.refresh().prepEndsAt - now
            assertEquals(30_000L, remaining)
            assertEquals("00:30", formatPrepCountdownMmSs(remaining))
            assertEquals(listOf(160_000L), resumed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun iAmReadyTwice_andPrepEndTwice_eachPerformSingleTransition() = runTest {
        val dir = Files.createTempDirectory("riseup_prep_once").toFile()
        try {
            val ds1 = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "s1.preferences_pb") },
            )
            val repo1 = SessionRepository(ds1, backgroundScope, {}, {})
            val alarmDao = FakeAlarmDao(
                listOf(
                    Alarm(id = 1L, hour = 6, minute = 0, missionsJson = "[]", prepMinutes = 5, awakeMonitorEnabled = true, createdAt = 1L),
                ),
            )
            val port1 = FakePrepAlarmPort()
            var cues1 = 0
            val now = 200_000L
            val coord1 = PrepTransitionCoordinator(
                alarmRepository = AlarmRepository(alarmDao),
                sessionRepository = repo1,
                prepAlarmPort = port1,
                clockMillis = { now },
                onPrepEndCue = { cues1++ },
            )
            repo1.apply(SessionEvent.Fire(1L, now))
            repo1.apply(SessionEvent.StartMission)
            repo1.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coord1.takePrepTime())

            // "I am ready" pressed twice:
            assertTrue(coord1.completePrep(playChimeAndWake = false))
            assertFalse(coord1.completePrep(playChimeAndWake = false))
            assertEquals(SessionState.MONITORING, repo1.refresh().state)
            assertEquals(now + AppConfig.MONITOR_DEFAULT_MINUTES * 60_000L, repo1.refresh().monitorEndsAt)
            assertEquals(1, port1.cancelCalls)
            assertEquals(0, cues1)

            // PrepEnd firing twice:
            val ds2 = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "s2.preferences_pb") },
            )
            val repo2 = SessionRepository(ds2, backgroundScope, {}, {})
            val port2 = FakePrepAlarmPort()
            var cues2 = 0
            val coord2 = PrepTransitionCoordinator(
                alarmRepository = AlarmRepository(alarmDao),
                sessionRepository = repo2,
                prepAlarmPort = port2,
                clockMillis = { now },
                onPrepEndCue = { cues2++ },
            )
            repo2.apply(SessionEvent.Fire(1L, now))
            repo2.apply(SessionEvent.StartMission)
            repo2.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coord2.takePrepTime())
            val endsAt = repo2.refresh().prepEndsAt

            assertTrue(coord2.completePrep(playChimeAndWake = true, expectedPrepEndsAt = endsAt))
            assertFalse(coord2.completePrep(playChimeAndWake = true, expectedPrepEndsAt = endsAt))
            assertEquals(1, cues2)
            assertEquals(SessionState.MONITORING, repo2.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun wallClockJumpPlusOneHour_logsClockJumpAndEndsPrepEarly() = runTest {
        assertFalse(hasWallClockJumped(1_000L, 100L, 2_000L, 1_100L))
        assertTrue(hasWallClockJumped(1_000L, 100L, 3_601_000L, 1_100L))

        val dir = Files.createTempDirectory("riseup_prep_jump").toFile()
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "jump.preferences_pb") },
            )
            val repo = SessionRepository(ds, backgroundScope, {}, {})
            val alarmDao = FakeAlarmDao(
                listOf(
                    Alarm(id = 2L, hour = 6, minute = 0, missionsJson = "[]", prepMinutes = 10, awakeMonitorEnabled = true, createdAt = 1L),
                ),
            )
            var wall = 1_000_000L
            val errors = mutableListOf<String>()
            var cues = 0
            val coord = PrepTransitionCoordinator(
                alarmRepository = AlarmRepository(alarmDao),
                sessionRepository = repo,
                prepAlarmPort = FakePrepAlarmPort(),
                clockMillis = { wall },
                onPrepEndCue = { cues++ },
                logError = errors::add,
            )
            repo.apply(SessionEvent.Fire(2L, wall))
            repo.apply(SessionEvent.StartMission)
            repo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coord.takePrepTime())

            // Jump wall clock +1 hour mid-prep
            wall += 3_600_000L
            assertTrue(coord.handleWallClockChange())
            assertEquals(listOf(ERROR_CLOCK_JUMP), errors)
            assertEquals(1, cues)
            assertEquals(SessionState.MONITORING, repo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun monitorDisabledAndPrepZero_completesImmediately_andRecoveryFinishOrMonitorMatches() = runTest {
        val dir = Files.createTempDirectory("riseup_prep_zero").toFile()
        try {
            val ds = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(dir, "zero.preferences_pb") },
            )
            val repo = SessionRepository(ds, backgroundScope, {}, {})
            val alarmDao = FakeAlarmDao(
                listOf(
                    Alarm(id = 3L, hour = 6, minute = 0, missionsJson = "[]", prepMinutes = 0, awakeMonitorEnabled = false, createdAt = 1L),
                    Alarm(id = 4L, hour = 6, minute = 0, missionsJson = "[]", prepMinutes = 2, awakeMonitorEnabled = false, createdAt = 1L),
                ),
            )
            var now = 500_000L
            val coord = PrepTransitionCoordinator(
                alarmRepository = AlarmRepository(alarmDao),
                sessionRepository = repo,
                prepAlarmPort = FakePrepAlarmPort(),
                clockMillis = { now },
            )
            repo.apply(SessionEvent.Fire(3L, now))
            repo.apply(SessionEvent.StartMission)
            repo.apply(SessionEvent.MissionDone(isLast = true))
            assertFalse(coord.takePrepTime())
            assertTrue(coord.applyImmediateFinishIfNoPrepOrMonitor())
            assertEquals(SessionState.COMPLETED, repo.refresh().state)
            assertEquals(EndReason.DONE, repo.refresh().endReason)

            // FinishOrMonitor when monitor is disabled finishes cleanly
            repo.apply(SessionEvent.Fire(4L, now))
            repo.apply(SessionEvent.StartMission)
            repo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coord.takePrepTime())
            now = repo.refresh().prepEndsAt
            val recovery = RecoveryCoordinator(
                sessionRepository = repo,
                clockMillis = { now },
                startRingingService = {},
                onResumePrep = { coord.ensurePrepAlarmScheduled(it) },
                onFinishOrMonitor = { coord.completePrep(playChimeAndWake = true, expectedPrepEndsAt = it.prepEndsAt) },
            )
            assertEquals(BootRecoveryAction.FinishOrMonitor, recovery.recoverFromPersistedSession())
            assertEquals(SessionState.COMPLETED, repo.refresh().state)
            assertEquals(EndReason.DONE, repo.refresh().endReason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun softChimePcmShape_andShieldAllowsDialerInPrep() {
        val pcm = generateSoftChimePcm()
        val expectedSamples = 2 * ((SOFT_CHIME_SAMPLE_RATE_HZ * SOFT_CHIME_TONE_MS) / 1000) +
            ((SOFT_CHIME_SAMPLE_RATE_HZ * SOFT_CHIME_GAP_MS) / 1000)
        assertEquals(expectedSamples, pcm.size)
        val firstTonePeak = pcm.slice(1000 until 20_000).maxOf { abs(it.toInt()) }
        val gapMax = pcm.slice(27_000 until 34_000).maxOf { abs(it.toInt()) }
        val secondTonePeak = pcm.slice(36_000 until 55_000).maxOf { abs(it.toInt()) }
        assertTrue(firstTonePeak > 10_000)
        assertEquals(0, gapMax)
        assertTrue(secondTonePeak > 10_000)

        val env = ShieldEnvironment(
            ownPackage = "com.riseup.alarm",
            dialerPackages = setOf("com.android.contacts"),
            defaultDialerPackage = "com.google.android.dialer",
            settingsPackages = setOf("com.android.settings"),
        )
        assertEquals(
            ShieldVerdict.ALLOW,
            ShieldPolicy.decide("com.android.contacts", null, SessionState.PREP, 10_000L, 1_000L, false, true, env),
        )
        assertEquals(
            ShieldVerdict.BLOCK,
            ShieldPolicy.decide("com.android.settings", null, SessionState.PREP, 10_000L, 1_000L, false, true, env),
        )
    }
}
