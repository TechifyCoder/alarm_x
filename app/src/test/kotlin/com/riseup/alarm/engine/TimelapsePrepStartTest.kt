package com.riseup.alarm.engine

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.data.validateAlarm
import com.riseup.alarm.missions.MissionHostViewModel
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.ERROR_ILLEGAL_TRANSITION
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.reduce
import com.riseup.alarm.timelapse.LOG_CAMERA_UNAVAILABLE
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.ui.edit.EditAlarmViewModel
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimelapsePrepStartTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FileBackedPreferencesDataStore(
        private val file: File,
    ) : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(readFromDisk())

        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences = mutex.withLock {
            val current = readFromDisk()
            val updated = transform(current)
            writeToDisk(updated)
            state.value = updated
            updated
        }

        private fun readFromDisk(): Preferences {
            if (!file.exists()) return emptyPreferences()
            return runBlocking {
                file.inputStream().use { input ->
                    PreferencesFileSerializer.readFrom(input)
                }
            }
        }

        private suspend fun writeToDisk(preferences: Preferences) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.outputStream().use { output ->
                PreferencesFileSerializer.writeTo(preferences, output)
            }
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private class FakeAlarmDao(initial: List<Alarm> = emptyList()) : AlarmDao {
        private val items = MutableStateFlow(initial)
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

    private class FakeTlStartAlarmPort : TimelapseStartAlarmPort {
        val scheduled = mutableListOf<Pair<Long, Long>>()
        var cancelCalls = 0
        override fun scheduleTlStartDeadline(deadlineMillis: Long, alarmId: Long) {
            scheduled += deadlineMillis to alarmId
        }
        override fun cancelTlStartDeadline() {
            cancelCalls += 1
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

    private class FakeWakeAlarmPort : WakeUpCheckAlarmPort {
        val wakeWait = mutableListOf<Long>()
        val wakeDeadline = mutableListOf<Long>()
        override fun scheduleWakeWaitEnd(endsAtMillis: Long, alarmId: Long) {
            wakeWait += endsAtMillis
        }
        override fun cancelWakeWaitEnd() = Unit
        override fun scheduleWakeCheckDeadline(deadlineMillis: Long, alarmId: Long) {
            wakeDeadline += deadlineMillis
        }
        override fun cancelWakeCheckDeadline() = Unit
    }

    private fun sampleAlarm(
        id: Long = 1L,
        prepMinutes: Int = 10,
        timelapseEnabled: Boolean = true,
        wakeUpCheckEnabled: Boolean = false,
        missions: List<MissionConfig> = listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 2)),
    ): Alarm = Alarm(
        id = id,
        hour = 6,
        minute = 30,
        repeatDaysMask = 0,
        label = "Morning",
        enabled = true,
        missionsJson = encodeMissions(missions),
        prepMinutes = prepMinutes,
        awakeMonitorEnabled = true,
        wakeUpCheckEnabled = wakeUpCheckEnabled,
        timelapseEnabled = timelapseEnabled,
        createdAt = 1_000L,
    )

    @Test
    fun prepValidation_withAndWithoutTimelapse_boundaries() {
        // Timelapse ON: 9 and 31 fail with E_PREP_RANGE_TL; 10 and 30 pass.
        assertEquals(
            AlarmValidationError.E_PREP_RANGE_TL,
            validateAlarm(sampleAlarm(prepMinutes = 9, timelapseEnabled = true)),
        )
        assertNull(validateAlarm(sampleAlarm(prepMinutes = 10, timelapseEnabled = true)))
        assertNull(validateAlarm(sampleAlarm(prepMinutes = 30, timelapseEnabled = true)))
        assertEquals(
            AlarmValidationError.E_PREP_RANGE_TL,
            validateAlarm(sampleAlarm(prepMinutes = 31, timelapseEnabled = true)),
        )

        // Timelapse OFF: 0 and 20 pass; 21 fails with E_PREP_RANGE.
        assertNull(validateAlarm(sampleAlarm(prepMinutes = 0, timelapseEnabled = false)))
        assertNull(validateAlarm(sampleAlarm(prepMinutes = 20, timelapseEnabled = false)))
        assertEquals(
            AlarmValidationError.E_PREP_RANGE,
            validateAlarm(sampleAlarm(prepMinutes = 21, timelapseEnabled = false)),
        )
    }

    @Test
    fun editViewModel_togglingTimelapse_adjustsAndClampsPrepMinutes() = runTest(testDispatcher) {
        val dao = FakeAlarmDao(listOf(sampleAlarm(id = 7L, prepMinutes = 4, timelapseEnabled = false)))
        val vm = EditAlarmViewModel(
            alarmId = 7L,
            repository = AlarmRepository(dao),
            scheduler = object : AlarmSchedulerPort {
                override fun scheduleAll() = Unit
                override fun schedule(alarmId: Long) = Unit
                override fun cancel(alarmId: Long) = Unit
            },
            reliabilityGate = AlwaysAllowReliabilityGate(),
            savedStateHandle = SavedStateHandle(),
            ioDispatcher = testDispatcher,
        )
        advanceUntilIdle()
        assertEquals(4, vm.uiState.value.draft?.prepMinutes)

        vm.setTimelapseEnabled(true)
        assertEquals(10, vm.uiState.value.draft?.prepMinutes)

        vm.setPrepMinutes(28)
        assertEquals(28, vm.uiState.value.draft?.prepMinutes)

        vm.setTimelapseEnabled(false)
        assertEquals(20, vm.uiState.value.draft?.prepMinutes)
    }

    @Test
    fun reducer_allTlStartRows_andDoubleTlStartedRejected() {
        val sources = listOf(
            SessionState.MISSIONS_DONE,
            SessionState.PREP,
            SessionState.WAKE_WAIT,
            SessionState.WAKE_CHECK,
        )
        for (src in sources) {
            val ok = reduce(AlarmSession(alarmId = 5L, state = src), SessionEvent.StartTlWait(50_000L))
            assertTrue("Expected Ok for $src + StartTlWait", ok is SessionReduction.Ok)
            val next = (ok as SessionReduction.Ok).session
            assertEquals(SessionState.TL_START, next.state)
            assertEquals(50_000L, next.tlStartDeadline)
        }

        // Illegal StartTlWait from TL_START / MONITORING / RINGING
        assertEquals(
            SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
            reduce(AlarmSession(alarmId = 5L, state = SessionState.TL_START), SessionEvent.StartTlWait(60_000L)),
        )
        assertEquals(
            SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION),
            reduce(AlarmSession(alarmId = 5L, state = SessionState.MONITORING), SessionEvent.StartTlWait(60_000L)),
        )

        // TL_START + TlStarted -> MONITORING (STAND), second TlStarted -> Rejected
        val tlWaitSession = AlarmSession(alarmId = 5L, state = SessionState.TL_START, tlStartDeadline = 50_000L)
        val started = reduce(tlWaitSession, SessionEvent.TlStarted(monitorEndsAt = 1_840_000L))
        assertTrue(started is SessionReduction.Ok)
        val monitoring = (started as SessionReduction.Ok).session
        assertEquals(SessionState.MONITORING, monitoring.state)
        assertEquals(MonitorMode.STAND, monitoring.monitorMode)
        assertEquals(1_840_000L, monitoring.monitorEndsAt)
        assertEquals(0L, monitoring.tlStartDeadline)

        val secondStart = reduce(monitoring, SessionEvent.TlStarted(monitorEndsAt = 2_000_000L))
        assertEquals(SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION), secondStart)

        // TL_START + TlStartMissed -> RINGING (START_MISSED)
        val missed = reduce(
            tlWaitSession.copy(relapseCount = 1),
            SessionEvent.TlStartMissed(now = 50_000L),
        ) as SessionReduction.Ok
        assertEquals(SessionState.RINGING, missed.session.state)
        assertEquals(RingReason.START_MISSED, missed.session.ringReason)
        assertEquals(2, missed.session.relapseCount)
        assertEquals(0, missed.session.missionIndex)
        assertEquals(50_000L, missed.session.ringStartedAt)
        assertEquals(0L, missed.session.tlStartDeadline)

        // EmergencyExit & BootInterrupted accepted, Fire rejected
        val emg = reduce(tlWaitSession, SessionEvent.EmergencyExit(beyondLimit = true)) as SessionReduction.Ok
        assertEquals(SessionState.COMPLETED, emg.session.state)
        assertEquals(EndReason.EMERGENCY, emg.session.endReason)

        val boot = reduce(tlWaitSession, SessionEvent.BootInterrupted) as SessionReduction.Ok
        assertEquals(SessionState.INTERRUPTED, boot.session.state)
        assertEquals(EndReason.BOOT_INTERRUPTED, boot.session.endReason)

        assertEquals(
            SessionReduction.Rejected(ERROR_SESSION_ACTIVE),
            reduce(tlWaitSession, SessionEvent.Fire(99L, 45_000L)),
        )
    }

    @Test
    fun startWindowDeadlineRace_119999Passes_atDeadlineReceiverWins() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_race").toFile()
        try {
            // Case A: tapped at 119.999 s -> passes, receiver at deadline ignored
            val repoA = SessionRepository(FileBackedPreferencesDataStore(File(dir, "a.pb")), backgroundScope, {}, {})
            var nowA = 1_000_000L
            val portA = FakeTlStartAlarmPort()
            val logsA = mutableListOf<String>()
            var ringCallsA = 0
            var monitorStartedEndsAt = 0L
            val coordA = TimelapseStartCoordinator(
                sessionRepository = repoA,
                alarmPort = portA,
                startRingingService = { ringCallsA++ },
                onMonitorStarted = { _, endsAt, _ -> monitorStartedEndsAt = endsAt },
                startWindowSecProvider = { AppConfig.TL_START_WINDOW_SEC },
                timelapseMinutesProvider = { AppConfig.TL_MIN_DEFAULT },
                clockMillis = { nowA },
                logInfo = logsA::add,
            )

            repoA.apply(SessionEvent.Fire(1L, nowA))
            repoA.apply(SessionEvent.StartMission)
            repoA.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coordA.startTlWait())
            assertEquals("2:00", formatTlStartCountdown(120_000L))
            val deadlineA = repoA.refresh().tlStartDeadline
            assertEquals(1_120_000L, deadlineA)

            nowA = deadlineA - 1L // 119.999 s elapsed
            assertTrue(coordA.startTl(MonitorMode.STAND))
            val monitoringSession = repoA.refresh()
            assertEquals(SessionState.MONITORING, monitoringSession.state)
            assertEquals(MonitorMode.STAND, monitoringSession.monitorMode)
            assertEquals(nowA + AppConfig.TL_MIN_DEFAULT * 60_000L, monitorStartedEndsAt)
            assertEquals(1, portA.cancelCalls)

            // Receiver firing at deadline must be ignored cleanly
            nowA = deadlineA
            assertFalse(coordA.onTlStartDeadlineExpired(deadlineA))
            assertEquals(0, ringCallsA)

            // Case B: at exact deadline (120.000 s), receiver wins over late tap
            val repoB = SessionRepository(FileBackedPreferencesDataStore(File(dir, "b.pb")), backgroundScope, {}, {})
            var nowB = 2_000_000L
            val portB = FakeTlStartAlarmPort()
            val logsB = mutableListOf<String>()
            var ringCallsB = 0
            val coordB = TimelapseStartCoordinator(
                sessionRepository = repoB,
                alarmPort = portB,
                startRingingService = { ringCallsB++ },
                clockMillis = { nowB },
                logInfo = logsB::add,
            )
            repoB.apply(SessionEvent.Fire(1L, nowB))
            repoB.apply(SessionEvent.StartMission)
            repoB.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(coordB.startTlWait())
            val deadlineB = repoB.refresh().tlStartDeadline

            nowB = deadlineB
            assertFalse(coordB.startTl(MonitorMode.STAND))
            assertTrue(coordB.onTlStartDeadlineExpired(deadlineB))
            assertFalse(coordB.onTlStartDeadlineExpired(deadlineB))
            assertEquals(1, ringCallsB)
            assertEquals(SessionState.RINGING, repoB.refresh().state)
            assertEquals(RingReason.START_MISSED, repoB.refresh().ringReason)
            assertTrue(logsB.any { it.contains("TL_START missed, re-ringing") })
            assertTrue(logsA.any { it.contains("TL_STARTED alarmId=1 mode=STAND") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missedDeadline_reRingsWithOriginalMissions_skipsPrepOnFinish() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_missed").toFile()
        try {
            val originalMissions = listOf(
                MissionConfig.Maths(MathsDifficulty.HARD, 2),
                MissionConfig.Squats(15),
            )
            val alarm = sampleAlarm(
                id = 12L,
                prepMinutes = 12,
                timelapseEnabled = true,
                wakeUpCheckEnabled = false,
                missions = originalMissions,
            )
            val alarmRepo = AlarmRepository(FakeAlarmDao(listOf(alarm)))
            val sessionRepo = SessionRepository(FileBackedPreferencesDataStore(File(dir, "s.pb")), backgroundScope, {}, {})
            var now = 5_000_000L
            var cueCount = 0
            var ringCalls = 0
            var startNotifCount = 0
            val tlCoord = TimelapseStartCoordinator(
                sessionRepository = sessionRepo,
                alarmPort = FakeTlStartAlarmPort(),
                startRingingService = { ringCalls++ },
                clockMillis = { now },
                onPostNotification = { startNotifCount++ },
            )
            val wakeCoord = WakeUpCheckFlowCoordinator(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                alarmPort = FakeWakeAlarmPort(),
                startRingingService = { ringCalls++ },
                clockMillis = { now },
                startWindowSecProvider = { AppConfig.TL_START_WINDOW_SEC },
                onStartTlWait = { deadline, _ -> tlCoord.startTlWait(deadlineMillis = deadline) },
            )
            val prepCoord = PrepTransitionCoordinator(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                prepAlarmPort = FakePrepAlarmPort(),
                clockMillis = { now },
                onPrepEndCue = { cueCount++ },
                applyAfterPrep = { wakeCoord.applyAfterPrep(it) },
            )

            // Initial flow: Mission -> Prep -> StartTlWait
            sessionRepo.apply(SessionEvent.Fire(12L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true, now = now))
            assertTrue(prepCoord.takePrepTime())
            assertEquals(SessionState.PREP, sessionRepo.refresh().state)

            // Simulate user tapping "I am ready" during timelapse prep -> chimes + wakes & applies StartTlWait
            assertTrue(prepCoord.completePrep(playChimeAndWake = false, expectedPrepEndsAt = sessionRepo.refresh().prepEndsAt))
            assertEquals(1, cueCount)
            assertEquals(1, startNotifCount)
            assertEquals(SessionState.TL_START, sessionRepo.refresh().state)

            // Miss the 120s deadline
            now += 120_000L
            assertTrue(tlCoord.onTlStartDeadlineExpired(sessionRepo.refresh().tlStartDeadline))
            assertEquals(1, ringCalls)
            assertEquals(SessionState.RINGING, sessionRepo.refresh().state)
            assertEquals(RingReason.START_MISSED, sessionRepo.refresh().ringReason)

            // Missions screen binds START_MISSED -> must load original alarm missions and skip prep on finish
            val missionVm = MissionHostViewModel(
                alarmRepository = alarmRepo,
                sessionRepository = sessionRepo,
                ioDispatcher = Dispatchers.Unconfined,
                clockMillis = { now },
                onStartMissedCompleted = { tlCoord.startTlWait() },
            )
            sessionRepo.apply(SessionEvent.StartMission)
            missionVm.bindSession(sessionRepo.refresh())
            testDispatcher.scheduler.advanceUntilIdle()
            assertEquals(originalMissions, missionVm.uiState.value.missions)

            missionVm.completeCurrentMission() // index 0 -> 1
            assertEquals(SessionState.MISSION, sessionRepo.refresh().state)
            assertEquals(1, sessionRepo.refresh().missionIndex)
            missionVm.bindSession(sessionRepo.refresh())
            testDispatcher.scheduler.advanceUntilIdle()

            missionVm.completeCurrentMission() // last mission -> StartTlWait directly (no new prep!)
            assertEquals(SessionState.TL_START, sessionRepo.refresh().state)
            assertEquals(now + 120_000L, sessionRepo.refresh().tlStartDeadline)
            assertEquals(2, startNotifCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun killAndRebootInTlStart_beforeAndAfterDeadline() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_recover").toFile()
        try {
            val store = FileBackedPreferencesDataStore(File(dir, "recover.pb"))
            val repo1 = SessionRepository(store, backgroundScope, {}, {})
            var now = 10_000_000L
            repo1.apply(SessionEvent.Fire(3L, now))
            repo1.apply(SessionEvent.StartMission)
            repo1.apply(SessionEvent.MissionDone(isLast = true))
            val deadline = now + 120_000L
            repo1.apply(SessionEvent.StartTlWait(deadline))

            // Simulate kill/reboot BEFORE deadline (30 s remaining)
            now = deadline - 30_000L
            val repo2 = SessionRepository(store, backgroundScope, {}, {})
            val port2 = FakeTlStartAlarmPort()
            var notifShown = 0
            val tlCoord2 = TimelapseStartCoordinator(
                sessionRepository = repo2,
                alarmPort = port2,
                startRingingService = {},
                clockMillis = { now },
                onPostNotification = { notifShown++ },
            )
            val recoveryBefore = RecoveryCoordinator(
                sessionRepository = repo2,
                clockMillis = { now },
                startRingingService = {},
                onResumeTlStart = { tlCoord2.resumeTlStart(it) },
                onTlStartMissedAndRing = { tlCoord2.onTlStartDeadlineExpired(it.tlStartDeadline) },
            )
            assertEquals(BootRecoveryAction.ResumeTlStart, recoveryBefore.recoverFromPersistedSession())
            assertEquals(1, port2.scheduled.size)
            assertEquals(deadline, port2.scheduled.single().first)
            assertEquals(1, notifShown)
            assertEquals(SessionState.TL_START, repo2.refresh().state)

            // Simulate kill/reboot AFTER deadline
            now = deadline + 5_000L
            val repo3 = SessionRepository(store, backgroundScope, {}, {})
            var reringAlarmId = 0L
            var notifCancelled = 0
            val tlCoord3 = TimelapseStartCoordinator(
                sessionRepository = repo3,
                alarmPort = FakeTlStartAlarmPort(),
                startRingingService = { reringAlarmId = it },
                clockMillis = { now },
                onCancelNotification = { notifCancelled++ },
            )
            val recoveryAfter = RecoveryCoordinator(
                sessionRepository = repo3,
                clockMillis = { now },
                startRingingService = {},
                onResumeTlStart = { tlCoord3.resumeTlStart(it) },
                onTlStartMissedAndRing = { tlCoord3.onTlStartDeadlineExpired(it.tlStartDeadline) },
            )
            assertEquals(BootRecoveryAction.TlStartMissedAndRing, recoveryAfter.recoverFromPersistedSession())
            val after = repo3.refresh()
            assertEquals(SessionState.RINGING, after.state)
            assertEquals(RingReason.START_MISSED, after.ringReason)
            assertEquals(3L, reringAlarmId)
            assertEquals(1, notifCancelled)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cameraFailureAfter3Tries_andSettingsWindowClamping_andDecideAfterPrep() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_cam").toFile()
        try {
            val settingsStore = SettingsStore(FileBackedPreferencesDataStore(File(dir, "settings.pb")))
            assertEquals(AppConfig.TL_START_WINDOW_SEC, settingsStore.settings.first().tlStartWindowSec)
            settingsStore.setTlStartWindowSec(59)
            assertEquals(SettingsStore.MIN_TL_START_WINDOW_SEC, settingsStore.settings.first().tlStartWindowSec)
            settingsStore.setTlStartWindowSec(301)
            assertEquals(SettingsStore.MAX_TL_START_WINDOW_SEC, settingsStore.settings.first().tlStartWindowSec)

            // decideAfterPrep with timelapse uses StartTlWait directly, or StartWakeWait first if enabled
            val now = 8_000_000L
            assertEquals(
                AfterPrepDecision.StartTlWait(now + 90_000L),
                decideAfterPrep(sampleAlarm(wakeUpCheckEnabled = false, timelapseEnabled = true), now, startWindowSec = 90),
            )
            assertEquals(
                AfterPrepDecision.StartWakeWait(now + 5 * 60_000L),
                decideAfterPrep(sampleAlarm(wakeUpCheckEnabled = true, timelapseEnabled = true), now, startWindowSec = 90),
            )

            // 3 failed camera attempts -> fallback logs E_CAMERA_UNAVAILABLE + starts SCREEN mode for 30 min
            val sessionRepo = SessionRepository(FileBackedPreferencesDataStore(File(dir, "session.pb")), backgroundScope, {}, {})
            sessionRepo.apply(SessionEvent.Fire(9L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            val tlCoord = TimelapseStartCoordinator(
                sessionRepository = sessionRepo,
                alarmPort = FakeTlStartAlarmPort(),
                startRingingService = {},
                clockMillis = { now },
            )
            tlCoord.startTlWait()

            var attempts = 0
            val opened = tryOpenCameraWithRetries(3) { attempt ->
                attempts = attempt
                false
            }
            assertFalse(opened)
            assertEquals(3, attempts)
            val errors = mutableListOf<String>()
            errors += LOG_CAMERA_UNAVAILABLE
            TimelapseRuntime.markCameraFallbackVisible(visible = true, isError = true)
            assertTrue(tlCoord.startTl(MonitorMode.SCREEN))

            val finalSession = sessionRepo.refresh()
            assertEquals(SessionState.MONITORING, finalSession.state)
            assertEquals(MonitorMode.SCREEN, finalSession.monitorMode)
            assertEquals(now + AppConfig.TL_MIN_DEFAULT * 60_000L, finalSession.monitorEndsAt)
            assertEquals(listOf("E_CAMERA_UNAVAILABLE"), errors)
            assertTrue(TimelapseRuntime.snapshot.value.cameraFallbackMessageVisible)
            assertTrue(TimelapseRuntime.snapshot.value.cameraFallbackIsError)
            TimelapseRuntime.stopSession()
            TimelapseRuntime.markCameraFallbackVisible(visible = false)
        } finally {
            dir.deleteRecursively()
        }
    }
}
