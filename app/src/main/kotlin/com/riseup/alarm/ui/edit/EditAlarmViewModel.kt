package com.riseup.alarm.ui.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.AUTO_DISMISS_MIN_RANGE
import com.riseup.alarm.data.AlarmLockedException
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.EXTRA_LOUD_AFTER_SEC_RANGE
import com.riseup.alarm.data.MAX_MUTE_COUNT_RANGE
import com.riseup.alarm.data.MISSION_TIMEOUT_SEC_RANGE
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.NON_TIMELAPSE_PREP_MAX_MINUTES
import com.riseup.alarm.data.PRE_RING_LOCK_OPTIONS
import com.riseup.alarm.data.PreRingLockDebugOverride
import com.riseup.alarm.data.RAMP_SECONDS_RANGE
import com.riseup.alarm.data.SNOOZE_LIMIT_RANGE
import com.riseup.alarm.data.SNOOZE_MINUTES_RANGE
import com.riseup.alarm.data.TIMELAPSE_MINUTES_RANGE
import com.riseup.alarm.data.WAKE_UP_CHECK_WAIT_OPTIONS
import com.riseup.alarm.data.lockedUntil
import com.riseup.alarm.data.validateAlarm
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.ReliabilityGate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ValidationSection {
    TIME,
    LABEL,
    MISSIONS,
    AFTER_WAKEUP,
    ADVANCED,
    SAVE,
}

data class EditAlarmUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val isNewAlarm: Boolean = true,
    val draft: AlarmDraft? = null,
    val initialDraft: AlarmDraft? = null,
    val isSaving: Boolean = false,
    val validationError: AlarmValidationError? = null,
    val validationSection: ValidationSection? = null,
    val saveBlocked: Boolean = false,
    val activeAdvancedSheet: String? = null,
    val lockedUntilMillis: Long? = null,
    val lockError: Boolean = false,
) {
    val isLocked: Boolean
        get() = lockedUntilMillis != null || lockError
    val hasChanges: Boolean
        get() = draft != null && initialDraft != null && draft != initialDraft
}

sealed interface EditAlarmEvent {
    data object Saved : EditAlarmEvent
}

class EditAlarmViewModel(
    private val alarmId: Long?,
    private val savedStateHandle: SavedStateHandle,
    private val repository: AlarmRepository,
    private val scheduler: AlarmSchedulerPort,
    private val reliabilityGate: ReliabilityGate,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isLockBypassed: () -> Boolean = { PreRingLockDebugOverride.ignoreLock },
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditAlarmUiState(isNewAlarm = alarmId == null))
    val uiState: StateFlow<EditAlarmUiState> = _uiState.asStateFlow()

    private val _events = Channel<EditAlarmEvent>(capacity = Channel.BUFFERED)
    val events: Flow<EditAlarmEvent> = _events.receiveAsFlow()

    private val saveInProgress = AtomicBoolean(false)

    init {
        val restoredDraftJson = savedStateHandle.get<String>(KEY_DRAFT_JSON)
        val restoredInitialJson = savedStateHandle.get<String>(KEY_INITIAL_JSON)
        val restoredDraft = restoredDraftJson?.let(::decodeDraft)
        val restoredInitial = restoredInitialJson?.let(::decodeDraft)

        val restoredSheet = savedStateHandle.get<String>(KEY_ADVANCED_SHEET)
        if (restoredDraft != null && restoredInitial != null) {
            _uiState.value = EditAlarmUiState(
                isLoading = false,
                isNewAlarm = restoredDraft.id == 0L,
                draft = restoredDraft,
                initialDraft = restoredInitial,
                activeAdvancedSheet = restoredSheet,
            )
            if (restoredDraft.id != 0L) {
                viewModelScope.launch {
                    val existing = withContext(ioDispatcher) { repository.getById(restoredDraft.id) }
                    val until = if (existing != null && !isLockBypassed()) {
                        lockedUntil(existing, clockMillis(), zoneIdProvider())
                    } else {
                        null
                    }
                    if (until != null) {
                        _uiState.update { it.copy(lockedUntilMillis = until, activeAdvancedSheet = null) }
                    }
                }
            }
        } else if (alarmId == null) {
            val draft = createDefaultDraft(clockMillis(), zoneIdProvider())
            persistDraftState(draft, draft)
            _uiState.value = EditAlarmUiState(
                isLoading = false,
                isNewAlarm = true,
                draft = draft,
                initialDraft = draft,
            )
        } else {
            viewModelScope.launch {
                val alarm = withContext(ioDispatcher) { repository.getById(alarmId) }
                if (alarm == null) {
                    _uiState.value = EditAlarmUiState(
                        isLoading = false,
                        notFound = true,
                        isNewAlarm = false,
                    )
                } else {
                    val draft = alarm.toDraft()
                    persistDraftState(draft, draft)
                    val until = if (isLockBypassed()) null else lockedUntil(alarm, clockMillis(), zoneIdProvider())
                    _uiState.value = EditAlarmUiState(
                        isLoading = false,
                        isNewAlarm = false,
                        draft = draft,
                        initialDraft = draft,
                        lockedUntilMillis = until,
                    )
                }
            }
        }
    }

    private fun persistDraftState(draft: AlarmDraft, initial: AlarmDraft) {
        savedStateHandle[KEY_DRAFT_JSON] = encodeDraft(draft)
        savedStateHandle[KEY_INITIAL_JSON] = encodeDraft(initial)
    }

    private fun updateDraft(
        clearSection: ValidationSection? = null,
        transform: (AlarmDraft) -> AlarmDraft,
    ) {
        _uiState.update { state ->
            if (state.isLocked) return@update state
            val current = state.draft ?: return@update state
            val updated = transform(current)
            savedStateHandle[KEY_DRAFT_JSON] = encodeDraft(updated)
            val shouldClearError = clearSection != null && state.validationSection == clearSection
            state.copy(
                draft = updated,
                validationError = if (shouldClearError) null else state.validationError,
                validationSection = if (shouldClearError) null else state.validationSection,
                saveBlocked = false,
            )
        }
    }

    fun setTime(hour: Int, minute: Int) {
        updateDraft(clearSection = ValidationSection.TIME) { it.copy(hour = hour, minute = minute) }
    }

    fun toggleDay(dayIndex: Int) {
        if (dayIndex !in 0..6) return
        val bit = 1 shl dayIndex
        updateDraft { it.copy(repeatDaysMask = it.repeatDaysMask xor bit) }
    }

    fun setRepeatMask(mask: Int) {
        updateDraft { it.copy(repeatDaysMask = mask and EVERY_DAY_MASK) }
    }

    fun setLabel(label: String) {
        updateDraft(clearSection = ValidationSection.LABEL) { it.copy(label = label) }
    }

    fun addMission(mission: MissionConfig): Boolean {
        val current = _uiState.value.draft ?: return false
        if (current.missions.size >= AppConfig.MAX_MISSIONS) {
            _uiState.update {
                it.copy(
                    validationError = AlarmValidationError.E_TOO_MANY_MISSIONS,
                    validationSection = ValidationSection.MISSIONS,
                )
            }
            return false
        }
        updateDraft(clearSection = ValidationSection.MISSIONS) {
            it.copy(missions = it.missions + mission)
        }
        return true
    }

    fun removeMission(index: Int) {
        updateDraft(clearSection = ValidationSection.MISSIONS) { draft ->
            if (index !in draft.missions.indices) return@updateDraft draft
            draft.copy(missions = draft.missions.toMutableList().apply { removeAt(index) })
        }
    }

    fun moveMissionUp(index: Int) {
        updateDraft(clearSection = ValidationSection.MISSIONS) { draft ->
            if (index !in 1..draft.missions.lastIndex) return@updateDraft draft
            val list = draft.missions.toMutableList()
            val item = list.removeAt(index)
            list.add(index - 1, item)
            draft.copy(missions = list)
        }
    }

    fun moveMissionDown(index: Int) {
        updateDraft(clearSection = ValidationSection.MISSIONS) { draft ->
            if (index !in 0 until draft.missions.lastIndex) return@updateDraft draft
            val list = draft.missions.toMutableList()
            val item = list.removeAt(index)
            list.add(index + 1, item)
            draft.copy(missions = list)
        }
    }

    fun setPrepMinutes(minutes: Int) {
        updateDraft(clearSection = ValidationSection.AFTER_WAKEUP) {
            it.copy(prepMinutes = minutes)
        }
    }

    fun setAwakeMonitorEnabled(enabled: Boolean) {
        updateDraft { it.copy(awakeMonitorEnabled = enabled) }
    }

    fun setRingtoneUri(uri: String?) {
        updateDraft { it.copy(ringtoneUri = uri) }
    }

    fun setRampVolume(enabled: Boolean) {
        updateDraft { it.copy(rampVolume = enabled) }
    }

    fun setVibrate(enabled: Boolean) {
        updateDraft { it.copy(vibrate = enabled) }
    }

    fun openAdvancedSheet(sheetKey: String?) {
        if (sheetKey != null && _uiState.value.isLocked) return
        savedStateHandle[KEY_ADVANCED_SHEET] = sheetKey
        _uiState.update { it.copy(activeAdvancedSheet = sheetKey) }
    }

    fun setExtraLoudEnabled(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(extraLoudEnabled = enabled) }
    }

    fun setExtraLoudAfterSec(seconds: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(extraLoudAfterSec = seconds.coerceIn(EXTRA_LOUD_AFTER_SEC_RANGE))
        }
    }

    fun setLabelVoiceEnabled(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(labelVoiceEnabled = enabled) }
    }

    fun setAutoDismissMin(minutes: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(autoDismissMin = minutes.coerceIn(AUTO_DISMISS_MIN_RANGE))
        }
    }

    fun setRampSeconds(seconds: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(rampSeconds = seconds.coerceIn(RAMP_SECONDS_RANGE))
        }
    }

    fun setMissionTimeoutSec(seconds: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(missionTimeoutSec = seconds.coerceIn(MISSION_TIMEOUT_SEC_RANGE))
        }
    }

    fun setMuteDuringMission(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(muteDuringMission = enabled) }
    }

    fun setMaxMuteCount(count: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(maxMuteCount = count.coerceIn(MAX_MUTE_COUNT_RANGE))
        }
    }

    fun setSnoozeEnabled(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(snoozeEnabled = enabled) }
    }

    fun setSnoozeMinutes(minutes: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(snoozeMinutes = minutes.coerceIn(SNOOZE_MINUTES_RANGE))
        }
    }

    fun setSnoozeLimit(limit: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(snoozeLimit = limit.coerceIn(SNOOZE_LIMIT_RANGE))
        }
    }

    fun setPreRingLockMin(minutes: Int) {
        if (minutes !in PRE_RING_LOCK_OPTIONS) return
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(preRingLockMin = minutes) }
    }

    fun setWakeUpCheckEnabled(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(wakeUpCheckEnabled = enabled) }
    }

    fun setWakeUpCheckWaitMin(minutes: Int) {
        if (minutes !in WAKE_UP_CHECK_WAIT_OPTIONS) return
        updateDraft(clearSection = ValidationSection.ADVANCED) { it.copy(wakeUpCheckWaitMin = minutes) }
    }

    fun setTimelapseEnabled(enabled: Boolean) {
        updateDraft(clearSection = ValidationSection.ADVANCED) { draft ->
            val adjustedPrep = if (enabled) {
                draft.prepMinutes.coerceIn(AppConfig.TL_PREP_MIN, AppConfig.PREP_MAX_MINUTES)
            } else {
                draft.prepMinutes.coerceIn(0, NON_TIMELAPSE_PREP_MAX_MINUTES)
            }
            draft.copy(
                timelapseEnabled = enabled,
                prepMinutes = adjustedPrep,
            )
        }
    }

    fun setTimelapseMinutes(minutes: Int) {
        updateDraft(clearSection = ValidationSection.ADVANCED) {
            it.copy(timelapseMinutes = minutes.coerceIn(TIMELAPSE_MINUTES_RANGE))
        }
    }

    fun save() {
        val currentDraft = _uiState.value.draft ?: return
        if (!saveInProgress.compareAndSet(false, true)) return

        val candidateAlarm = currentDraft.toAlarm(createdAtFallback = clockMillis())
        val error = validateAlarm(candidateAlarm)
        if (error != null) {
            saveInProgress.set(false)
            _uiState.update {
                it.copy(
                    validationError = error,
                    validationSection = error.toSection(),
                )
            }
            return
        }

        if (!reliabilityGate.canSave()) {
            saveInProgress.set(false)
            _uiState.update {
                it.copy(
                    saveBlocked = true,
                    validationSection = ValidationSection.SAVE,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSaving = true,
                validationError = null,
                validationSection = null,
                saveBlocked = false,
            )
        }

        viewModelScope.launch {
            try {
                val savedResult = withContext(ioDispatcher) {
                    if (candidateAlarm.id == 0L) {
                        Result.success(repository.insert(candidateAlarm))
                    } else {
                        repository.update(candidateAlarm).map { candidateAlarm.id }
                    }
                }
                val savedId = savedResult.getOrNull()
                if (savedId != null) {
                    scheduler.schedule(savedId)
                    _events.send(EditAlarmEvent.Saved)
                } else {
                    val triggerMillis = (savedResult.exceptionOrNull() as? AlarmLockedException)?.triggerMillis
                    _uiState.update {
                        it.copy(
                            lockError = true,
                            lockedUntilMillis = triggerMillis ?: it.lockedUntilMillis,
                            activeAdvancedSheet = null,
                        )
                    }
                }
            } finally {
                saveInProgress.set(false)
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun AlarmValidationError.toSection(): ValidationSection = when (this) {
        AlarmValidationError.E_TIME_RANGE -> ValidationSection.TIME
        AlarmValidationError.E_LABEL_TOO_LONG -> ValidationSection.LABEL
        AlarmValidationError.E_NO_MISSION,
        AlarmValidationError.E_TOO_MANY_MISSIONS,
        AlarmValidationError.E_MISSION_PARAM,
        AlarmValidationError.E_QR_MISSING,
        AlarmValidationError.E_QR_LABEL,
        AlarmValidationError.E_PHOTO_MISSING,
        AlarmValidationError.E_PHOTO_LABEL,
        -> ValidationSection.MISSIONS
        AlarmValidationError.E_PREP_RANGE,
        AlarmValidationError.E_PREP_RANGE_TL,
        -> ValidationSection.AFTER_WAKEUP
        AlarmValidationError.E_EXTRA_LOUD_RANGE,
        AlarmValidationError.E_RAMP_RANGE,
        AlarmValidationError.E_MISSION_TIMEOUT_RANGE,
        AlarmValidationError.E_AUTO_DISMISS_RANGE,
        AlarmValidationError.E_MUTE_LIMIT_RANGE,
        AlarmValidationError.E_SNOOZE_RANGE,
        AlarmValidationError.E_SNOOZE_LIMIT_RANGE,
        AlarmValidationError.E_LOCK_VALUE,
        AlarmValidationError.E_WAKE_WAIT,
        AlarmValidationError.E_TL_RANGE,
        -> ValidationSection.ADVANCED
    }

    companion object {
        const val KEY_DRAFT_JSON = "riseup_edit_draft_json"
        const val KEY_INITIAL_JSON = "riseup_edit_initial_json"
        const val KEY_ADVANCED_SHEET = "riseup_edit_advanced_sheet"

        fun factory(
            alarmId: Long?,
            repository: AlarmRepository,
            scheduler: AlarmSchedulerPort,
            reliabilityGate: ReliabilityGate,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T = EditAlarmViewModel(
                alarmId = alarmId,
                savedStateHandle = extras.createSavedStateHandle(),
                repository = repository,
                scheduler = scheduler,
                reliabilityGate = reliabilityGate,
            ) as T
        }
    }
}
