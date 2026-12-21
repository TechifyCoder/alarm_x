package com.riseup.alarm.ui.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PreRingLockDebugOverride
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.data.lockedUntil
import com.riseup.alarm.engine.AlarmSchedulerPort
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class AlarmCardUiModel(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val repeatDaysMask: Int,
    val label: String,
    val enabled: Boolean,
    val missions: List<MissionConfig>,
    val rawAlarm: Alarm,
    val lockedUntilMillis: Long? = null,
)

@Immutable
data class HeroTimerState(
    val nextTriggerMillis: Long? = null,
    val nextAlarm: Alarm? = null,
    val nowMillis: Long = 0L,
)

@Immutable
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data object Error : HomeUiState
    @Immutable
    data class Content(
        val nextTriggerMillis: Long?,
        val alarms: List<Alarm>,
        val nextAlarm: Alarm? = null,
        val nowMillis: Long = 0L,
        val alarmRows: List<AlarmCardUiModel> = emptyList(),
    ) : HomeUiState
}

sealed interface HomeEvent {
    data class AlarmDeleted(val alarm: Alarm) : HomeEvent
    data object AlarmLocked : HomeEvent
}

private data class ToggleRequest(
    val alarmId: Long,
    val enabled: Boolean,
    val generation: Long,
)

private sealed interface AlarmsLoadState {
    data object Loading : AlarmsLoadState
    data object Error : AlarmsLoadState
    data class Loaded(val alarms: List<Alarm>) : AlarmsLoadState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: AlarmRepository,
    private val scheduler: AlarmSchedulerPort,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val tickIntervalMs: Long = TICK_INTERVAL_MS,
    private val ignoreLockFlow: Flow<Boolean> = PreRingLockDebugOverride.ignoreLockFlow,
) : ViewModel() {

    private val isStarted = MutableStateFlow(false)
    private val retryTrigger = MutableStateFlow(0)
    private val pendingToggles = MutableStateFlow<Map<Long, Pair<Long, Boolean>>>(emptyMap())
    private var nextGeneration = 0L
    private val toggleChannel = Channel<ToggleRequest>(capacity = Channel.UNLIMITED)

    private val _events = Channel<HomeEvent>(capacity = Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    private val tickerFlow: Flow<Long> = isStarted.flatMapLatest { started ->
        flow {
            emit(clockMillis())
            while (started && currentCoroutineContext().isActive) {
                delay(tickIntervalMs)
                emit(clockMillis())
            }
        }
    }

    private val alarmsFlow: Flow<AlarmsLoadState> = retryTrigger.flatMapLatest {
        repository.observeAll()
            .map<List<Alarm>, AlarmsLoadState> { AlarmsLoadState.Loaded(it) }
            .catch { emit(AlarmsLoadState.Error) }
    }

    private val effectiveAlarmsFlow: Flow<AlarmsLoadState> = combine(
        alarmsFlow,
        pendingToggles,
    ) { loadState, pending ->
        when (loadState) {
            AlarmsLoadState.Loading -> AlarmsLoadState.Loading
            AlarmsLoadState.Error -> AlarmsLoadState.Error
            is AlarmsLoadState.Loaded -> AlarmsLoadState.Loaded(
                alarms = loadState.alarms.map { alarm ->
                    val override = pending[alarm.id]
                    if (override != null) alarm.copy(enabled = override.second) else alarm
                },
            )
        }
    }

    val heroTimerState: StateFlow<HeroTimerState> = combine(
        effectiveAlarmsFlow,
        tickerFlow,
    ) { loadState, nowMillis ->
        if (loadState is AlarmsLoadState.Loaded && loadState.alarms.isNotEmpty()) {
            val nextSummary = findNextAlarm(
                alarms = loadState.alarms,
                nowMillis = nowMillis,
                zoneId = zoneIdProvider(),
            )
            HeroTimerState(
                nextTriggerMillis = nextSummary?.triggerMillis,
                nextAlarm = nextSummary?.alarm,
                nowMillis = nowMillis,
            )
        } else {
            HeroTimerState(nowMillis = nowMillis)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HeroTimerState(),
    )

    val uiState: StateFlow<HomeUiState> = combine(
        effectiveAlarmsFlow,
        tickerFlow,
        ignoreLockFlow,
    ) { loadState, nowMillis, ignoreLock ->
        when (loadState) {
            AlarmsLoadState.Loading -> HomeUiState.Loading
            AlarmsLoadState.Error -> HomeUiState.Error
            is AlarmsLoadState.Loaded -> {
                if (loadState.alarms.isEmpty()) {
                    HomeUiState.Empty
                } else {
                    val zoneId = zoneIdProvider()
                    val nextSummary = findNextAlarm(
                        alarms = loadState.alarms,
                        nowMillis = nowMillis,
                        zoneId = zoneId,
                    )
                    val rows = loadState.alarms.map { alarm ->
                        AlarmCardUiModel(
                            id = alarm.id,
                            hour = alarm.hour,
                            minute = alarm.minute,
                            repeatDaysMask = alarm.repeatDaysMask,
                            label = alarm.label,
                            enabled = alarm.enabled,
                            missions = decodeMissions(alarm.missionsJson),
                            rawAlarm = alarm,
                            lockedUntilMillis = if (ignoreLock) null else lockedUntil(alarm, nowMillis, zoneId),
                        )
                    }
                    HomeUiState.Content(
                        nextTriggerMillis = nextSummary?.triggerMillis,
                        alarms = loadState.alarms,
                        nextAlarm = nextSummary?.alarm,
                        nowMillis = nowMillis,
                        alarmRows = rows,
                    )
                }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState.Loading,
    )

    init {
        viewModelScope.launch(ioDispatcher) {
            for (request in toggleChannel) {
                val result = repository.setEnabled(request.alarmId, request.enabled)
                if (result.isSuccess) {
                    if (request.enabled) {
                        scheduler.schedule(request.alarmId)
                    } else {
                        scheduler.cancel(request.alarmId)
                    }
                } else {
                    _events.send(HomeEvent.AlarmLocked)
                }
                pendingToggles.update { current ->
                    val latest = current[request.alarmId]
                    if (latest != null && latest.first == request.generation) {
                        current - request.alarmId
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setStarted(started: Boolean) {
        isStarted.value = started
    }

    fun retry() {
        retryTrigger.update { it + 1 }
    }

    fun toggleAlarm(alarmId: Long, enabled: Boolean) {
        val generation = ++nextGeneration
        pendingToggles.update { it + (alarmId to (generation to enabled)) }
        toggleChannel.trySend(ToggleRequest(alarmId, enabled, generation))
    }

    fun deleteAlarm(alarm: Alarm) {
        viewModelScope.launch(ioDispatcher) {
            val result = repository.deleteById(alarm.id)
            if (result.isSuccess) {
                scheduler.cancel(alarm.id)
                _events.send(HomeEvent.AlarmDeleted(alarm))
            } else {
                _events.send(HomeEvent.AlarmLocked)
            }
        }
    }

    fun undoDelete(alarm: Alarm) {
        viewModelScope.launch(ioDispatcher) {
            repository.insert(alarm)
            if (alarm.enabled) {
                scheduler.schedule(alarm.id)
            }
        }
    }

    fun duplicateAlarm(alarm: Alarm) {
        viewModelScope.launch(ioDispatcher) {
            val copy = buildDuplicateAlarm(alarm, clockMillis())
            repository.insert(copy)
        }
    }

    companion object {
        const val TICK_INTERVAL_MS = 30_000L

        fun factory(
            repository: AlarmRepository,
            scheduler: AlarmSchedulerPort,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HomeViewModel(repository = repository, scheduler = scheduler) as T
        }
    }
}
