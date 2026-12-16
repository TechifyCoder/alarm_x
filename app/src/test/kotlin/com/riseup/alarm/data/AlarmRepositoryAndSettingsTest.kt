package com.riseup.alarm.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRepositoryAndSettingsTest {

    @Test
    fun repository_insertReadUpdateSetEnabledDelete_roundtrip() = runTest {
        val repo = AlarmRepository(FakeAlarmDao())
        val missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 2)))

        val id1 = repo.insert(
            Alarm(
                hour = 8,
                minute = 15,
                label = "Late",
                missionsJson = missionsJson,
                createdAt = 100L,
            ),
        )
        val id2 = repo.insert(
            Alarm(
                hour = 6,
                minute = 30,
                label = "Early",
                missionsJson = missionsJson,
                createdAt = 200L,
            ),
        )

        val fetched = repo.getById(id2)
        assertEquals("Early", fetched?.label)
        assertEquals(listOf(id2, id1), repo.observeAll().first().map { it.id })

        repo.update(fetched!!.copy(label = "Updated", hour = 9, minute = 0))
        assertEquals("Updated", repo.getById(id2)?.label)
        assertEquals(listOf(id1, id2), repo.observeAll().first().map { it.id })

        repo.setEnabled(id2, false)
        assertFalse(repo.getById(id2)!!.enabled)
        repo.setEnabled(id2, false)
        assertFalse(repo.getById(id2)!!.enabled)

        repo.setEnabled(id2, true)
        assertTrue(repo.getById(id2)!!.enabled)
        repo.setEnabled(id2, true)
        assertTrue(repo.getById(id2)!!.enabled)

        repo.deleteById(id2)
        assertNull(repo.getById(id2))
    }

    @Test
    fun settingsStore_defaultsAndHeightClamping() = runTest {
        val tempDir = Files.createTempDirectory("riseup_settings_test").toFile()
        val dataStoreFile = File(tempDir, "test.preferences_pb")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { dataStoreFile },
            )
            val store = SettingsStore(dataStore)

            val initial = store.settings.first()
            assertFalse(initial.onboardingDone)
            assertFalse(initial.amoledBlack)
            assertEquals(170, initial.heightCm)

            store.setHeightCm(119)
            assertEquals(120, store.settings.first().heightCm)

            store.setHeightCm(221)
            assertEquals(220, store.settings.first().heightCm)

            store.setHeightCm(175)
            store.setOnboardingDone(true)
            store.setAmoledBlack(true)

            val updated = store.settings.first()
            assertTrue(updated.onboardingDone)
            assertTrue(updated.amoledBlack)
            assertEquals(175, updated.heightCm)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

private class FakeAlarmDao : AlarmDao {
    private var nextId = 1L
    private val items = MutableStateFlow<List<Alarm>>(emptyList())

    override fun observeAll(): Flow<List<Alarm>> =
        items.map { list -> list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id })) }

    override suspend fun getById(id: Long): Alarm? =
        items.value.firstOrNull { it.id == id }

    override suspend fun insert(alarm: Alarm): Long {
        val id = nextId++
        items.value = items.value + alarm.copy(id = id)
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
