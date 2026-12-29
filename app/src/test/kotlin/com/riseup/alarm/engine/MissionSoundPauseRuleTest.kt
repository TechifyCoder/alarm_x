package com.riseup.alarm.engine

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.missions.MathsMissionController
import com.riseup.alarm.missions.MathsProgress
import com.riseup.alarm.missions.MissionHostViewModel
import com.riseup.alarm.missions.SpotRunningController
import com.riseup.alarm.missions.SpotStepSource
import com.riseup.alarm.missions.SquatsMissionController
import com.riseup.alarm.missions.SquatsProgress
import com.riseup.alarm.missions.StraightRunningController
import com.riseup.alarm.missions.decodeMathsProgress
import com.riseup.alarm.missions.encodeSquatsProgress
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.session.reduce
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MissionSoundPauseRuleTest {

    private val testDispatcher = StandardTestDispatcher()

    private class Harness(timeoutSec: Int = 40) {
        val muteHistory = mutableListOf<Boolean>()
        val persistedTouches = mutableListOf<Long>()
        val scheduledAlarms = mutableListOf<Long>()
        val logs = mutableListOf<String>()
        var vibrateCount = 0
        var lastUiDeadline = 0L
        var lastUiMuted = false
        var lastUiTimedOut = false

        val engine = MissionSoundTimerEngine(
            timeoutSec = timeoutSec,
            onMuteChange = { muteHistory += it },
            onVibrateTimeout = { vibrateCount++ },
            onScheduleBackupAlarm = { scheduledAlarms += it },
            onCancelBackupAlarm = { },
            onPersistTouch = { persistedTouches += it },
            onUpdateUi = { deadlineMs, _, muted, timedOut ->
                lastUiDeadline = deadlineMs
                lastUiMuted = muted
                lastUiTimedOut = timedOut
            },
            onLog = { level, msg -> logs += "$level/$msg" },
        )
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        MissionActivityClock.reset()
    }

    @After
    fun tearDown() {
        MissionActivityClock.reset()
        Dispatchers.resetMain()
    }

    @Test
    fun boundaryActions_at39999ms_40000msInsideAnd40001msTimedOut() {
        val start = 1_000_000L

        // Case 1: action at 39.999 s (inside)
        val h1 = Harness(40)
        h1.engine.startOnMissionEnter(start, start, start)
        assertTrue(h1.engine.currentMuted)
        assertFalse(h1.engine.evaluateTick(start + 39_999L, start, start))
        h1.engine.onTouch(start + 39_999L, start)
        assertTrue(h1.engine.currentMuted)
        assertEquals(start + 79_999L, h1.engine.currentDeadlineMs)
        assertEquals(0, h1.vibrateCount)
        assertTrue(h1.logs.none { it.contains(LOG_MISSION_TIMEOUT_SOUND) })

        // Case 2: action at 40.000 s (inclusive boundary, inside)
        val h2 = Harness(40)
        h2.engine.startOnMissionEnter(start, start, start)
        assertFalse(h2.engine.evaluateTick(start + 40_000L, start, start))
        h2.engine.onTouch(start + 40_000L, start)
        assertTrue(h2.engine.currentMuted)
        assertEquals(start + 80_000L, h2.engine.currentDeadlineMs)
        assertEquals(0, h2.vibrateCount)
        assertTrue(h2.logs.none { it.contains(LOG_MISSION_TIMEOUT_SOUND) })

        // Case 3: 40.001 s -> sound returns, then next action pauses again
        val h3 = Harness(40)
        h3.engine.startOnMissionEnter(start, start, start)
        assertTrue(h3.engine.evaluateTick(start + 40_001L, start, start))
        assertFalse(h3.engine.currentMuted)
        assertTrue(h3.lastUiTimedOut)
        assertEquals(1, h3.vibrateCount)
        assertEquals(listOf("W/$LOG_MISSION_TIMEOUT_SOUND"), h3.logs)

        // Repeated ticks while untouched do not double-trigger timeout
        assertFalse(h3.engine.evaluateTick(start + 41_000L, start, start))
        assertEquals(1, h3.vibrateCount)

        // Next action after sound returned pauses again
        h3.engine.onTouch(start + 41_000L, start)
        assertTrue(h3.engine.currentMuted)
        assertFalse(h3.lastUiTimedOut)
        assertEquals(start + 81_000L, h3.engine.currentDeadlineMs)
        assertEquals(listOf("W/$LOG_MISSION_TIMEOUT_SOUND", "I/$LOG_SOUND_PAUSED_AGAIN"), h3.logs)
        assertEquals(listOf(true, false, true), h3.muteHistory)
    }

    @Test
    fun tapsEvery39sFor10Minutes_soundNeverReturns_thenStop41sReturnsAndNextTapPauses() {
        var now = 2_000_000L
        var persistedProgressAt = now
        val h = Harness(40)
        h.engine.startOnMissionEnter(now, persistedProgressAt, now)

        // 10 minutes = 600 s; tap every 39 s while ticking every 1 s
        var nextTapAt = now + 39_000L
        val endTenMinutes = now + 600_000L
        while (now < endTenMinutes) {
            now += 1_000L
            if (now == nextTapAt) {
                h.engine.onTouch(now, persistedProgressAt)
                persistedProgressAt = h.persistedTouches.lastOrNull() ?: persistedProgressAt
                nextTapAt += 39_000L
            }
            assertFalse(
                "Sound should never return at $now",
                h.engine.evaluateTick(now, persistedProgressAt, now.coerceAtMost(nextTapAt - 39_000L)),
            )
            assertTrue(h.engine.currentMuted)
        }
        assertEquals(listOf(true), h.muteHistory)
        assertEquals(0, h.vibrateCount)
        assertTrue(h.logs.isEmpty())

        // Wait 41 s from last tap without touching
        val lastTap = nextTapAt - 39_000L
        val at41s = lastTap + 41_000L
        assertTrue(h.engine.evaluateTick(at41s, persistedProgressAt, lastTap))
        assertFalse(h.engine.currentMuted)
        assertEquals(1, h.vibrateCount)
        assertTrue(h.logs.contains("W/$LOG_MISSION_TIMEOUT_SOUND"))

        // Tap at 41 s pauses again
        h.engine.onTouch(at41s, persistedProgressAt)
        assertTrue(h.engine.currentMuted)
        assertTrue(h.logs.contains("I/$LOG_SOUND_PAUSED_AGAIN"))
    }

    @Test
    fun progressKeptAfterTimeout_andRunningStepsAndSquatRepsKeepSoundPaused() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_pause_progress").toFile()
        try {
            val ds = FileBackedPreferencesDataStore(File(dir, "session.json"))
            val sessionRepo = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            val dao = FakePauseAlarmDao()
            val alarmId = dao.insert(
                Alarm(
                    id = 10L,
                    hour = 6,
                    minute = 30,
                    missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 3))),
                    missionTimeoutSec = 40,
                    createdAt = 1L,
                ),
            )
            var now = 5_000_000L
            sessionRepo.apply(SessionEvent.Fire(alarmId, now))
            sessionRepo.apply(SessionEvent.StartMissionAt(now, usedMute = true))

            val vm = MissionHostViewModel(
                alarmRepository = AlarmRepository(dao),
                sessionRepository = sessionRepo,
                ioDispatcher = testDispatcher,
                clockMillis = { now },
            )
            vm.bindSession(sessionRepo.refresh())
            advanceUntilIdle()

            val maths = MathsMissionController(
                config = MissionConfig.Maths(MathsDifficulty.EASY, 3),
                startProgressJson = "",
                onProgress = { json -> vm.onProgress(json) },
                onComplete = { vm.onComplete() },
                clockMillis = { now },
                random = Random(7L),
            )
            advanceUntilIdle()

            // Solve 1 of 3 at +10 s
            now += 10_000L
            maths.state.value.problem.answer.toString().forEach { maths.onDigit(it) }
            assertTrue(maths.onSubmit())
            advanceUntilIdle()
            assertEquals(1, maths.state.value.solved)
            val savedBeforeTimeout = sessionRepo.refresh()
            assertEquals(1, decodeMathsProgress(savedBeforeTimeout.missionProgressJson)?.solved)

            // Timeout at +40.001 s -> sound returns, Maths solved count stays 1
            val h = Harness(40)
            h.engine.startOnMissionEnter(5_000_000L, savedBeforeTimeout.missionLastProgressAt, now)
            assertTrue(h.engine.evaluateTick(now + 40_001L, savedBeforeTimeout.missionLastProgressAt, now))
            assertFalse(h.engine.currentMuted)
            assertEquals(1, maths.state.value.solved)
            assertEquals(1, decodeMathsProgress(sessionRepo.refresh().missionProgressJson)?.solved)

            // Solve remaining 2 problems -> completes mission
            now += 41_000L
            h.engine.onTouch(now, savedBeforeTimeout.missionLastProgressAt)
            assertTrue(h.engine.currentMuted)
            maths.onSubmitCooldownElapsed()
            maths.state.value.problem.answer.toString().forEach { maths.onDigit(it) }
            assertTrue(maths.onSubmit())
            now += 500L
            maths.onSubmitCooldownElapsed()
            maths.state.value.problem.answer.toString().forEach { maths.onDigit(it) }
            assertTrue(maths.onSubmit())
            advanceUntilIdle()
            assertEquals(SessionState.MISSIONS_DONE, sessionRepo.refresh().state)

            // Spot running steps keep sound paused even between 5-step milestone saves
            MissionActivityClock.reset()
            var spotNow = 10_000_000L
            val spot = SpotRunningController(
                config = MissionConfig.Running(RunningMode.SPOT, targetMeters = 50, targetSteps = 80),
                startProgressJson = "",
                devConfig = DevConfig(),
                stepSource = SpotStepSource.STEP_DETECTOR,
                onProgress = {},
                onComplete = {},
                clockMillis = { spotNow },
                enableLocalIdleReset = false,
            )
            spot.onGravitySample(0f, 9.81f, 0f)
            val spotHarness = Harness(40)
            spotHarness.engine.startOnMissionEnter(spotNow, spotNow, spotNow)
            // Take 1 accepted step at +30 s -> extends deadline to +70 s
            spotNow += 30_000L
            spot.onGyroSample(spotNow, 0f, 0.2f, 0f)
            spot.onLinearAccelSample(spotNow, 0f, 1.8f, 0f)
            spot.onStepDetectorEvent(spotNow)
            spot.onLinearAccelSample(spotNow + 200L, 0f, 1.8f, 0f)
            spotNow += 310L
            spot.tick(spotNow)
            assertEquals(spotNow, MissionActivityClock.lastTouchMillis)
            spotHarness.engine.onTouch(MissionActivityClock.lastTouchMillis, 10_000_000L)
            assertFalse(spotHarness.engine.evaluateTick(10_055_000L, 10_000_000L, MissionActivityClock.lastTouchMillis))
            assertTrue(spotHarness.engine.currentMuted)

            // Straight running step keeps sound paused
            MissionActivityClock.reset()
            var straightNow = 20_000_000L
            val straight = StraightRunningController(
                config = MissionConfig.Running(RunningMode.STRAIGHT, targetMeters = 50, targetSteps = 80),
                startProgressJson = "",
                stepSource = SpotStepSource.STEP_DETECTOR,
                onProgress = {},
                onComplete = {},
                clockMillis = { straightNow },
                enableLocalIdleReset = false,
            )
            straight.onGravitySample(0f, 9.81f, 0f)
            straight.onRotationSample(0f, 0f, 3)
            straightNow += 25_000L
            straight.onGyroSample(straightNow, 0f, 0.1f, 0f)
            straight.onLinearAccelSample(straightNow, 0f, 1.9f, 0f)
            straight.onStepDetectorEvent(straightNow)
            straight.onLinearAccelSample(straightNow + 200L, 0f, 1.9f, 0f)
            straightNow += 310L
            straight.tick(straightNow)
            assertEquals(straightNow, MissionActivityClock.lastTouchMillis)

            // Squat accepted rep keeps sound paused
            MissionActivityClock.reset()
            var squatNow = 30_000_000L
            val squats = SquatsMissionController(
                config = MissionConfig.Squats(reps = 5),
                startProgressJson = encodeSquatsProgress(SquatsProgress(reps = 1, calibrated = true, threshold = 1.5f)),
                onProgress = {},
                onComplete = {},
                clockMillis = { squatNow },
            )
            val traceStart = squatNow + 30_000L
            val repSamples = listOf(
                0L to -2.2f, 300L to -2.4f, 500L to -0.5f,
                700L to 2.2f, 900L to 2.4f, 1_100L to 0.5f,
                1_300L to -2.2f, 1_500L to -2.4f, 1_700L to -0.5f,
            )
            repSamples.forEach { (offset, av) ->
                squatNow = traceStart + offset
                squats.onSensorSample(tMs = squatNow, aVertical = av, gyroMag = 0.2f, tiltDeg = 5f)
            }
            assertEquals(2, squats.state.value.completedReps)
            assertEquals(squatNow, MissionActivityClock.lastTouchMillis)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun lockAt30s_andProcessKillAt30sVs50s_restoresCorrectMutedState() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_pause_kill").toFile()
        try {
            val ds = FileBackedPreferencesDataStore(File(dir, "session.json"))
            val repo1 = SessionRepository(ds, backgroundScope, logInfo = {}, logError = {})
            val t0 = 8_000_000L
            repo1.apply(SessionEvent.Fire(1L, t0))
            repo1.apply(SessionEvent.StartMissionAt(t0, usedMute = true))

            // Touch at +2 s (< 5 s throttle) is NOT persisted, touch at +6 s (>= 5 s) IS persisted
            val h1 = Harness(40)
            h1.engine.startOnMissionEnter(t0, t0, t0)
            h1.engine.onTouch(t0 + 2_000L, t0)
            assertTrue(h1.persistedTouches.isEmpty())
            h1.engine.onTouch(t0 + 6_000L, t0)
            assertEquals(listOf(t0 + 6_000L), h1.persistedTouches)
            repo1.apply(SessionEvent.MissionTouch(t0 + 6_000L))

            // Simulate locking phone at 30 s (no more touches); deadline is t0 + 46 s -> returns at 46.001 s
            assertFalse(h1.engine.evaluateTick(t0 + 36_000L, t0 + 6_000L, t0 + 6_000L))
            assertTrue(h1.engine.currentMuted)
            assertTrue(h1.engine.evaluateTick(t0 + 46_001L, t0 + 6_000L, t0 + 6_000L))
            assertFalse(h1.engine.currentMuted)

            // Fresh DataStore simulating StartMission at t1 with NO touches afterwards
            val killFile = File(dir, "session_kill.json")
            val ds2 = FileBackedPreferencesDataStore(killFile)
            val repoBeforeKill = SessionRepository(ds2, backgroundScope, logInfo = {}, logError = {})
            val t1 = 9_000_000L
            repoBeforeKill.apply(SessionEvent.Fire(2L, t1))
            repoBeforeKill.apply(SessionEvent.StartMissionAt(t1, usedMute = true))
            MissionActivityClock.reset()

            // Process kill + restart at 30 s -> still paused until 40 s
            val dsAt30s = FileBackedPreferencesDataStore(killFile)
            val repoAt30s = SessionRepository(dsAt30s, backgroundScope, logInfo = {}, logError = {})
            val sessionAt30s = repoAt30s.refresh()
            val h30 = Harness(40)
            val mutedAt30s = h30.engine.restoreOnServiceStart(
                nowMs = t1 + 30_000L,
                persistedLastProgressAt = sessionAt30s.missionLastProgressAt,
                lastTouchMillis = MissionActivityClock.lastTouchMillis,
            )
            assertTrue(mutedAt30s)
            assertFalse(h30.engine.evaluateTick(t1 + 40_000L, sessionAt30s.missionLastProgressAt, 0L))
            assertTrue(h30.engine.evaluateTick(t1 + 40_001L, sessionAt30s.missionLastProgressAt, 0L))
            assertFalse(h30.engine.currentMuted)

            // Process kill + restart at 50 s -> playing immediately after restart
            val dsAt50s = FileBackedPreferencesDataStore(killFile)
            val repoAt50s = SessionRepository(dsAt50s, backgroundScope, logInfo = {}, logError = {})
            val sessionAt50s = repoAt50s.refresh()
            val h50 = Harness(40)
            val mutedAt50s = h50.engine.restoreOnServiceStart(
                nowMs = t1 + 50_000L,
                persistedLastProgressAt = sessionAt50s.missionLastProgressAt,
                lastTouchMillis = MissionActivityClock.lastTouchMillis,
            )
            assertFalse(mutedAt50s)
            assertTrue(h50.lastUiTimedOut)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun limits20And120_andRelapseWakeCheck40s_andCountdownSeconds() {
        val base = 500_000L

        val h20 = Harness(20)
        h20.engine.startOnMissionEnter(base, base, base)
        assertFalse(h20.engine.evaluateTick(base + 20_000L, base, base))
        assertTrue(h20.engine.evaluateTick(base + 20_001L, base, base))

        val h120 = Harness(120)
        h120.engine.startOnMissionEnter(base, base, base)
        assertFalse(h120.engine.evaluateTick(base + 120_000L, base, base))
        assertTrue(h120.engine.evaluateTick(base + 120_001L, base, base))

        // Relapse and wake check always resolve to 40 s
        assertEquals(40, effectiveMissionTimeoutSec(20, RingReason.RELAPSE))
        assertEquals(40, effectiveMissionTimeoutSec(120, RingReason.RELAPSE))
        assertEquals(40, effectiveMissionTimeoutSec(20, RingReason.WAKE_CHECK))
        assertEquals(40, effectiveMissionTimeoutSec(120, RingReason.WAKE_CHECK))

        // Absolute-deadline countdown seconds
        val deadline = base + 40_000L
        assertEquals(40, computeRemainingPauseSeconds(base, deadline))
        assertEquals(40, computeRemainingPauseSeconds(base + 1L, deadline))
        assertEquals(39, computeRemainingPauseSeconds(base + 1_000L, deadline))
        assertEquals(1, computeRemainingPauseSeconds(deadline - 1L, deadline))
        assertEquals(0, computeRemainingPauseSeconds(deadline, deadline))
        assertEquals(0, computeRemainingPauseSeconds(deadline + 5_000L, deadline))
        assertEquals(40, computeRemainingPauseSeconds(base, 0L, 40_000L))

        // MissionTouch keeps progress JSON untouched
        val session = (reduce(null, SessionEvent.Fire(1L, 10L)) as SessionReduction.Ok).session
            .let { (reduce(it, SessionEvent.StartMissionAt(20L)) as SessionReduction.Ok).session }
            .let { (reduce(it, SessionEvent.MissionProgress("""{"x":1}""", 30L)) as SessionReduction.Ok).session }
        val touched = (reduce(session, SessionEvent.MissionTouch(35L)) as SessionReduction.Ok).session
        assertEquals("""{"x":1}""", touched.missionProgressJson)
        assertEquals(35L, touched.missionLastProgressAt)
    }
}

private class FileBackedPreferencesDataStore(
    private val file: File,
) : DataStore<Preferences> {
    private val writeMutex = Mutex()
    private val state = MutableStateFlow(readFromDisk())

    override val data: Flow<Preferences> = state.asStateFlow()

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        writeMutex.withLock {
            val current = readFromDisk()
            val updated = transform(current)
            writeToDisk(updated)
            state.value = updated
            updated
        }

    private fun readFromDisk(): Preferences {
        if (!file.exists()) return emptyPreferences()
        val raw = file.readText()
        val mutable = emptyPreferences().toMutablePreferences()
        mutable[SessionRepository.KEY_SESSION_JSON] = raw
        return mutable
    }

    private fun writeToDisk(prefs: Preferences) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        val raw = prefs[stringPreferencesKey(SessionRepository.KEY_SESSION_JSON.name)] ?: ""
        tmp.writeText(raw)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

private class FakePauseAlarmDao : AlarmDao {
    private var nextId = 1L
    private val items = MutableStateFlow<List<Alarm>>(emptyList())
    override fun observeAll(): Flow<List<Alarm>> = items.map { it }
    override suspend fun getById(id: Long): Alarm? = items.value.firstOrNull { it.id == id }
    override suspend fun insert(alarm: Alarm): Long {
        val id = if (alarm.id > 0L) alarm.id else nextId++
        items.value = items.value.filterNot { it.id == id } + alarm.copy(id = id)
        return id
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
