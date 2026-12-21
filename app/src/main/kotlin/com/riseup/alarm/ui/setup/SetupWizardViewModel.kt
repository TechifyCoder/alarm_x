package com.riseup.alarm.ui.setup

import android.content.Context
import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.reliability.ReliabilityLabel
import com.riseup.alarm.reliability.ReliabilityScore
import com.riseup.alarm.reliability.ReliabilitySignalReader
import com.riseup.alarm.reliability.ReliabilityStore
import com.riseup.alarm.reliability.evaluateReliability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SetupWizardUiState(
    val isLoading: Boolean = true,
    val steps: List<SetupStepSpec> = emptyList(),
    val currentStepIndex: Int = 0,
    val reliabilityScore: ReliabilityScore = ReliabilityScore(
        percent = 100,
        label = ReliabilityLabel.ROCK_SOLID,
        earnedWeight = 0,
        totalWeight = 0,
    ),
    val notificationsPermanentlyDenied: Boolean = false,
    val batteryFallbackMode: Boolean = false,
    val activityPermanentlyDenied: Boolean = false,
    val shieldUnderstood: Boolean = false,
    val selfTestArmed: Boolean = false,
) {
    val isCompleteStep: Boolean
        get() = !isLoading && currentStepIndex >= steps.size

    val currentStep: SetupStepSpec?
        get() = if (!isLoading && currentStepIndex in steps.indices) steps[currentStepIndex] else null
}

suspend fun readSetupWizardSignals(
    signalReader: ReliabilitySignalReader,
    reliabilityStore: ReliabilityStore,
    alarmRepository: AlarmRepository,
    manufacturer: String = Build.MANUFACTURER,
    hasTimelapseAlarm: Boolean = false,
    hasCameraPermission: Boolean = false,
): SetupWizardSignals {
    val prefs = reliabilityStore.current()
    val alarms = runCatching { alarmRepository.observeAll().first() }.getOrDefault(emptyList())
    val hasRunning = alarms.any { alarm ->
        decodeMissions(alarm.missionsJson).any { it is MissionConfig.Running }
    }
    val sys = signalReader.readSignals(
        autostartConfirmed = prefs.autostartConfirmed,
        hasRunningMission = hasRunning,
    )
    return SetupWizardSignals(
        sdkInt = sys.sdkInt,
        manufacturer = manufacturer,
        hasPostNotificationsPermission = sys.hasPostNotificationsPermission,
        canScheduleExactAlarms = sys.canScheduleExactAlarms,
        hasUseExactAlarmPermission = sys.hasUseExactAlarmPermission,
        canUseFullScreenIntent = sys.canUseFullScreenIntent,
        isIgnoringBatteryOptimizations = sys.isIgnoringBatteryOptimizations,
        autostartConfirmed = prefs.autostartConfirmed,
        dndConfirmed = prefs.dndConfirmed,
        hasRunningMission = hasRunning,
        hasActivityRecognitionPermission = sys.hasActivityRecognitionPermission,
        hasTimelapseAlarm = hasTimelapseAlarm,
        hasCameraPermission = hasCameraPermission,
        hasAccessibilityShield = sys.hasAccessibilityShield,
    )
}

class SetupWizardViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val signalReader: ReliabilitySignalReader,
    private val reliabilityStore: ReliabilityStore,
    private val alarmRepository: AlarmRepository,
    private val startAtFirstMissingCritical: Boolean = false,
    private val manufacturer: String = Build.MANUFACTURER,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupWizardUiState())
    val uiState: StateFlow<SetupWizardUiState> = _uiState.asStateFlow()

    private var frozenStepIds: List<SetupStepId> = savedStateHandle.get<ArrayList<String>>(KEY_STEP_IDS)
        ?.mapNotNull { key -> SetupStepId.entries.firstOrNull { it.key == key } }
        ?: emptyList()

    init {
        viewModelScope.launch {
            loadOrRefresh(isInitial = true)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            loadOrRefresh(isInitial = false)
        }
    }

    private suspend fun loadOrRefresh(isInitial: Boolean) {
        val signals = readSetupWizardSignals(
            signalReader = signalReader,
            reliabilityStore = reliabilityStore,
            alarmRepository = alarmRepository,
            manufacturer = manufacturer,
        )
        val reliability = evaluateReliability(
            signalReader.readSignals(
                autostartConfirmed = signals.autostartConfirmed,
                hasRunningMission = signals.hasRunningMission,
            ),
        )

        val steps: List<SetupStepSpec>
        val targetIndex: Int
        if (frozenStepIds.isEmpty()) {
            steps = buildSetupSteps(signals)
            frozenStepIds = steps.map { it.id }
            savedStateHandle[KEY_STEP_IDS] = ArrayList(frozenStepIds.map { it.key })
            val savedIndex = savedStateHandle.get<Int>(KEY_STEP_INDEX)
            targetIndex = when {
                savedIndex != null -> savedIndex.coerceIn(0, steps.size)
                startAtFirstMissingCritical -> findFirstMissingCriticalStepIndex(steps)
                else -> 0
            }
            savedStateHandle[KEY_STEP_INDEX] = targetIndex
        } else {
            steps = refreshSetupStepStatuses(frozenStepIds, signals)
            val currentIdx = if (isInitial) {
                savedStateHandle.get<Int>(KEY_STEP_INDEX)
                    ?: if (startAtFirstMissingCritical) findFirstMissingCriticalStepIndex(steps) else 0
            } else {
                _uiState.value.currentStepIndex
            }
            targetIndex = currentIdx.coerceIn(0, steps.size)
            savedStateHandle[KEY_STEP_INDEX] = targetIndex
        }

        _uiState.update { prev ->
            prev.copy(
                isLoading = false,
                steps = steps,
                currentStepIndex = targetIndex,
                reliabilityScore = reliability.score,
                shieldUnderstood = savedStateHandle.get<Boolean>(KEY_SHIELD_UNDERSTOOD)
                    ?: prev.shieldUnderstood,
                batteryFallbackMode = savedStateHandle.get<Boolean>(KEY_BATTERY_FALLBACK)
                    ?: prev.batteryFallbackMode,
            )
        }
    }

    fun goNext() {
        val state = _uiState.value
        val next = (state.currentStepIndex + 1).coerceAtMost(state.steps.size)
        savedStateHandle[KEY_STEP_INDEX] = next
        _uiState.update { it.copy(currentStepIndex = next) }
    }

    fun skipCurrentStep() {
        val step = _uiState.value.currentStep ?: return
        if (!canSkipSetupStep(step)) return
        goNext()
    }

    fun goBack(): Boolean {
        val current = _uiState.value.currentStepIndex
        if (current <= 0) return false
        val prev = current - 1
        savedStateHandle[KEY_STEP_INDEX] = prev
        _uiState.update { it.copy(currentStepIndex = prev) }
        return true
    }

    fun markNotificationsPermanentlyDenied() {
        _uiState.update { it.copy(notificationsPermanentlyDenied = true) }
    }

    fun markActivityPermanentlyDenied() {
        _uiState.update { it.copy(activityPermanentlyDenied = true) }
    }

    fun enableBatteryFallbackMode() {
        savedStateHandle[KEY_BATTERY_FALLBACK] = true
        _uiState.update { it.copy(batteryFallbackMode = true) }
    }

    fun setShieldUnderstood(understood: Boolean) {
        savedStateHandle[KEY_SHIELD_UNDERSTOOD] = understood
        _uiState.update { it.copy(shieldUnderstood = understood) }
    }

    fun markAutostartDone() {
        viewModelScope.launch {
            reliabilityStore.setAutostartConfirmed(true)
            refresh()
        }
    }

    fun markDndDone() {
        viewModelScope.launch {
            reliabilityStore.setDndConfirmed(true)
            refresh()
        }
    }

    fun markSelfTestArmed() {
        _uiState.update { it.copy(selfTestArmed = true) }
    }

    fun markNotificationAsked() {
        viewModelScope.launch {
            reliabilityStore.markNotificationPermissionAsked()
        }
    }

    fun markActivityAsked() {
        viewModelScope.launch {
            reliabilityStore.markActivityPermissionAsked()
        }
    }

    companion object {
        const val KEY_STEP_INDEX = "setup_step_index"
        const val KEY_STEP_IDS = "setup_step_ids"
        const val KEY_SHIELD_UNDERSTOOD = "setup_shield_understood"
        const val KEY_BATTERY_FALLBACK = "setup_battery_fallback"

        fun factory(
            signalReader: ReliabilitySignalReader,
            reliabilityStore: ReliabilityStore,
            alarmRepository: AlarmRepository,
            startAtFirstMissingCritical: Boolean,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T = SetupWizardViewModel(
                savedStateHandle = extras.createSavedStateHandle(),
                signalReader = signalReader,
                reliabilityStore = reliabilityStore,
                alarmRepository = alarmRepository,
                startAtFirstMissingCritical = startAtFirstMissingCritical,
            ) as T
        }
    }
}
