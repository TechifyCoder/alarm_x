package com.riseup.alarm.ui.setup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.reliability.ReliabilitySignalReader
import com.riseup.alarm.reliability.ReliabilityStore
import com.riseup.alarm.reliability.ReliabilitySystemSignals
import com.riseup.alarm.reliability.launchTargetsWithFallback
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
class SetupWizardLogicTest {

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
    fun stepListMatrix_printsAllCombinations() {
        val apis = listOf(26, 31, 33, 34, 35)
        val manufacturers = listOf("xiaomi", "samsung", "google")
        val bools = listOf(false, true)

        val sb = StringBuilder()
        sb.appendLine("=== SETUP WIZARD STEP MATRIX ===")
        for (api in apis) {
            for (oem in manufacturers) {
                for (running in bools) {
                    for (timelapse in bools) {
                        val signals = SetupWizardSignals(
                            sdkInt = api,
                            manufacturer = oem,
                            hasPostNotificationsPermission = false,
                            canScheduleExactAlarms = false,
                            hasUseExactAlarmPermission = false,
                            canUseFullScreenIntent = false,
                            isIgnoringBatteryOptimizations = false,
                            autostartConfirmed = false,
                            dndConfirmed = false,
                            hasRunningMission = running,
                            hasActivityRecognitionPermission = false,
                            hasTimelapseAlarm = timelapse,
                            hasCameraPermission = false,
                            hasAccessibilityShield = false,
                        )
                        val stepKeys = buildSetupSteps(signals).map { it.id.key }
                        sb.appendLine("API=$api oem=$oem running=$running timelapse=$timelapse -> $stepKeys")

                        // Assertions per spec
                        assertEquals(api >= 33, "notifications" in stepKeys)
                        assertEquals(api >= 31, "alarms" in stepKeys)
                        assertEquals(api >= 34, "lockscreen" in stepKeys)
                        assertTrue("battery" in stepKeys)
                        assertEquals(oem == "xiaomi", "autostart" in stepKeys)
                        assertTrue("dnd" in stepKeys)
                        assertEquals(running, "activity" in stepKeys)
                        assertEquals(timelapse, "camera" in stepKeys)
                        assertTrue("shield" in stepKeys)
                    }
                }
            }
        }
        println(sb.toString().trimEnd())
    }

    @Test
    fun criticalStepsCannotBeSkipped_optionalCan() {
        val signals = SetupWizardSignals(
            sdkInt = 35,
            manufacturer = "xiaomi",
            hasPostNotificationsPermission = false,
            canScheduleExactAlarms = false,
            hasUseExactAlarmPermission = false,
            canUseFullScreenIntent = false,
            isIgnoringBatteryOptimizations = false,
            autostartConfirmed = false,
            dndConfirmed = false,
            hasRunningMission = true,
            hasActivityRecognitionPermission = false,
            hasTimelapseAlarm = true,
            hasCameraPermission = false,
            hasAccessibilityShield = false,
        )
        val steps = buildSetupSteps(signals)
        steps.forEach { step ->
            when (step.id) {
                SetupStepId.NOTIFICATIONS,
                SetupStepId.ALARMS,
                SetupStepId.LOCKSCREEN,
                SetupStepId.BATTERY,
                -> assertFalse("${step.id} should not be skippable", canSkipSetupStep(step))
                else -> assertTrue("${step.id} should be skippable", canSkipSetupStep(step))
            }
        }
    }

    @Test
    fun everyInstructionLine_hasAtMost12Words() {
        val fixedLines = listOf(
            "1. Tap Allow.",
            "2. If a box appears, tap Allow again.",
            "1. Tap Open settings.",
            "2. Tap Notifications.",
            "3. Turn on All Riseup notifications.",
            "2. Find Riseup in the list.",
            "3. Turn on Allow.",
            "2. Turn on Allow full screen notifications.",
            "2. If a box appears, choose Allow.",
            "2. Open Battery.",
            "3. Choose Unrestricted.",
            "2. Open Alarms or Exceptions.",
            "3. Turn on Alarms.",
            "2. Choose Allow on the box.",
            "2. Choose While using the app.",
            "1. Tap I understand.",
            "2. Tap Open app info.",
            "3. Tap the three dots, then Allow restricted settings.",
            "4. Tap Open accessibility settings.",
            "5. Tap Riseup and turn it on.",
        )
        val oemLines = listOf("xiaomi", "oppo", "vivo", "huawei", "samsung")
            .flatMap { shortOemAutostartSteps(it) }
        (fixedLines + oemLines).forEach { line ->
            val words = countWordsInLine(line)
            assertTrue("Line exceeds 12 words ($words): '$line'", words <= 12)
        }
    }

    @Test
    fun missingSettingsIntent_fallsBackWithoutCrash() {
        var fallbackCalled = false
        val ok = launchTargetsWithFallback(
            targets = listOf("broken_intent_1", "broken_intent_2"),
            starter = { error("ActivityNotFound") },
            fallbackAppDetails = { fallbackCalled = true },
            logWarn = {},
        )
        assertTrue(ok)
        assertTrue(fallbackCalled)
    }

    @Test
    fun viewModel_refreshesDoneOnResume_handlesPermanentDenial_andSurvivesProcessDeath() = runTest(testDispatcher) {
        val tempDir = Files.createTempDirectory("riseup_wizard_test").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(tempDir, "rel.preferences_pb") },
            )
            val store = ReliabilityStore(dataStore)
            val repo = AlarmRepository(EmptyAlarmDao())

            val signalsFlow = MutableStateFlow(
                ReliabilitySystemSignals(
                    sdkInt = 35,
                    hasPostNotificationsPermission = false,
                    canScheduleExactAlarms = true,
                    hasUseExactAlarmPermission = true,
                    canUseFullScreenIntent = true,
                    isIgnoringBatteryOptimizations = false,
                    autostartConfirmed = false,
                    hasRunningMission = false,
                    hasActivityRecognitionPermission = true,
                ),
            )
            val reader = ReliabilitySignalReader { autostart, _ ->
                signalsFlow.value.copy(autostartConfirmed = autostart)
            }

            val savedState = SavedStateHandle()
            val vm = SetupWizardViewModel(
                savedStateHandle = savedState,
                signalReader = reader,
                reliabilityStore = store,
                alarmRepository = repo,
                startAtFirstMissingCritical = false,
                manufacturer = "xiaomi",
            )
            advanceUntilIdle()
            assertEquals(SetupStepId.NOTIFICATIONS, vm.uiState.value.currentStep?.id)
            assertFalse(vm.uiState.value.currentStep!!.done)

            // Permanent denial switches UI flag cleanly
            vm.markNotificationsPermanentlyDenied()
            assertTrue(vm.uiState.value.notificationsPermanentlyDenied)

            // Grant notification permission and simulate onResume refresh
            signalsFlow.value = signalsFlow.value.copy(hasPostNotificationsPermission = true)
            vm.refresh()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.currentStep!!.done)

            // Advance to battery step
            vm.goNext()
            advanceUntilIdle()
            assertEquals(SetupStepId.BATTERY, vm.uiState.value.currentStep?.id)
            val savedIdx = savedState.get<Int>(SetupWizardViewModel.KEY_STEP_INDEX)
            assertEquals(1, savedIdx)

            // Simulate process death restoring SavedStateHandle
            val restoredVm = SetupWizardViewModel(
                savedStateHandle = savedState,
                signalReader = reader,
                reliabilityStore = store,
                alarmRepository = repo,
                startAtFirstMissingCritical = false,
                manufacturer = "xiaomi",
            )
            advanceUntilIdle()
            assertEquals(1, restoredVm.uiState.value.currentStepIndex)
            assertEquals(SetupStepId.BATTERY, restoredVm.uiState.value.currentStep?.id)

            // Verify critical step cannot skip
            restoredVm.skipCurrentStep()
            assertEquals(1, restoredVm.uiState.value.currentStepIndex)

            // Verify manual autostart confirmation flips to Done
            signalsFlow.value = signalsFlow.value.copy(isIgnoringBatteryOptimizations = true)
            restoredVm.refresh()
            advanceUntilIdle()
            restoredVm.goNext()
            advanceUntilIdle()
            assertEquals(SetupStepId.AUTOSTART, restoredVm.uiState.value.currentStep?.id)
            assertFalse(restoredVm.uiState.value.currentStep!!.done)
            restoredVm.markAutostartDone()
            advanceUntilIdle()
            assertTrue(restoredVm.uiState.value.currentStep!!.done)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

private class EmptyAlarmDao : AlarmDao {
    override fun observeAll(): Flow<List<Alarm>> = flowOf(emptyList())
    override suspend fun getById(id: Long): Alarm? = null
    override suspend fun insert(alarm: Alarm): Long = 1L
    override suspend fun update(alarm: Alarm) = Unit
    override suspend fun deleteById(id: Long) = Unit
    override suspend fun setEnabled(id: Long, enabled: Boolean) = Unit
}
