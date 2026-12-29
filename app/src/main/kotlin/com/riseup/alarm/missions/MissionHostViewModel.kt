package com.riseup.alarm.missions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.engine.MissionUiBus
import com.riseup.alarm.engine.SELF_TEST_ALARM_ID
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.RingReason
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MissionHostUiState(
    val isLoading: Boolean = true,
    val missions: List<MissionConfig> = emptyList(),
    val missionIndex: Int = 0,
    val startProgressJson: String = "",
) {
    val totalMissions: Int get() = missions.size.coerceAtLeast(1)
    val currentMission: MissionConfig?
        get() = missions.getOrNull(missionIndex.coerceIn(0, (missions.size - 1).coerceAtLeast(0)))
}

class MissionHostViewModel(
    private val alarmRepository: AlarmRepository,
    private val sessionRepository: SessionRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val logError: (String) -> Unit = { code -> AppLog.log("E", "MissionHost", code) },
    private val onRelapseCompleted: (suspend () -> Unit)? = null,
    private val onWakeCheckMissionCompleted: (suspend () -> Unit)? = null,
    private val onStartMissedCompleted: (suspend () -> Unit)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MissionHostUiState())
    val uiState: StateFlow<MissionHostUiState> = _uiState.asStateFlow()

    private var loadedForKey: Pair<Long, RingReason>? = null
    private var completedIndex: Int = -1

    fun bindSession(session: AlarmSession) {
        val key = session.alarmId to session.ringReason
        if (loadedForKey != key) {
            loadedForKey = key
            completedIndex = -1
            viewModelScope.launch {
                val missions = loadMissionsForSession(session)
                _uiState.value = MissionHostUiState(
                    isLoading = false,
                    missions = missions,
                    missionIndex = session.missionIndex.coerceIn(0, (missions.size - 1).coerceAtLeast(0)),
                    startProgressJson = session.missionProgressJson,
                )
            }
        } else if (!_uiState.value.isLoading) {
            val current = _uiState.value
            val clampedIndex = session.missionIndex.coerceIn(0, (current.missions.size - 1).coerceAtLeast(0))
            if (clampedIndex != current.missionIndex) {
                completedIndex = -1
                _uiState.value = current.copy(
                    missionIndex = clampedIndex,
                    startProgressJson = session.missionProgressJson,
                )
            }
        }
    }

    private suspend fun loadMissionsForSession(session: AlarmSession): List<MissionConfig> {
        if (session.ringReason == RingReason.RELAPSE) {
            return RELAPSE_MISSIONS
        }
        if (session.alarmId == SELF_TEST_ALARM_ID) {
            return SELF_TEST_MISSIONS
        }
        if (session.alarmId <= 0L) {
            return RELAPSE_MISSIONS
        }
        val alarm = withContext(ioDispatcher) { alarmRepository.getById(session.alarmId) }
        val decoded = alarm?.let { decodeMissions(it.missionsJson) }.orEmpty()
        if (decoded.isEmpty()) {
            logError(ERROR_MISSION_FALLBACK)
            return RELAPSE_MISSIONS
        }
        return decoded
    }

    fun onProgress(json: String) {
        val now = clockMillis()
        MissionActivityClock.touch(now)
        MissionUiBus.clearTimeoutMessage()
        viewModelScope.launch(ioDispatcher) {
            sessionRepository.apply(SessionEvent.MissionProgress(json, now = now))
        }
    }

    fun onComplete() {
        viewModelScope.launch(ioDispatcher) {
            completeCurrentMission()
        }
    }

    internal suspend fun completeCurrentMission() {
        val current = _uiState.value
        if (current.isLoading || current.missions.isEmpty()) return
        if (completedIndex == current.missionIndex) return
        completedIndex = current.missionIndex
        val isLast = current.missionIndex >= current.missions.lastIndex

        val now = clockMillis()
        MissionActivityClock.touch(now)
        val reduction = sessionRepository.apply(
            SessionEvent.MissionDone(isLast = isLast, now = now),
        )
        if (reduction is SessionReduction.Ok && reduction.session.state == SessionState.MISSIONS_DONE) {
            when (reduction.session.ringReason) {
                RingReason.RELAPSE -> onRelapseCompleted?.invoke()
                RingReason.WAKE_CHECK -> onWakeCheckMissionCompleted?.invoke()
                RingReason.START_MISSED -> onStartMissedCompleted?.invoke()
                RingReason.ALARM -> Unit
            }
        }
    }

    companion object {
        fun factory(
            alarmRepository: AlarmRepository,
            sessionRepository: SessionRepository,
            onRelapseCompleted: (suspend () -> Unit)? = null,
            onWakeCheckMissionCompleted: (suspend () -> Unit)? = null,
            onStartMissedCompleted: (suspend () -> Unit)? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                MissionHostViewModel(
                    alarmRepository = alarmRepository,
                    sessionRepository = sessionRepository,
                    onRelapseCompleted = onRelapseCompleted,
                    onWakeCheckMissionCompleted = onWakeCheckMissionCompleted,
                    onStartMissedCompleted = onStartMissedCompleted,
                ) as T
        }
    }
}
