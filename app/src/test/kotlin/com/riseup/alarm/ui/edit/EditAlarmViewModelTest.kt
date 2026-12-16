package com.riseup.alarm.ui.edit

import androidx.lifecycle.SavedStateHandle
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.AlwaysAllowReliabilityGate
import com.riseup.alarm.engine.ReliabilityGate
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditAlarmViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val utc = ZoneId.of("UTC")
    private val afternoon = Instant.parse("2026-12-16T14:23:00Z").toEpochMilli()
    private val lateNight = Instant.parse("2026-12-16T23:45:00Z").toEpochMilli()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(
        alarmId: Long? = null,
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        dao: FakeEditAlarmDao = FakeEditAlarmDao(),
        scheduler: RecordingEditScheduler = RecordingEditScheduler(),
        gate: ReliabilityGate = AlwaysAllowReliabilityGate(),
        nowMillis: Long = afternoon,
    ) = EditAlarmViewModel(
        alarmId = alarmId,
        savedStateHandle = savedStateHandle,
        repository = AlarmRepository(dao),
        scheduler = scheduler,
        reliabilityGate = gate,
        clockMillis = { nowMillis },
        zoneIdProvider = { utc },
        ioDispatcher = testDispatcher,
    )

    @Test
    fun defaultDraft_usesNextFullHourAndExpectedDefaults() = runTest(testDispatcher) {
        val vmAfternoon = createVm(nowMillis = afternoon)
        val draft = vmAfternoon.uiState.value.draft!!
        assertEquals(15, draft.hour)
        assertEquals(0, draft.minute)
        assertEquals(0, draft.repeatDaysMask)
        assertEquals(listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)), draft.missions)
        assertEquals(10, draft.prepMinutes)
        assertTrue(draft.awakeMonitorEnabled)
        assertTrue(draft.rampVolume)
        assertTrue(draft.vibrate)
        assertFalse(vmAfternoon.uiState.value.hasChanges)

        val vmMidnightWrap = createVm(nowMillis = lateNight)
        assertEquals(0, vmMidnightWrap.uiState.value.draft!!.hour)
        assertEquals(0, vmMidnightWrap.uiState.value.draft!!.minute)
    }

    @Test
    fun missionSummaries_matchExactFormat() {
        assertEquals(
            "Maths, Medium, 3 problems",
            formatMissionSummary(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)),
        )
        assertEquals(
            "Squats, 15 reps",
            formatMissionSummary(MissionConfig.Squats(15)),
        )
        assertEquals(
            "Running, 50 m straight",
            formatMissionSummary(MissionConfig.Running(RunningMode.STRAIGHT, 50, 80)),
        )
        assertEquals(
            "Running, 150 steps on the spot",
            formatMissionSummary(MissionConfig.Running(RunningMode.SPOT, 50, 150)),
        )
    }

    @Test
    fun fourthMissionBlocked_andRemovingAllFailsSave() = runTest(testDispatcher) {
        val vm = createVm()
        assertTrue(vm.addMission(MissionConfig.Squats(15)))
        assertTrue(vm.addMission(MissionConfig.Running(RunningMode.STRAIGHT, 50, 80)))
        assertFalse(vm.addMission(MissionConfig.Maths(MathsDifficulty.EASY, 2)))
        assertEquals(
            "You can add up to 3 missions.",
            vm.uiState.value.validationError?.message,
        )
        assertEquals(3, vm.uiState.value.draft!!.missions.size)

        vm.removeMission(2)
        vm.removeMission(1)
        vm.removeMission(0)
        assertTrue(vm.uiState.value.draft!!.missions.isEmpty())

        vm.save()
        advanceUntilIdle()
        assertEquals(
            "Add at least one mission.",
            vm.uiState.value.validationError?.message,
        )
        assertEquals(ValidationSection.MISSIONS, vm.uiState.value.validationSection)
    }

    @Test
    fun validationBoundaries_prep_label_count_reps() = runTest(testDispatcher) {
        val dao = FakeEditAlarmDao()
        val vm = createVm(dao = dao)

        vm.setPrepMinutes(0)
        vm.setLabel("a".repeat(40))
        vm.removeMission(0)
        vm.addMission(MissionConfig.Maths(MathsDifficulty.EASY, 1))
        vm.addMission(MissionConfig.Maths(MathsDifficulty.EXTREME, 10))
        vm.addMission(MissionConfig.Squats(5))
        vm.save()
        advanceUntilIdle()
        assertNull(vm.uiState.value.validationError)
        assertEquals(1, dao.observeAll().first().size)

        val vm2 = createVm(dao = FakeEditAlarmDao())
        vm2.setPrepMinutes(20)
        vm2.setLabel("b".repeat(41))
        vm2.save()
        advanceUntilIdle()
        assertEquals(AlarmValidationError.E_LABEL_TOO_LONG, vm2.uiState.value.validationError)

        vm2.setLabel("ok")
        vm2.removeMission(0)
        vm2.addMission(MissionConfig.Squats(30))
        vm2.save()
        advanceUntilIdle()
        assertNull(vm2.uiState.value.validationError)
    }

    @Test
    fun doubleTapSave_createsSingleRow() = runTest(testDispatcher) {
        val dao = FakeEditAlarmDao()
        val scheduler = RecordingEditScheduler()
        val vm = createVm(dao = dao, scheduler = scheduler)

        vm.setTime(6, 30)
        vm.setRepeatMask(WEEKDAYS_MASK)
        vm.save()
        vm.save()
        advanceUntilIdle()

        val rows = dao.observeAll().first()
        assertEquals(1, rows.size)
        assertEquals(6, rows[0].hour)
        assertEquals(30, rows[0].minute)
        assertEquals(listOf(rows[0].id), scheduler.scheduledIds)
    }

    @Test
    fun editingExistingAlarm_keepsIdAndCreatedAt_andReordersMissions() = runTest(testDispatcher) {
        val dao = FakeEditAlarmDao()
        val original = Alarm(
            id = 99L,
            hour = 6,
            minute = 0,
            repeatDaysMask = WEEKDAYS_MASK,
            label = "Original",
            enabled = true,
            missionsJson = encodeMissions(
                listOf(
                    MissionConfig.Maths(MathsDifficulty.EASY, 2),
                    MissionConfig.Squats(15),
                ),
            ),
            createdAt = 123456789L,
        )
        dao.insert(original)
        val scheduler = RecordingEditScheduler()
        val vm = createVm(alarmId = 99L, dao = dao, scheduler = scheduler)
        advanceUntilIdle()

        vm.moveMissionDown(0)
        vm.setLabel("Edited")
        vm.save()
        advanceUntilIdle()

        val updated = dao.getById(99L)
        assertNotNull(updated)
        assertEquals(99L, updated!!.id)
        assertEquals(123456789L, updated.createdAt)
        assertEquals("Edited", updated.label)
        assertEquals(listOf(99L), scheduler.scheduledIds)
        val decoded = updated.toDraft().missions
        assertTrue(decoded[0] is MissionConfig.Squats)
        assertTrue(decoded[1] is MissionConfig.Maths)
    }

    @Test
    fun processDeath_restoresDraftFromSavedStateHandle() = runTest(testDispatcher) {
        val handle = SavedStateHandle()
        val vm1 = createVm(savedStateHandle = handle)
        vm1.setTime(7, 45)
        vm1.setLabel("Saved draft")
        vm1.setPrepMinutes(15)
        vm1.addMission(MissionConfig.Running(RunningMode.SPOT, 50, 150))
        vm1.setRingtoneUri("content://media/internal/audio/media/1")
        assertTrue(vm1.uiState.value.hasChanges)

        val snapshot = handle.keys().associateWith { key -> handle.get<Any?>(key) }
        val restoredHandle = SavedStateHandle(snapshot)
        val vm2 = createVm(savedStateHandle = restoredHandle)
        val restored = vm2.uiState.value.draft!!

        assertEquals(7, restored.hour)
        assertEquals(45, restored.minute)
        assertEquals("Saved draft", restored.label)
        assertEquals(15, restored.prepMinutes)
        assertEquals(2, restored.missions.size)
        assertEquals("content://media/internal/audio/media/1", restored.ringtoneUri)
        assertTrue(vm2.uiState.value.hasChanges)
    }

    @Test
    fun reliabilityGate_blocksSaveWhenFalse() = runTest(testDispatcher) {
        val dao = FakeEditAlarmDao()
        val blockingGate = object : ReliabilityGate {
            override fun canSave(): Boolean = false
        }
        val vm = createVm(dao = dao, gate = blockingGate)
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.saveBlocked)
        assertEquals(0, dao.observeAll().first().size)
    }
}

private class RecordingEditScheduler : AlarmSchedulerPort {
    val scheduledIds = mutableListOf<Long>()
    override fun scheduleAll() = Unit
    override fun schedule(alarmId: Long) {
        scheduledIds.add(alarmId)
    }
    override fun cancel(alarmId: Long) = Unit
}

private class FakeEditAlarmDao : AlarmDao {
    private var nextId = 1L
    private val items = MutableStateFlow<List<Alarm>>(emptyList())

    override fun observeAll(): Flow<List<Alarm>> =
        items.map { list -> list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id })) }

    override suspend fun getById(id: Long): Alarm? =
        items.value.firstOrNull { it.id == id }

    override suspend fun insert(alarm: Alarm): Long {
        val assignedId = if (alarm.id > 0L) alarm.id else nextId++
        if (assignedId >= nextId) nextId = assignedId + 1L
        items.value = items.value.filterNot { it.id == assignedId } + alarm.copy(id = assignedId)
        return assignedId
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
