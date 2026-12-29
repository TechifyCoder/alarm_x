package com.riseup.alarm.timelapse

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
import com.riseup.alarm.data.RiseupDatabase
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.data.validateAlarm
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.AlwaysAllowReliabilityGate
import com.riseup.alarm.engine.BootRecoveryAction
import com.riseup.alarm.engine.EMERGENCY_BEYOND_LIMIT_HOLD_MS
import com.riseup.alarm.engine.EmergencyHoldController
import com.riseup.alarm.engine.LOG_CAPTURE_LOST
import com.riseup.alarm.engine.MonitorAlarmPort
import com.riseup.alarm.engine.MonitorCoordinator
import com.riseup.alarm.engine.MonitorStateStore
import com.riseup.alarm.engine.RecoveryCoordinator
import com.riseup.alarm.engine.TimelapseStartAlarmPort
import com.riseup.alarm.engine.TimelapseStartCoordinator
import com.riseup.alarm.engine.decideBootRecovery
import com.riseup.alarm.engine.executeTimelapseEmergencyExit
import com.riseup.alarm.engine.formatTimeLeftHms
import com.riseup.alarm.engine.isCaptureLost
import com.riseup.alarm.engine.isTimelapseSessionActive
import com.riseup.alarm.engine.shouldAutoEndAt
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.EndReason
import com.riseup.alarm.session.MonitorMode
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.ui.edit.EditAlarmViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.ZoneOffset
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimelapseAutoStopAndEmergencyTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        TimelapseRuntime.stopSession()
    }

    @After
    fun tearDown() {
        TimelapseRuntime.stopSession()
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

    private class FakeMonitorAlarmPort : MonitorAlarmPort {
        val monitorEnds = mutableListOf<Long>()
        val relapses = mutableListOf<Long>()
        val captureLostChecks = mutableListOf<Long>()
        var cancelEndCount = 0
        var cancelRelapseCount = 0
        var cancelCaptureLostCount = 0

        override fun scheduleMonitorEnd(monitorEndsAtMillis: Long, alarmId: Long) {
            monitorEnds += monitorEndsAtMillis
        }
        override fun cancelMonitorEnd() {
            cancelEndCount++
        }
        override fun scheduleRelapse(triggerAtMillis: Long, alarmId: Long) {
            relapses += triggerAtMillis
        }
        override fun cancelRelapse() {
            cancelRelapseCount++
        }
        override fun scheduleCaptureLostCheck(triggerAtMillis: Long, alarmId: Long) {
            captureLostChecks += triggerAtMillis
        }
        override fun cancelCaptureLostCheck() {
            cancelCaptureLostCount++
        }
    }

    private class FakeTlStartPort : TimelapseStartAlarmPort {
        override fun scheduleTlStartDeadline(deadlineMillis: Long, alarmId: Long) = Unit
        override fun cancelTlStartDeadline() = Unit
    }

    private fun baseAlarm(
        id: Long = 1L,
        timelapseMinutes: Int = 30,
        timelapseEnabled: Boolean = true,
    ): Alarm = Alarm(
        id = id,
        hour = 6,
        minute = 0,
        repeatDaysMask = 0,
        label = "Study",
        enabled = true,
        missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1))),
        prepMinutes = 10,
        awakeMonitorEnabled = true,
        timelapseEnabled = timelapseEnabled,
        timelapseMinutes = timelapseMinutes,
        createdAt = 1_000L,
    )

    @Test
    fun timelapseMinutes_validation29_30_240_241_stepperAndMigration3To4() = runTest(testDispatcher) {
        assertEquals(AlarmValidationError.E_TL_RANGE, validateAlarm(baseAlarm(timelapseMinutes = 29)))
        assertNull(validateAlarm(baseAlarm(timelapseMinutes = 30)))
        assertNull(validateAlarm(baseAlarm(timelapseMinutes = 240)))
        assertEquals(AlarmValidationError.E_TL_RANGE, validateAlarm(baseAlarm(timelapseMinutes = 241)))

        val dao = FakeAlarmDao(listOf(baseAlarm(id = 4L, timelapseMinutes = 30)))
        val vm = EditAlarmViewModel(
            alarmId = 4L,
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
        assertEquals(30, vm.uiState.value.draft?.timelapseMinutes)
        vm.setTimelapseMinutes(30 + AppConfig.TL_STEP_MINUTES)
        assertEquals(35, vm.uiState.value.draft?.timelapseMinutes)
        vm.setTimelapseMinutes(250)
        assertEquals(240, vm.uiState.value.draft?.timelapseMinutes)
        vm.setTimelapseMinutes(20)
        assertEquals(30, vm.uiState.value.draft?.timelapseMinutes)

        // Schema v4 verification
        val root = resolveRepoRoot()
        val schemaV4File = File(root, "app/schemas/com.riseup.alarm.data.RiseupDatabase/4.json")
        assertTrue("Expected exported schema v4 at $schemaV4File", schemaV4File.exists())
        val schema = Json.parseToJsonElement(schemaV4File.readText()).jsonObject
        val db = schema["database"]!!.jsonObject
        assertEquals("4", db["version"]!!.jsonPrimitive.content)
        val fields = db["entities"]!!.jsonArray[0].jsonObject["fields"]!!.jsonArray
            .associateBy { it.jsonObject["columnName"]!!.jsonPrimitive.content }
        val tlMinField = fields["timelapseMinutes"]?.jsonObject
        assertNotNull(tlMinField)
        assertEquals("INTEGER", tlMinField!!["affinity"]!!.jsonPrimitive.content)
        assertEquals("30", tlMinField["defaultValue"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("ALTER TABLE `alarms` ADD COLUMN `timelapseMinutes` INTEGER NOT NULL DEFAULT 30"),
            RiseupDatabase.MIGRATION_3_4_STATEMENTS,
        )
    }

    @Test
    fun startCoordinator_usesAlarmTimelapseMinutes_andAutoEndAt3959999Vs4000000() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_auto_end").toFile()
        try {
            val sessionRepo = SessionRepository(FileBackedPreferencesDataStore(File(dir, "s.pb")), backgroundScope, {}, {})
            val stateStore = MonitorStateStore(FileBackedPreferencesDataStore(File(dir, "m.pb")))
            val alarmPort = FakeMonitorAlarmPort()
            val alarms = mapOf(2L to baseAlarm(id = 2L, timelapseMinutes = 40))

            var now = 1_766_286_000_000L // exact base timestamp
            var completedHookSession: AlarmSession? = null
            var encodeStartedFor: String? = null
            var stopCaptureCalls = 0

            val monitorCoord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = alarmPort,
                startMonitorService = {},
                startRingingService = {},
                clockMillis = { now },
                onMonitorCompletedHook = { completed ->
                    if (completed.monitorMode == MonitorMode.STAND) {
                        stopCaptureCalls++
                        encodeStartedFor = "tl_session_2"
                    }
                    completedHookSession = completed
                },
            )
            val tlCoord = TimelapseStartCoordinator(
                sessionRepository = sessionRepo,
                alarmPort = FakeTlStartPort(),
                startRingingService = {},
                onMonitorStarted = { s, e, id -> monitorCoord.onMonitorStarted(s, e, id) },
                clockMillis = { now },
                alarmTimelapseMinutesProvider = { alarmId -> alarms[alarmId]?.timelapseMinutes ?: 30 },
            )

            sessionRepo.apply(SessionEvent.Fire(2L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(tlCoord.startTlWait())
            assertTrue(tlCoord.startTl(MonitorMode.STAND))

            val started = sessionRepo.refresh()
            val expectedEndsAt = now + 40 * 60_000L
            assertEquals(SessionState.MONITORING, started.state)
            assertEquals(MonitorMode.STAND, started.monitorMode)
            assertEquals(expectedEndsAt, started.monitorEndsAt)
            assertEquals("0:40:00", formatTimeLeftHms(started.monitorEndsAt - now))
            assertEquals("1:30:00", formatTimeLeftHms(90 * 60_000L))
            val expectedUntil = formatTimelapseEndClock(started.monitorEndsAt, ZoneOffset.UTC, is24Hour = true)
            assertTrue(expectedUntil.matches(Regex("""\d{2}:\d{2}""")))

            // 39:59.999 -> still recording
            now = expectedEndsAt - 1L
            assertFalse(shouldAutoEndAt(started.monitorEndsAt, now))
            assertEquals("0:00:01", formatTimeLeftHms(started.monitorEndsAt - now))
            assertEquals(SessionState.MONITORING, sessionRepo.refresh().state)

            // 40:00.000 -> auto ends cleanly & triggers encoding
            now = expectedEndsAt
            assertTrue(shouldAutoEndAt(started.monitorEndsAt, now))
            assertTrue(monitorCoord.onMonitorEndFired(started.monitorEndsAt))

            val completed = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, completed.state)
            assertEquals(EndReason.DONE, completed.endReason)
            assertEquals(MonitorMode.STAND, completedHookSession?.monitorMode)
            assertEquals(1, stopCaptureCalls)
            assertEquals("tl_session_2", encodeStartedFor)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun captureLost_afterKillTriggersRelapseIn60s_noRelapseWhileHeatPaused_resumesStandSameEndsAt() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_cap_lost").toFile()
        try {
            val sessionRepo = SessionRepository(FileBackedPreferencesDataStore(File(dir, "s.pb")), backgroundScope, {}, {})
            val stateStore = MonitorStateStore(FileBackedPreferencesDataStore(File(dir, "m.pb")))
            val alarmPort = FakeMonitorAlarmPort()
            var now = 2_000_000L
            val endsAt = now + 45 * 60_000L
            var ringCalls = 0
            var stopCalls = 0
            val errors = mutableListOf<String>()
            var enterStandCount = 0

            val monitorCoord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = alarmPort,
                startMonitorService = {},
                startRingingService = { ringCalls++ },
                clockMillis = { now },
                onMonitorEnteredHook = { _, _ ->
                    if (sessionRepo.session.value.monitorMode == MonitorMode.STAND) {
                        enterStandCount++
                    }
                },
                onStopCapture = { stopCalls++ },
                logError = { errors += it },
            )

            sessionRepo.apply(SessionEvent.Fire(8L, now))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(endsAt, mode = MonitorMode.STAND))
            monitorCoord.onMonitorStarted(now, endsAt, 8L)
            monitorCoord.onStandCaptureStarted(sessionId = "tl_cap_8", useFront = false, nowMillis = now)

            // Frame saved at +10s
            now = 2_010_000L
            monitorCoord.onStandFrameSaved(nowMillis = now, scheduleAlarm = true)

            // Paused for heat at +15s -> even 120s later, NO relapse
            now = 2_015_000L
            monitorCoord.onStandPauseChanged(paused = true, nowMillis = now)
            now = 2_135_000L
            assertFalse(monitorCoord.evaluateCaptureLost(now))
            assertEquals(0, ringCalls)

            // Heat recovers at 2_135_000L (gives fresh 60s window), then capture service killed (no frames!)
            monitorCoord.onStandPauseChanged(paused = false, nowMillis = now)
            assertTrue(isCaptureLost(lastFrameAtMillis = 2_135_000L, nowMillis = 2_195_000L, isPaused = false))
            assertFalse(isCaptureLost(lastFrameAtMillis = 2_135_000L, nowMillis = 2_194_999L, isPaused = false))

            // 59.999 s after resume -> still no relapse
            now = 2_194_999L
            assertFalse(monitorCoord.evaluateCaptureLost(now))

            // 60.000 s without frames -> E_CAPTURE_LOST relapse
            now = 2_195_000L
            assertTrue(monitorCoord.evaluateCaptureLost(now))
            assertEquals(listOf(LOG_CAPTURE_LOST), errors)
            assertEquals(1, ringCalls)
            assertEquals(1, stopCalls)
            val ringing = sessionRepo.refresh()
            assertEquals(SessionState.RINGING, ringing.state)
            assertEquals(RingReason.RELAPSE, ringing.ringReason)

            // Finish relapse mission -> returns to STAND with the exact SAME monitorEndsAt and saved camera/session
            now = 2_210_000L
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            assertTrue(monitorCoord.returnFromRelapseMissionToMonitoring())
            val resumed = sessionRepo.refresh()
            assertEquals(SessionState.MONITORING, resumed.state)
            assertEquals(MonitorMode.STAND, resumed.monitorMode)
            assertEquals(endsAt, resumed.monitorEndsAt)
            assertEquals(2, enterStandCount)
            assertEquals("tl_cap_8", stateStore.current().savedTimelapseSessionId)
            assertFalse(stateStore.current().savedTimelapseUseFront)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rebootDuringStand_interruptedFlowWorks() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_tl_reboot").toFile()
        try {
            val sessionStore = FileBackedPreferencesDataStore(File(dir, "s.pb"))
            val repo1 = SessionRepository(sessionStore, backgroundScope, {}, {})
            val stateStore = MonitorStateStore(FileBackedPreferencesDataStore(File(dir, "m.pb")))
            val now = 3_000_000L
            repo1.apply(SessionEvent.Fire(11L, now))
            repo1.apply(SessionEvent.StartMission)
            repo1.apply(SessionEvent.MissionDone(isLast = true))
            repo1.apply(SessionEvent.StartMonitor(now + 1_800_000L, mode = MonitorMode.STAND))

            val repo2 = SessionRepository(sessionStore, backgroundScope, {}, {})
            val persisted = repo2.refresh()
            assertEquals(BootRecoveryAction.InterruptAndRelapse, decideBootRecovery(persisted, now + 60_000L))

            var ringCalls = 0
            var stopCalls = 0
            val monitorCoord = MonitorCoordinator(
                sessionRepository = repo2,
                monitorStateStore = stateStore,
                monitorAlarmPort = FakeMonitorAlarmPort(),
                startMonitorService = {},
                startRingingService = { ringCalls++ },
                clockMillis = { now + 60_000L },
                onStopCapture = { stopCalls++ },
            )
            val recovery = RecoveryCoordinator(
                sessionRepository = repo2,
                clockMillis = { now + 60_000L },
                startRingingService = {},
                onInterruptAndRelapse = { monitorCoord.handleBootInterruptAndRelapse(it) },
            )
            assertEquals(BootRecoveryAction.InterruptAndRelapse, recovery.recoverFromPersistedSession())
            assertEquals(SessionState.RINGING, repo2.refresh().state)
            assertEquals(1, ringCalls)
            assertEquals(1, stopCalls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hiddenEmergencyExit_visibility_60sHold_passesAndPartialEncode() = runTest(testDispatcher) {
        assertFalse(isTimelapseSessionActive(AlarmSession(state = SessionState.IDLE)))
        assertFalse(isTimelapseSessionActive(AlarmSession(state = SessionState.RINGING)))
        assertFalse(isTimelapseSessionActive(AlarmSession(state = SessionState.MONITORING, monitorMode = MonitorMode.SCREEN)))
        assertFalse(isTimelapseSessionActive(AlarmSession(state = SessionState.COMPLETED)))
        assertTrue(isTimelapseSessionActive(AlarmSession(state = SessionState.MONITORING, monitorMode = MonitorMode.STAND)))

        // 59.9 s does nothing; release resets; 60.0 s completes
        var elapsed = 10_000L
        val hold = EmergencyHoldController(
            requiredHoldMs = EMERGENCY_BEYOND_LIMIT_HOLD_MS,
            elapsedClockMs = { elapsed },
        )
        hold.startHold()
        elapsed += 59_900L
        assertFalse(hold.tick())
        assertFalse(hold.completed)
        hold.release()
        assertEquals(0f, hold.progress)

        hold.startHold()
        elapsed += 60_000L
        assertTrue(hold.tick())
        assertTrue(hold.completed)

        val dir = Files.createTempDirectory("riseup_tl_em_exit").toFile()
        try {
            val filesDir = File(dir, "files").apply { mkdirs() }
            val cacheDir = File(dir, "cache").apply { mkdirs() }
            val settingsStore = SettingsStore(FileBackedPreferencesDataStore(File(dir, "settings.pb")))
            val sessionRepo = SessionRepository(FileBackedPreferencesDataStore(File(dir, "s.pb")), backgroundScope, {}, {})
            val stateStore = MonitorStateStore(FileBackedPreferencesDataStore(File(dir, "m.pb")))
            val alarmPort = FakeMonitorAlarmPort()
            val monitorCoord = MonitorCoordinator(
                sessionRepository = sessionRepo,
                monitorStateStore = stateStore,
                monitorAlarmPort = alarmPort,
                startMonitorService = {},
                startRingingService = {},
            )

            val sid = "tl_partial"
            val sessionDir = File(filesDir, "timelapse/$sid").apply { mkdirs() }
            val jpegBytes = ByteArray(64) { 1 }
            File(sessionDir, formatFrameFilename(1)).writeBytes(jpegBytes)
            File(sessionDir, formatFrameFilename(2)).writeBytes(jpegBytes)
            File(sessionDir, formatFrameFilename(3)).writeBytes(jpegBytes)

            // 1. With emergency passes available -> consumes 1 pass, beyondLimit = false, creates partial video
            sessionRepo.apply(SessionEvent.Fire(5L, 1_000L))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(2_000_000L, mode = MonitorMode.STAND))

            var stoppedCapture = 0
            var encodeTriggerSid: String? = null
            val outSid = executeTimelapseEmergencyExit(
                settingsStore = settingsStore,
                sessionRepository = sessionRepo,
                abortMonitor = { monitorCoord.abortMonitorForEmergency() },
                stopCapture = { stoppedCapture++ },
                resolveSessionId = { sid },
                hasFramesForSession = { id -> scanFrameFiles(File(filesDir, "timelapse/$id")).isNotEmpty() },
                startEncode = { id -> encodeTriggerSid = id },
                monthKey = "2026-12",
            )
            assertEquals(sid, outSid)
            assertEquals(1, stoppedCapture)
            assertEquals(sid, encodeTriggerSid)
            assertEquals(1, alarmPort.cancelEndCount)
            assertEquals(1, alarmPort.cancelCaptureLostCount)
            val afterExit1 = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, afterExit1.state)
            assertEquals(EndReason.EMERGENCY, afterExit1.endReason)
            assertFalse(afterExit1.emergencyBeyondLimit)
            assertEquals(1, settingsStore.settings.first().emergencyUsedThisMonth)

            // Verify partial video pipeline succeeds with the 3 frames saved so far
            val backend = TestEncodeBackend()
            val encodeOutcome = runTimelapseEncodePipeline(
                filesDir = filesDir,
                cacheDir = cacheDir,
                sessionId = sid,
                keepOriginalFrames = true,
                backend = backend,
            )
            assertTrue(encodeOutcome is TimelapseEncodeOutcome.Succeeded)
            assertEquals(3, (encodeOutcome as TimelapseEncodeOutcome.Succeeded).encodedFrames)

            // 2. With 0 passes left -> sets beyondLimit = true (streak resets)
            settingsStore.setEmergencyPassesPerMonth(0)
            sessionRepo.apply(SessionEvent.Fire(6L, 5_000L))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(2_000_000L, mode = MonitorMode.STAND))

            executeTimelapseEmergencyExit(
                settingsStore = settingsStore,
                sessionRepository = sessionRepo,
                abortMonitor = { monitorCoord.abortMonitorForEmergency() },
                stopCapture = {},
                resolveSessionId = { "" },
                hasFramesForSession = { false },
                startEncode = {},
                monthKey = "2026-12",
            )
            val afterExit2 = sessionRepo.refresh()
            assertEquals(SessionState.COMPLETED, afterExit2.state)
            assertEquals(EndReason.EMERGENCY, afterExit2.endReason)
            assertTrue(afterExit2.emergencyBeyondLimit)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun noEarlyStopStringsOrButtonsOrNotificationActionsExist() {
        val root = resolveRepoRoot()
        val mainDir = File(root, "app/src/main")
        val forbidden = listOf("Stop timelapse", "Finish timelapse", "Stop recording")
        val matches = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .forEach { file ->
                val text = file.readText()
                for (phrase in forbidden) {
                    if (text.contains(phrase, ignoreCase = true)) {
                        matches += "${file.relativeTo(root).path}:$phrase"
                    }
                }
            }
        assertEquals(emptyList<String>(), matches)

        val standUi = File(root, "app/src/main/kotlin/com/riseup/alarm/ui/ringing/StudyStandScreen.kt").readText()
        assertTrue(standUi.contains("BackHandler"))
        assertFalse(standUi.contains("EmergencyTextButton"))
        assertFalse(standUi.contains("EmergencyExit"))
        assertFalse(standUi.contains("stopCapture"))
        assertFalse(standUi.contains("stop_stop"))

        val serviceSource = File(root, "app/src/main/kotlin/com/riseup/alarm/timelapse/TimelapseService.kt").readText()
        assertFalse(serviceSource.contains(".addAction("))
        assertFalse(serviceSource.contains("SetMonitorMode"))
    }

    private class TestEncodeBackend : TimelapseEncodeBackend {
        override fun probeImageDimensions(file: File): Pair<Int, Int>? = 320 to 180
        override fun decodeFrame(file: File): EncodedBitmapHandle? = object : EncodedBitmapHandle {
            override val width: Int = 320
            override val height: Int = 180
            override fun recycle() = Unit
        }
        override fun openSession(outputFile: File, width: Int, height: Int, bitrateBps: Int): FrameEncodeSession =
            object : FrameEncodeSession {
                private val out = ByteArrayOutputStream()
                override fun submitFrame(bitmap: EncodedBitmapHandle, presentationTimeUs: Long) {
                    out.write(1)
                }
                override fun finish() {
                    outputFile.writeBytes(out.toByteArray() + ByteArray(32) { 7 })
                }
                override fun abort() = Unit
            }
        override fun verifyDurationMs(outputFile: File): Long = 100L
        override fun publishVideo(
            cacheFile: File,
            displayName: String,
            isCancelled: () -> Boolean,
        ): PublishedVideoResult = PublishedVideoResult(
            uriString = "file://${cacheFile.absolutePath}",
            savedFilePath = cacheFile.absolutePath,
        )
        override fun cleanupPendingGalleryRows() = Unit
    }

    private fun resolveRepoRoot(): File {
        val cwd = File(".").canonicalFile
        return when {
            File(cwd, "app/src/main/assets/version_history.json").exists() -> cwd
            File(cwd.parentFile, "app/src/main/assets/version_history.json").exists() -> cwd.parentFile
            else -> error("Could not locate repo root from $cwd")
        }
    }
}
