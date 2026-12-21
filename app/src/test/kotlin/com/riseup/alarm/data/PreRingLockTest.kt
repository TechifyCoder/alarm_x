package com.riseup.alarm.data

import androidx.lifecycle.SavedStateHandle
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.ReliabilityGate
import com.riseup.alarm.ui.edit.EditAlarmViewModel
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class LockFakeAlarmDao : AlarmDao {
    private val rows = MutableStateFlow<List<Alarm>>(emptyList())
    private var nextId = 1L

    override fun observeAll(): Flow<List<Alarm>> =
        rows.map { list -> list.sortedWith(compareBy<Alarm> { it.hour }.thenBy { it.minute }) }

    override suspend fun getById(id: Long): Alarm? = rows.value.firstOrNull { it.id == id }

    override suspend fun insert(alarm: Alarm): Long {
        val assigned = if (alarm.id == 0L) nextId++ else alarm.id
        val stored = alarm.copy(id = assigned)
        rows.value = rows.value.filterNot { it.id == assigned } + stored
        return assigned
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

private class NoOpSchedulerForLockTest : AlarmSchedulerPort {
    override fun scheduleAll() = Unit
    override fun schedule(alarmId: Long) = Unit
    override fun cancel(alarmId: Long) = Unit
}

private class AlwaysAllowGate : ReliabilityGate {
    override fun canSave(): Boolean = true
}

class PreRingLockTest {

    @Test
    fun lock10Min_exactBoundariesAt6Am() {
        val utc = ZoneId.of("UTC")
        val alarm = Alarm(
            id = 1L,
            hour = 6,
            minute = 0,
            repeatDaysMask = 0x7F,
            enabled = true,
            missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1))),
            preRingLockMin = 10,
            createdAt = 1L,
        )
        val trigger = Instant.parse("2026-12-21T06:00:00Z").toEpochMilli()

        val at54959999 = Instant.parse("2026-12-21T05:49:59.999Z").toEpochMilli()
        assertFalse(isAlarmLocked(alarm, at54959999, utc))
        assertNull(lockedUntil(alarm, at54959999, utc))

        val at55000000 = Instant.parse("2026-12-21T05:50:00.000Z").toEpochMilli()
        assertTrue(isAlarmLocked(alarm, at55000000, utc))
        assertEquals(trigger, lockedUntil(alarm, at55000000, utc))

        val at60000000 = Instant.parse("2026-12-21T06:00:00.000Z").toEpochMilli()
        assertFalse(isAlarmLocked(alarm, at60000000, utc))
        assertNull(lockedUntil(alarm, at60000000, utc))
    }

    @Test
    fun lock600Min_dailyAlarmLockedAt2000Not195959() {
        val utc = ZoneId.of("UTC")
        val alarm = Alarm(
            id = 2L,
            hour = 6,
            minute = 0,
            repeatDaysMask = 0x7F,
            enabled = true,
            missionsJson = "[]",
            preRingLockMin = 600,
            createdAt = 1L,
        )
        val at195959 = Instant.parse("2026-12-21T19:59:59.000Z").toEpochMilli()
        assertFalse(isAlarmLocked(alarm, at195959, utc))

        val at200000 = Instant.parse("2026-12-21T20:00:00.000Z").toEpochMilli()
        assertTrue(isAlarmLocked(alarm, at200000, utc))
        assertEquals(
            Instant.parse("2026-12-22T06:00:00.000Z").toEpochMilli(),
            lockedUntil(alarm, at200000, utc),
        )
    }

    @Test
    fun disabledAndOneTimeFiredAlarms_areNeverLocked() = runTest {
        val utc = ZoneId.of("UTC")
        var now = Instant.parse("2026-12-21T05:55:00Z").toEpochMilli()
        val dao = LockFakeAlarmDao()
        val repo = AlarmRepository(
            alarmDao = dao,
            clockMillis = { now },
            zoneIdProvider = { utc },
            isLockBypassed = { false },
        )
        val id = repo.insert(
            Alarm(
                hour = 6,
                minute = 0,
                repeatDaysMask = 0,
                enabled = false,
                missionsJson = "[]",
                preRingLockMin = 10,
                createdAt = 1L,
            ),
        )
        assertFalse(isAlarmLocked(repo.getById(id)!!, now, utc))

        // Enable it -> now locked; system path disables it after fire -> unlocked again
        repo.setEnabled(id, true)
        assertTrue(isAlarmLocked(repo.getById(id)!!, now, utc))
        repo.setEnabledSystem(id, false)
        assertFalse(isAlarmLocked(repo.getById(id)!!, now, utc))
    }

    @Test
    fun dstSpringForwardAndTimezoneChange_recomputeLockWindow() {
        val ny = ZoneId.of("America/New_York")
        val utc = ZoneId.of("UTC")
        // 2027-03-14 springs forward 01:59:59 EST (-05:00) -> 03:00:00 EDT (-04:00).
        // 03:30 EDT is 07:30 UTC, so 60 min earlier is 06:30 UTC (01:30 EST).
        val alarm = Alarm(
            id = 3L,
            hour = 3,
            minute = 30,
            repeatDaysMask = 0,
            enabled = true,
            missionsJson = "[]",
            preRingLockMin = 60,
            createdAt = 1L,
        )
        val beforeLockUtc = LocalDateTime.of(2027, 3, 14, 1, 29, 59).atZone(ny).toInstant().toEpochMilli()
        val atLockStartUtc = LocalDateTime.of(2027, 3, 14, 1, 30, 0).atZone(ny).toInstant().toEpochMilli()
        assertFalse(isAlarmLocked(alarm, beforeLockUtc, ny))
        assertTrue(isAlarmLocked(alarm, atLockStartUtc, ny))
        assertEquals(
            Instant.parse("2027-03-14T07:30:00Z").toEpochMilli(),
            lockedUntil(alarm, atLockStartUtc, ny),
        )

        // Switching zone to UTC shifts 03:30 target to 03:30 UTC (already passed at 06:30 UTC -> next day).
        assertFalse(isAlarmLocked(alarm, atLockStartUtc, utc))
    }

    @Test
    fun repository_refusesMutationsWhileLocked_andAllowsAfterAndLowerLock() = runTest {
        val utc = ZoneId.of("UTC")
        var now = Instant.parse("2026-12-21T05:45:00Z").toEpochMilli()
        var bypass = false
        val dao = LockFakeAlarmDao()
        val repo = AlarmRepository(
            alarmDao = dao,
            clockMillis = { now },
            zoneIdProvider = { utc },
            isLockBypassed = { bypass },
        )
        val id = repo.insert(
            Alarm(
                hour = 6,
                minute = 0,
                repeatDaysMask = 0,
                label = "Morning",
                enabled = true,
                missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1))),
                preRingLockMin = 30,
                createdAt = 1L,
            ),
        )
        val initial = repo.getById(id)!!

        // At 05:45 with 30 min lock: locked -> update, setEnabled, deleteById all refuse
        val updateRefused = repo.update(initial.copy(label = "Changed"))
        assertTrue(updateRefused.isFailure)
        assertEquals(ERROR_ALARM_LOCKED_MESSAGE, updateRefused.exceptionOrNull()?.message)
        assertEquals("Morning", repo.getById(id)!!.label)

        val toggleRefused = repo.setEnabled(id, false)
        assertTrue(toggleRefused.isFailure)
        assertTrue(repo.getById(id)!!.enabled)

        val deleteRefused = repo.deleteById(id)
        assertTrue(deleteRefused.isFailure)
        assertNotNull(repo.getById(id))

        // Bypass (debug switch) allows lowering lock to 10 min; then turning bypass off leaves alarm unlocked at 05:45
        bypass = true
        assertTrue(repo.update(initial.copy(preRingLockMin = 10)).isSuccess)
        bypass = false
        assertFalse(isAlarmLocked(repo.getById(id)!!, now, utc))
        assertTrue(repo.update(repo.getById(id)!!.copy(label = "Unlocked Edit")).isSuccess)
        assertEquals("Unlocked Edit", repo.getById(id)!!.label)

        // Move past trigger (06:00) -> allowed to toggle and delete
        now = Instant.parse("2026-12-21T06:00:00Z").toEpochMilli()
        assertTrue(repo.setEnabled(id, false).isSuccess)
        assertTrue(repo.deleteById(id).isSuccess)
        assertNull(repo.getById(id))

        // Undo re-insert while inside window is never blocked
        val reInsertedId = repo.insert(initial.copy(id = id, preRingLockMin = 30))
        assertEquals(id, reInsertedId)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun editViewModel_lockStartsWhileEditing_saveFailsWithLockError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val utc = ZoneId.of("UTC")
            var now = Instant.parse("2026-12-21T05:49:00Z").toEpochMilli()
            val dao = LockFakeAlarmDao()
            val repo = AlarmRepository(
                alarmDao = dao,
                clockMillis = { now },
                zoneIdProvider = { utc },
                isLockBypassed = { false },
            )
            val id = repo.insert(
                Alarm(
                    hour = 6,
                    minute = 0,
                    repeatDaysMask = 0,
                    label = "Original",
                    enabled = true,
                    missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.EASY, 1))),
                    preRingLockMin = 10,
                    createdAt = 1L,
                ),
            )
            val vm = EditAlarmViewModel(
                alarmId = id,
                savedStateHandle = SavedStateHandle(),
                repository = repo,
                scheduler = NoOpSchedulerForLockTest(),
                reliabilityGate = AlwaysAllowGate(),
                clockMillis = { now },
                zoneIdProvider = { utc },
                ioDispatcher = dispatcher,
                isLockBypassed = { false },
            )
            advanceUntilIdle()
            assertFalse(vm.uiState.value.isLocked)

            // User edits label before lock, then clock enters lock window before Save
            vm.setLabel("Edited")
            now = Instant.parse("2026-12-21T05:50:00Z").toEpochMilli()
            vm.save()
            advanceUntilIdle()

            assertTrue(vm.uiState.value.lockError)
            assertTrue(vm.uiState.value.isLocked)
            assertEquals("Original", repo.getById(id)!!.label)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
