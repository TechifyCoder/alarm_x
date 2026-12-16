package com.riseup.alarm.engine

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.computeNextTrigger
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.session.ERROR_SESSION_ACTIVE
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmEngineTest {

    private val mathsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)))

    @Test
    fun duplicateFireWithin60Seconds_isIgnored() = runTest {
        val dir = Files.createTempDirectory("riseup_meta_dup").toFile()
        try {
            val metaStore = AlarmMetaStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "meta.preferences_pb") },
                ),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "session.preferences_pb") },
                ),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val dao = FakeEngineAlarmDao()
            dao.insert(Alarm(id = 1L, hour = 7, minute = 0, label = "A", enabled = true, missionsJson = mathsJson, createdAt = 1L))
            val scheduler = FakeEngineScheduler()
            val logs = mutableListOf<String>()
            var notifications = 0

            val t0 = 1_797_400_000_000L
            val first = handleAlarmFired(
                alarmId = 1L,
                scheduledAt = t0,
                nowMillis = t0,
                metaStore = metaStore,
                alarmRepository = AlarmRepository(dao),
                sessionRepository = sessionRepo,
                scheduler = scheduler,
                postNotification = { notifications++ },
                logInfo = logs::add,
                logError = logs::add,
            )
            assertEquals(FireOutcome.Fired, first)
            assertEquals(1, notifications)

            val dup = handleAlarmFired(
                alarmId = 1L,
                scheduledAt = t0,
                nowMillis = t0 + 59_000L,
                metaStore = metaStore,
                alarmRepository = AlarmRepository(dao),
                sessionRepository = sessionRepo,
                scheduler = scheduler,
                postNotification = { notifications++ },
                logInfo = logs::add,
                logError = logs::add,
            )
            assertEquals(FireOutcome.DuplicateIgnored, dup)
            assertEquals(1, notifications)
            assertTrue(logs.contains(ERROR_DUPLICATE_FIRE))
            assertTrue(metaStore.checkAndMarkFired(1L, t0 + 60_000L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oneTimeAlarm_disabledAfterFire() = runTest {
        val dir = Files.createTempDirectory("riseup_onetime").toFile()
        try {
            val metaStore = AlarmMetaStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "meta.preferences_pb") }),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "session.preferences_pb") }),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val dao = FakeEngineAlarmDao()
            dao.insert(Alarm(id = 2L, hour = 6, minute = 30, repeatDaysMask = 0, enabled = true, missionsJson = mathsJson, createdAt = 1L))
            val scheduler = FakeEngineScheduler()

            val outcome = handleAlarmFired(
                alarmId = 2L,
                scheduledAt = 1000L,
                nowMillis = 1000L,
                metaStore = metaStore,
                alarmRepository = AlarmRepository(dao),
                sessionRepository = sessionRepo,
                scheduler = scheduler,
                postNotification = {},
                logInfo = {},
                logError = {},
            )
            assertEquals(FireOutcome.Fired, outcome)
            assertFalse(dao.getById(2L)!!.enabled)
            assertEquals(listOf(2L), scheduler.cancelled)
            assertTrue(scheduler.scheduled.isEmpty())
            assertEquals(SessionState.RINGING, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun repeatingAlarm_schedulesNextDay_evenIfSessionAlreadyActive() = runTest {
        val dir = Files.createTempDirectory("riseup_repeating").toFile()
        try {
            val metaStore = AlarmMetaStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "meta.preferences_pb") }),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "session.preferences_pb") }),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            sessionRepo.apply(SessionEvent.Fire(alarmId = 99L, now = 500L))

            val dao = FakeEngineAlarmDao()
            dao.insert(Alarm(id = 3L, hour = 7, minute = 0, repeatDaysMask = 0x7F, enabled = true, missionsJson = mathsJson, createdAt = 1L))
            val scheduler = FakeEngineScheduler()
            val errors = mutableListOf<String>()
            var notified = false

            val outcome = handleAlarmFired(
                alarmId = 3L,
                scheduledAt = 1000L,
                nowMillis = 1000L,
                metaStore = metaStore,
                alarmRepository = AlarmRepository(dao),
                sessionRepository = sessionRepo,
                scheduler = scheduler,
                postNotification = { notified = true },
                logInfo = {},
                logError = errors::add,
            )
            assertEquals(FireOutcome.Fired, outcome)
            assertTrue(dao.getById(3L)!!.enabled)
            assertEquals(listOf(3L), scheduler.scheduled)
            assertTrue(errors.contains(ERROR_SESSION_ACTIVE))
            assertTrue(notified)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun testAlarm_postsNotificationWithoutModifyingSessionOrDb() = runTest {
        val dir = Files.createTempDirectory("riseup_test_alarm").toFile()
        try {
            val metaStore = AlarmMetaStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "meta.preferences_pb") }),
            )
            val sessionRepo = SessionRepository(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "session.preferences_pb") }),
                scope = backgroundScope,
                logInfo = {},
                logError = {},
            )
            val scheduler = FakeEngineScheduler()
            var notified = false

            val outcome = handleAlarmFired(
                alarmId = TEST_ALARM_ID,
                scheduledAt = 10_000L,
                nowMillis = 10_000L,
                metaStore = metaStore,
                alarmRepository = AlarmRepository(FakeEngineAlarmDao()),
                sessionRepository = sessionRepo,
                scheduler = scheduler,
                postNotification = { notified = true },
                logInfo = {},
                logError = {},
            )
            assertEquals(FireOutcome.TestFired, outcome)
            assertTrue(notified)
            assertTrue(scheduler.scheduled.isEmpty())
            assertEquals(SessionState.IDLE, sessionRepo.refresh().state)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun timezoneChange_recalculatesNextTrigger() {
        val now = Instant.parse("2026-12-16T05:00:00Z").toEpochMilli()
        val istNext = computeNextTrigger(7, 0, 0x7F, now, ZoneId.of("Asia/Kolkata"))
        val nyNext = computeNextTrigger(7, 0, 0x7F, now, ZoneId.of("America/New_York"))
        assertNotEquals(istNext, nyNext)
    }

    @Test
    fun notificationAskedFlag_persistsInMetaStore() = runTest {
        val dir = Files.createTempDirectory("riseup_meta_notif").toFile()
        try {
            val store = AlarmMetaStore(
                PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { File(dir, "meta.preferences_pb") }),
            )
            assertFalse(store.hasAskedNotificationPermission())
            store.markNotificationPermissionAsked()
            assertTrue(store.hasAskedNotificationPermission())
        } finally {
            dir.deleteRecursively()
        }
    }
}

private class FakeEngineScheduler : AlarmSchedulerPort {
    val scheduled = mutableListOf<Long>()
    val cancelled = mutableListOf<Long>()
    override fun scheduleAll() = Unit
    override fun schedule(alarmId: Long) {
        scheduled.add(alarmId)
    }
    override fun cancel(alarmId: Long) {
        cancelled.add(alarmId)
    }
}

private class FakeEngineAlarmDao : AlarmDao {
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
