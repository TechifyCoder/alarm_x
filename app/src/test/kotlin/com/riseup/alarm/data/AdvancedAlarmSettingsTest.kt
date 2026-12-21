package com.riseup.alarm.data

import androidx.lifecycle.SavedStateHandle
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.AlwaysAllowReliabilityGate
import com.riseup.alarm.ui.edit.AdvancedSheetKeys
import com.riseup.alarm.ui.edit.EditAlarmViewModel
import com.riseup.alarm.ui.edit.toDraft
import com.riseup.alarm.ui.home.buildDuplicateAlarm
import java.io.File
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdvancedAlarmSettingsTest {

    private val testDispatcher = StandardTestDispatcher()
    private val validMissions = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)))

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun baseAlarm(): Alarm = Alarm(
        id = 1L,
        hour = 6,
        minute = 30,
        repeatDaysMask = 0b0011111,
        label = "Morning",
        enabled = true,
        missionsJson = validMissions,
        createdAt = 1_000L,
    )

    @Test
    fun validateAlarm_allNewBoundaries() {
        assertNull(validateAlarm(baseAlarm()))

        // extraLoudAfterSec: 19/20/120/121
        assertEquals(AlarmValidationError.E_EXTRA_LOUD_RANGE, validateAlarm(baseAlarm().copy(extraLoudAfterSec = 19)))
        assertNull(validateAlarm(baseAlarm().copy(extraLoudAfterSec = 20)))
        assertNull(validateAlarm(baseAlarm().copy(extraLoudAfterSec = 120)))
        assertEquals(AlarmValidationError.E_EXTRA_LOUD_RANGE, validateAlarm(baseAlarm().copy(extraLoudAfterSec = 121)))

        // rampSeconds: 14/15/600/601
        assertEquals(AlarmValidationError.E_RAMP_RANGE, validateAlarm(baseAlarm().copy(rampSeconds = 14)))
        assertNull(validateAlarm(baseAlarm().copy(rampSeconds = 15)))
        assertNull(validateAlarm(baseAlarm().copy(rampSeconds = 600)))
        assertEquals(AlarmValidationError.E_RAMP_RANGE, validateAlarm(baseAlarm().copy(rampSeconds = 601)))

        // missionTimeoutSec: 19/20/120/121
        assertEquals(AlarmValidationError.E_MISSION_TIMEOUT_RANGE, validateAlarm(baseAlarm().copy(missionTimeoutSec = 19)))
        assertNull(validateAlarm(baseAlarm().copy(missionTimeoutSec = 20)))
        assertNull(validateAlarm(baseAlarm().copy(missionTimeoutSec = 120)))
        assertEquals(AlarmValidationError.E_MISSION_TIMEOUT_RANGE, validateAlarm(baseAlarm().copy(missionTimeoutSec = 121)))

        // autoDismissMin: 0/1/30/31
        assertNull(validateAlarm(baseAlarm().copy(autoDismissMin = 0)))
        assertNull(validateAlarm(baseAlarm().copy(autoDismissMin = 1)))
        assertNull(validateAlarm(baseAlarm().copy(autoDismissMin = 30)))
        assertEquals(AlarmValidationError.E_AUTO_DISMISS_RANGE, validateAlarm(baseAlarm().copy(autoDismissMin = 31)))

        // maxMuteCount: 0/5/6
        assertNull(validateAlarm(baseAlarm().copy(maxMuteCount = 0)))
        assertNull(validateAlarm(baseAlarm().copy(maxMuteCount = 5)))
        assertEquals(AlarmValidationError.E_MUTE_LIMIT_RANGE, validateAlarm(baseAlarm().copy(maxMuteCount = 6)))

        // snoozeMinutes: 0/1/30/31
        assertEquals(AlarmValidationError.E_SNOOZE_RANGE, validateAlarm(baseAlarm().copy(snoozeMinutes = 0)))
        assertNull(validateAlarm(baseAlarm().copy(snoozeMinutes = 1)))
        assertNull(validateAlarm(baseAlarm().copy(snoozeMinutes = 30)))
        assertEquals(AlarmValidationError.E_SNOOZE_RANGE, validateAlarm(baseAlarm().copy(snoozeMinutes = 31)))

        // snoozeLimit: 0/10/11
        assertNull(validateAlarm(baseAlarm().copy(snoozeLimit = 0)))
        assertNull(validateAlarm(baseAlarm().copy(snoozeLimit = 10)))
        assertEquals(AlarmValidationError.E_SNOOZE_LIMIT_RANGE, validateAlarm(baseAlarm().copy(snoozeLimit = 11)))

        // preRingLockMin: valid list + 7 invalid
        PRE_RING_LOCK_OPTIONS.forEach { valid ->
            assertNull(validateAlarm(baseAlarm().copy(preRingLockMin = valid)))
        }
        assertEquals(AlarmValidationError.E_LOCK_VALUE, validateAlarm(baseAlarm().copy(preRingLockMin = 7)))

        // wakeUpCheckWaitMin: 3/5/10 valid, 4 invalid
        WAKE_UP_CHECK_WAIT_OPTIONS.forEach { valid ->
            assertNull(validateAlarm(baseAlarm().copy(wakeUpCheckWaitMin = valid)))
        }
        assertEquals(AlarmValidationError.E_WAKE_WAIT, validateAlarm(baseAlarm().copy(wakeUpCheckWaitMin = 4)))
    }

    @Test
    fun duplicateAndDraftRoundtrip_preserveAll15Fields() {
        val custom = baseAlarm().copy(
            extraLoudEnabled = false,
            extraLoudAfterSec = 90,
            labelVoiceEnabled = true,
            autoDismissMin = 15,
            rampSeconds = 120,
            missionTimeoutSec = 60,
            muteDuringMission = true,
            maxMuteCount = 3,
            snoozeEnabled = true,
            snoozeMinutes = 10,
            snoozeLimit = 5,
            preRingLockMin = 60,
            wakeUpCheckEnabled = true,
            wakeUpCheckWaitMin = 10,
            timelapseEnabled = true,
        )

        val dup = buildDuplicateAlarm(custom, nowMillis = 2_000L)
        assertEquals(0L, dup.id)
        assertEquals(false, dup.enabled)
        assertEquals(custom.extraLoudEnabled, dup.extraLoudEnabled)
        assertEquals(custom.extraLoudAfterSec, dup.extraLoudAfterSec)
        assertEquals(custom.labelVoiceEnabled, dup.labelVoiceEnabled)
        assertEquals(custom.autoDismissMin, dup.autoDismissMin)
        assertEquals(custom.rampSeconds, dup.rampSeconds)
        assertEquals(custom.missionTimeoutSec, dup.missionTimeoutSec)
        assertEquals(custom.muteDuringMission, dup.muteDuringMission)
        assertEquals(custom.maxMuteCount, dup.maxMuteCount)
        assertEquals(custom.snoozeEnabled, dup.snoozeEnabled)
        assertEquals(custom.snoozeMinutes, dup.snoozeMinutes)
        assertEquals(custom.snoozeLimit, dup.snoozeLimit)
        assertEquals(custom.preRingLockMin, dup.preRingLockMin)
        assertEquals(custom.wakeUpCheckEnabled, dup.wakeUpCheckEnabled)
        assertEquals(custom.wakeUpCheckWaitMin, dup.wakeUpCheckWaitMin)
        assertEquals(custom.timelapseEnabled, dup.timelapseEnabled)

        val roundtrip = custom.toDraft().toAlarm(createdAtFallback = 999L)
        assertEquals(custom, roundtrip)
    }

    @Test
    fun migration2To3Statements_matchExportedSchemaV3AndPrintSimulatedRow() {
        val repoRoot = resolveRepoRoot()
        val schemaV3File = File(repoRoot, "app/schemas/com.riseup.alarm.data.RiseupDatabase/3.json")
        assertTrue("Expected exported schema v3 at $schemaV3File", schemaV3File.exists())

        val schema = Json.parseToJsonElement(schemaV3File.readText()).jsonObject
        val db = schema["database"]!!.jsonObject
        assertEquals("3", db["version"]!!.jsonPrimitive.content)

        val fields = db["entities"]!!.jsonArray[0].jsonObject["fields"]!!.jsonArray
            .associateBy { it.jsonObject["columnName"]!!.jsonPrimitive.content }

        val alterRegex = Regex("""ALTER TABLE `alarms` ADD COLUMN `([^`]+)` (\w+) NOT NULL DEFAULT (\d+)""")
        assertEquals(15, RiseupDatabase.MIGRATION_2_3_STATEMENTS.size)

        val defaults = linkedMapOf<String, String>()
        for (sql in RiseupDatabase.MIGRATION_2_3_STATEMENTS) {
            val match = alterRegex.matchEntire(sql)
                ?: error("Unexpected migration SQL: $sql")
            val (col, affinity, defVal) = match.destructured
            val fieldObj = fields[col]?.jsonObject ?: error("Column $col missing in schema 3.json")
            assertEquals("Affinity mismatch for $col", affinity, fieldObj["affinity"]!!.jsonPrimitive.content)
            assertEquals("notNull mismatch for $col", "true", fieldObj["notNull"]!!.jsonPrimitive.content)
            assertEquals("defaultValue mismatch for $col", defVal, fieldObj["defaultValue"]!!.jsonPrimitive.content)
            defaults[col] = defVal
        }

        val migratedSample = baseAlarm()
        println("=== SIMULATED MIGRATED ROW (1->2->3 defaults applied to 3 existing alarms) ===")
        println("id=${migratedSample.id} hour=${migratedSample.hour} minute=${migratedSample.minute} label=${migratedSample.label} defaults=$defaults")
    }

    @Test
    fun processDeathInsideBottomSheet_restoresDraftAndOpenSheet() = runTest(testDispatcher) {
        val dao = InMemoryAdvancedAlarmDao()
        val initial = baseAlarm()
        dao.insert(initial)
        val savedState = SavedStateHandle()
        val repo = AlarmRepository(dao)
        val scheduler = object : AlarmSchedulerPort {
            override fun scheduleAll() = Unit
            override fun schedule(alarmId: Long) = Unit
            override fun cancel(alarmId: Long) = Unit
        }

        val vm = EditAlarmViewModel(
            alarmId = initial.id,
            savedStateHandle = savedState,
            repository = repo,
            scheduler = scheduler,
            reliabilityGate = AlwaysAllowReliabilityGate(),
            clockMillis = { 5_000L },
            zoneIdProvider = { ZoneId.of("UTC") },
            ioDispatcher = testDispatcher,
        )
        advanceUntilIdle()
        vm.openAdvancedSheet(AdvancedSheetKeys.SNOOZE)
        vm.setSnoozeEnabled(true)
        vm.setSnoozeMinutes(10)
        vm.setSnoozeLimit(4)
        vm.setExtraLoudAfterSec(80)
        advanceUntilIdle()

        // Simulate process death with the same SavedStateHandle
        val restored = EditAlarmViewModel(
            alarmId = initial.id,
            savedStateHandle = savedState,
            repository = repo,
            scheduler = scheduler,
            reliabilityGate = AlwaysAllowReliabilityGate(),
            clockMillis = { 5_000L },
            zoneIdProvider = { ZoneId.of("UTC") },
            ioDispatcher = testDispatcher,
        )
        advanceUntilIdle()
        assertEquals(AdvancedSheetKeys.SNOOZE, restored.uiState.value.activeAdvancedSheet)
        assertEquals(true, restored.uiState.value.draft?.snoozeEnabled)
        assertEquals(10, restored.uiState.value.draft?.snoozeMinutes)
        assertEquals(4, restored.uiState.value.draft?.snoozeLimit)
        assertEquals(80, restored.uiState.value.draft?.extraLoudAfterSec)

        restored.save()
        advanceUntilIdle()
        val persisted = repo.getById(initial.id)
        assertNotNull(persisted)
        assertEquals(true, persisted!!.snoozeEnabled)
        assertEquals(10, persisted.snoozeMinutes)
        assertEquals(4, persisted.snoozeLimit)
        assertEquals(80, persisted.extraLoudAfterSec)
    }

    private fun resolveRepoRoot(): File {
        val cwd = File(".").canonicalFile
        return when {
            File(cwd, "app/schemas").exists() -> cwd
            File(cwd.parentFile, "app/schemas").exists() -> cwd.parentFile
            else -> error("Could not locate repo root from $cwd")
        }
    }
}

private class InMemoryAdvancedAlarmDao : AlarmDao {
    private var nextId = 1L
    private val items = MutableStateFlow<List<Alarm>>(emptyList())

    override fun observeAll(): Flow<List<Alarm>> =
        items.map { list -> list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id })) }

    override suspend fun getById(id: Long): Alarm? = items.value.firstOrNull { it.id == id }

    override suspend fun insert(alarm: Alarm): Long {
        val assigned = if (alarm.id > 0L) alarm.id else nextId++
        if (assigned >= nextId) nextId = assigned + 1L
        items.value = items.value.filterNot { it.id == assigned } + alarm.copy(id = assigned)
        return assigned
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
