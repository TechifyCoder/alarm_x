package com.riseup.alarm.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRepositoryTest {

    @Test
    fun persistenceRoundtrip_withNewRepositoryInstance() = runTest {
        val tempDir = Files.createTempDirectory("riseup_session_rt").toFile()
        val file = File(tempDir, "session.preferences_pb")
        try {
            val logs = mutableListOf<String>()
            val store1 = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { file },
            )
            val repo1 = SessionRepository(
                dataStore = store1,
                scope = backgroundScope,
                logInfo = logs::add,
                logError = logs::add,
            )

            assertTrue(repo1.apply(SessionEvent.Fire(alarmId = 3L, now = 1000L)) is SessionReduction.Ok)
            assertTrue(repo1.apply(SessionEvent.StartMission) is SessionReduction.Ok)
            assertTrue(repo1.apply(SessionEvent.MissionProgress("""{"step":1}""")) is SessionReduction.Ok)
            assertTrue(logs.contains("session RINGING -> MISSION (StartMission)"))

            // New repository instance simulating process restart over the same DataStore file.
            val repo2 = SessionRepository(
                dataStore = store1,
                scope = backgroundScope,
                logInfo = logs::add,
                logError = logs::add,
            )
            val restored = repo2.refresh()
            assertEquals(SessionState.MISSION, restored.state)
            assertEquals(3L, restored.alarmId)
            assertEquals("""{"step":1}""", restored.missionProgressJson)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun corruptJson_decodesToIdleAndLogsErrorCode() = runTest {
        val tempDir = Files.createTempDirectory("riseup_session_corrupt").toFile()
        val file = File(tempDir, "session.preferences_pb")
        try {
            val errors = mutableListOf<String>()
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { file },
            )
            dataStore.edit { prefs ->
                prefs[SessionRepository.KEY_SESSION_JSON] = "{broken json"
            }

            val repo = SessionRepository(
                dataStore = dataStore,
                scope = backgroundScope,
                logInfo = {},
                logError = errors::add,
            )
            val state = repo.refresh()
            assertEquals(SessionState.IDLE, state.state)
            assertTrue(errors.contains(ERROR_SESSION_DECODE))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun concurrentApply_of50Events_keepsValidState() = runTest {
        val tempDir = Files.createTempDirectory("riseup_session_conc").toFile()
        val file = File(tempDir, "session.preferences_pb")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { file },
            )
            val repo = SessionRepository(
                dataStore = dataStore,
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )

            repo.apply(SessionEvent.Fire(alarmId = 1L, now = 100L))
            repo.apply(SessionEvent.StartMission)

            val jobs = (1..50).map { i ->
                async {
                    if (i % 5 == 0) {
                        repo.apply(SessionEvent.StartMission) // rejected in MISSION
                    } else {
                        repo.apply(SessionEvent.MissionProgress("""{"i":$i}"""))
                    }
                }
            }
            val results = jobs.awaitAll()
            val okCount = results.count { it is SessionReduction.Ok }
            val rejectedCount = results.count { it is SessionReduction.Rejected }
            assertEquals(40, okCount)
            assertEquals(10, rejectedCount)

            val finalState = repo.refresh()
            assertEquals(SessionState.MISSION, finalState.state)
            assertEquals(1L, finalState.alarmId)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
