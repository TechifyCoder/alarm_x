package com.riseup.alarm.ui.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.AlarmValidationError
import com.riseup.alarm.data.MissionConfig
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
) {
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

        if (restoredDraft != null && restoredInitial != null) {
            _uiState.value = EditAlarmUiState(
                isLoading = false,
                isNewAlarm = restoredDraft.id == 0L,
                draft = restoredDraft,
                initialDraft = restoredInitial,
            )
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
                    _uiState.value = EditAlarmUiState(
                        isLoading = false,
                        isNewAlarm = false,
                        draft = draft,
                        initialDraft = draft,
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
                val savedId = withContext(ioDispatcher) {
                    if (candidateAlarm.id == 0L) {
                        repository.insert(candidateAlarm)
                    } else {
                        repository.update(candidateAlarm)
                        candidateAlarm.id
                    }
                }
                scheduler.schedule(savedId)
                _events.send(EditAlarmEvent.Saved)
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
        -> ValidationSection.MISSIONS
        AlarmValidationError.E_PREP_RANGE -> ValidationSection.AFTER_WAKEUP
    }

    companion object {
        const val KEY_DRAFT_JSON = "riseup_edit_draft_json"
        const val KEY_INITIAL_JSON = "riseup_edit_initial_json"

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
