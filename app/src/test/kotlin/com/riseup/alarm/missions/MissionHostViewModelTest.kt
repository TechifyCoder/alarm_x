package com.riseup.alarm.missions

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MissionHostViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun singleMissionAlarm_completesAndFinishesSession() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_mh_single").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val dao = FakeMissionAlarmDao()
            dao.insert(
                Alarm(
                    id = 1L,
                    hour = 6,
                    minute = 0,
                    missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1))),
                    createdAt = 1L,
                ),
            )
            sessionRepo.apply(SessionEvent.Fire(1L, 100L))
            sessionRepo.apply(SessionEvent.StartMission)

            val vm = MissionHostViewModel(AlarmRepository(dao), sessionRepo, testDispatcher)
            vm.bindSession(sessionRepo.refresh())
            advanceUntilIdle()

            assertEquals(1, vm.uiState.value.totalMissions)
            vm.onComplete()
            advanceUntilIdle()

            assertEquals(SessionState.COMPLETED, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun multiMission_advancesAndRestoresAfterProcessKill() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_mh_multi").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val dao = FakeMissionAlarmDao()
            dao.insert(
                Alarm(
                    id = 2L,
                    hour = 7,
                    minute = 0,
                    missionsJson = encodeMissions(
                        listOf(
                            MissionConfig.Maths(MathsDifficulty.EASY, 2),
                            MissionConfig.Maths(MathsDifficulty.MEDIUM, 1),
                        ),
                    ),
                    createdAt = 1L,
                ),
            )
            sessionRepo.apply(SessionEvent.Fire(2L, 100L))
            sessionRepo.apply(SessionEvent.StartMission)

            val vm1 = MissionHostViewModel(AlarmRepository(dao), sessionRepo, testDispatcher)
            vm1.bindSession(sessionRepo.refresh())
            advanceUntilIdle()

            vm1.onComplete()
            advanceUntilIdle()
            val afterFirst = sessionRepo.refresh()
            assertEquals(SessionState.MISSION, afterFirst.state)
            assertEquals(1, afterFirst.missionIndex)
            assertEquals("", afterFirst.missionProgressJson)

            val savedProgress = encodeMathsProgress(MathsProgress(solved = 1, expression = "12 × 3", answer = 36))
            vm1.onProgress(savedProgress)
            advanceUntilIdle()

            // Simulate process restart with new ViewModel reading persisted session.
            val vm2 = MissionHostViewModel(AlarmRepository(dao), sessionRepo, testDispatcher)
            vm2.bindSession(sessionRepo.refresh())
            advanceUntilIdle()
            assertEquals(1, vm2.uiState.value.missionIndex)
            assertEquals(savedProgress, vm2.uiState.value.startProgressJson)

            vm2.onComplete()
            advanceUntilIdle()
            assertEquals(SessionState.COMPLETED, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun relapseSession_usesFixedRelapseMissions() = runTest(testDispatcher) {
        val dir = Files.createTempDirectory("riseup_mh_relapse").toFile()
        try {
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val dao = FakeMissionAlarmDao()
            dao.insert(
                Alarm(
                    id = 3L,
                    hour = 8,
                    minute = 0,
                    missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EXTREME, 5))),
                    createdAt = 1L,
                ),
            )
            sessionRepo.apply(SessionEvent.Fire(3L, 100L))
            sessionRepo.apply(SessionEvent.StartMission)
            sessionRepo.apply(SessionEvent.MissionDone(isLast = true))
            sessionRepo.apply(SessionEvent.StartMonitor(2000L))
            sessionRepo.apply(SessionEvent.Relapse(1500L))
            sessionRepo.apply(SessionEvent.StartMission)

            val vm = MissionHostViewModel(AlarmRepository(dao), sessionRepo, testDispatcher)
            vm.bindSession(sessionRepo.refresh())
            advanceUntilIdle()

            assertEquals(RELAPSE_MISSIONS, vm.uiState.value.missions)
        } finally {
            dir.deleteRecursively()
        }
    }
}

private class FakeMissionAlarmDao : AlarmDao {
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
