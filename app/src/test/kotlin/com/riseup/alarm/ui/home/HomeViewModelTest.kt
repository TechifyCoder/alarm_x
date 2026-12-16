package com.riseup.alarm.ui.home

import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.engine.AlarmSchedulerPort
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val utc = ZoneId.of("UTC")
    private val fixedNow = Instant.parse("2026-12-16T05:00:00Z").toEpochMilli()
    private val mathsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)))

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun deleteAndUndo_restoresExactSameIdAndFields() = runTest(testDispatcher) {
        val dao = InMemoryAlarmDao()
        val original = Alarm(
            id = 42L,
            hour = 6,
            minute = 30,
            repeatDaysMask = 0b0111111,
            label = "Gym",
            enabled = true,
            missionsJson = mathsJson,
            prepMinutes = 12,
            awakeMonitorEnabled = true,
            ringtoneUri = "content://tone/1",
            rampVolume = false,
            vibrate = true,
            createdAt = 12345L,
        )
        dao.insert(original)
        val scheduler = RecordingScheduler()
        val viewModel = HomeViewModel(
            repository = AlarmRepository(dao),
            scheduler = scheduler,
            clockMillis = { fixedNow },
            zoneIdProvider = { utc },
            ioDispatcher = testDispatcher,
        )

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is HomeUiState.Content)

        viewModel.deleteAlarm(original)
        advanceUntilIdle()
        assertNull(dao.getById(42L))
        assertTrue(viewModel.uiState.value is HomeUiState.Empty)
        assertEquals(listOf("cancel:42"), scheduler.calls)

        val event = viewModel.events.first() as HomeEvent.AlarmDeleted
        assertEquals(42L, event.alarm.id)

        viewModel.undoDelete(event.alarm)
        advanceUntilIdle()
        assertEquals(original, dao.getById(42L))
        assertEquals(listOf("cancel:42", "schedule:42"), scheduler.calls)
        collector.cancel()
    }

    @Test
    fun rapidToggleTwice_endsInLastState() = runTest(testDispatcher) {
        val dao = InMemoryAlarmDao()
        dao.insert(
            Alarm(
                id = 5L,
                hour = 7,
                minute = 0,
                label = "Work",
                enabled = true,
                missionsJson = mathsJson,
                createdAt = 10L,
            ),
        )
        val scheduler = RecordingScheduler()
        val viewModel = HomeViewModel(
            repository = AlarmRepository(dao),
            scheduler = scheduler,
            clockMillis = { fixedNow },
            zoneIdProvider = { utc },
            ioDispatcher = testDispatcher,
        )

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.toggleAlarm(5L, false)
        viewModel.toggleAlarm(5L, true)
        advanceUntilIdle()

        assertEquals(true, dao.getById(5L)?.enabled)
        assertEquals(listOf("cancel:5", "schedule:5"), scheduler.calls)

        viewModel.toggleAlarm(5L, false)
        viewModel.toggleAlarm(5L, false)
        advanceUntilIdle()

        assertEquals(false, dao.getById(5L)?.enabled)
        assertEquals(listOf("cancel:5", "schedule:5", "cancel:5", "cancel:5"), scheduler.calls)
        collector.cancel()
    }

    @Test
    fun duplicate_40CharLabelStays40AndDisabled() = runTest(testDispatcher) {
        val dao = InMemoryAlarmDao()
        val longLabel = "b".repeat(40)
        val source = Alarm(
            id = 10L,
            hour = 8,
            minute = 0,
            label = longLabel,
            enabled = true,
            missionsJson = mathsJson,
            createdAt = 100L,
        )
        dao.insert(source)
        val viewModel = HomeViewModel(
            repository = AlarmRepository(dao),
            scheduler = RecordingScheduler(),
            clockMillis = { fixedNow },
            zoneIdProvider = { utc },
            ioDispatcher = testDispatcher,
        )

        viewModel.duplicateAlarm(source)
        advanceUntilIdle()

        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        val copy = all.first { it.id != 10L }
        assertEquals(40, copy.label.length)
        assertEquals(longLabel, copy.label)
        assertFalse(copy.enabled)
    }

    @Test
    fun twoHundredAlarms_computeContentAndNextTrigger() = runTest(testDispatcher) {
        val dao = InMemoryAlarmDao()
        repeat(200) { index ->
            dao.insert(
                Alarm(
                    id = (index + 1).toLong(),
                    hour = (index % 24),
                    minute = (index % 60),
                    repeatDaysMask = 0x7F,
                    label = "Alarm $index",
                    enabled = index % 2 == 0,
                    missionsJson = mathsJson,
                    createdAt = index.toLong(),
                ),
            )
        }
        val viewModel = HomeViewModel(
            repository = AlarmRepository(dao),
            scheduler = RecordingScheduler(),
            clockMillis = { fixedNow },
            zoneIdProvider = { utc },
            ioDispatcher = testDispatcher,
        )

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        val state = viewModel.uiState.value as HomeUiState.Content
        assertEquals(200, state.alarms.size)
        assertNotNull(state.nextTriggerMillis)
        collector.cancel()
    }

    @Test
    fun errorState_andRetryRecovery() = runTest(testDispatcher) {
        val dao = FailingOnceAlarmDao()
        val viewModel = HomeViewModel(
            repository = AlarmRepository(dao),
            scheduler = RecordingScheduler(),
            clockMillis = { fixedNow },
            zoneIdProvider = { utc },
            ioDispatcher = testDispatcher,
        )

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(HomeUiState.Error, viewModel.uiState.value)

        viewModel.retry()
        advanceUntilIdle()
        assertEquals(HomeUiState.Empty, viewModel.uiState.value)
        collector.cancel()
    }
}

private class RecordingScheduler : AlarmSchedulerPort {
    val calls = mutableListOf<String>()
    override fun scheduleAll() {
        calls.add("scheduleAll")
    }
    override fun schedule(alarmId: Long) {
        calls.add("schedule:$alarmId")
    }
    override fun cancel(alarmId: Long) {
        calls.add("cancel:$alarmId")
    }
}

private class InMemoryAlarmDao : AlarmDao {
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

private class FailingOnceAlarmDao : AlarmDao {
    private var failedOnce = false
    override fun observeAll(): Flow<List<Alarm>> = flow {
        if (!failedOnce) {
            failedOnce = true
            error("Simulated DB error")
        }
        emit(emptyList())
    }
    override suspend fun getById(id: Long): Alarm? = null
    override suspend fun insert(alarm: Alarm): Long = 0L
    override suspend fun update(alarm: Alarm) = Unit
    override suspend fun deleteById(id: Long) = Unit
    override suspend fun setEnabled(id: Long, enabled: Boolean) = Unit
}
