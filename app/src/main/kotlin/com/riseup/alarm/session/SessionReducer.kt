package com.riseup.alarm.session

const val ERROR_ILLEGAL_TRANSITION = "E_ILLEGAL_TRANSITION"
const val ERROR_SESSION_ACTIVE = "E_SESSION_ACTIVE"

private val ACTIVE_STATES: Set<SessionState> = setOf(
    SessionState.RINGING,
    SessionState.MISSION,
    SessionState.MISSIONS_DONE,
    SessionState.PREP,
    SessionState.MONITORING,
    SessionState.WAKE_WAIT,
    SessionState.WAKE_CHECK,
    SessionState.TL_START,
)

sealed interface SessionEvent {
    data class Fire(val alarmId: Long, val now: Long) : SessionEvent
    data object StartMission : SessionEvent
    data class StartMissionAt(val now: Long, val usedMute: Boolean = false) : SessionEvent
    data class MissionProgress(val json: String, val now: Long = 0L) : SessionEvent
    data class MissionTouch(val now: Long) : SessionEvent
    data class MissionDone(val isLast: Boolean, val now: Long = 0L) : SessionEvent
    data class MissionTimeoutReset(val now: Long) : SessionEvent
    data class StartPrep(val prepEndsAt: Long) : SessionEvent
    data class StartMonitor(
        val monitorEndsAt: Long,
        val mode: MonitorMode = MonitorMode.SCREEN,
    ) : SessionEvent
    data class SetMonitorMode(val mode: MonitorMode) : SessionEvent
    data class SetTimelapseUri(val uri: String) : SessionEvent
    data class Relapse(val now: Long) : SessionEvent
    data object MonitorDone : SessionEvent
    data object Finish : SessionEvent
    data class EmergencyExit(val beyondLimit: Boolean) : SessionEvent
    data object BootInterrupted : SessionEvent
    data class AutoDismiss(val now: Long) : SessionEvent
    data class Snooze(val now: Long, val until: Long) : SessionEvent
    data class SnoozeEnd(val now: Long) : SessionEvent
    data class StartWakeWait(val endsAt: Long) : SessionEvent
    data class WakeWaitEnded(val deadline: Long) : SessionEvent
    data class WakeCheckFailed(val now: Long) : SessionEvent
    data class StartTlWait(val deadline: Long) : SessionEvent
    data class TlStarted(
        val monitorEndsAt: Long,
        val mode: MonitorMode = MonitorMode.STAND,
    ) : SessionEvent
    data class TlStartMissed(val now: Long) : SessionEvent
    data object Clear : SessionEvent

    val logName: String
        get() = when (this) {
            is Fire -> "Fire"
            StartMission -> "StartMission"
            is StartMissionAt -> "StartMission"
            is MissionProgress -> "MissionProgress"
            is MissionTouch -> "MissionTouch"
            is MissionDone -> "MissionDone"
            is MissionTimeoutReset -> "MissionTimeoutReset"
            is StartPrep -> "StartPrep"
            is StartMonitor -> "StartMonitor"
            is SetMonitorMode -> "SetMonitorMode"
            is SetTimelapseUri -> "SetTimelapseUri"
            is Relapse -> "Relapse"
            MonitorDone -> "MonitorDone"
            Finish -> "Finish"
            is EmergencyExit -> "EmergencyExit"
            BootInterrupted -> "BootInterrupted"
            is AutoDismiss -> "AutoDismiss"
            is Snooze -> "Snooze"
            is SnoozeEnd -> "SnoozeEnd"
            is StartWakeWait -> "StartWakeWait"
            is WakeWaitEnded -> "WakeWaitEnded"
            is WakeCheckFailed -> "WakeCheckFailed"
            is StartTlWait -> "StartTlWait"
            is TlStarted -> "TlStarted"
            is TlStartMissed -> "TlStartMissed"
            Clear -> "Clear"
        }
}

sealed interface SessionReduction {
    data class Ok(val session: AlarmSession) : SessionReduction
    data class Rejected(val code: String) : SessionReduction
}

/**
 * Pure alarm session transition function.
 * All valid transitions return [SessionReduction.Ok]; illegal transitions return
 * [SessionReduction.Rejected] with [ERROR_SESSION_ACTIVE] or [ERROR_ILLEGAL_TRANSITION].
 */
fun reduce(session: AlarmSession?, event: SessionEvent): SessionReduction {
    val current = session ?: AlarmSession()
    val state = current.state

    return when (event) {
        is SessionEvent.Fire -> when {
            state == SessionState.IDLE ||
                state == SessionState.COMPLETED ||
                state == SessionState.INTERRUPTED ||
                (state == SessionState.SNOOZED && event.alarmId != current.alarmId)
            -> SessionReduction.Ok(
                AlarmSession(
                    alarmId = event.alarmId,
                    state = SessionState.RINGING,
                    firedAt = event.now,
                    ringStartedAt = event.now,
                    missionLastProgressAt = 0L,
                    muteCount = 0,
                    missionIndex = 0,
                    missionProgressJson = "",
                    prepEndsAt = 0L,
                    monitorEndsAt = 0L,
                    monitorMode = MonitorMode.SCREEN,
                    relapseCount = 0,
                    snoozeCount = 0,
                    snoozeUntil = 0L,
                    wakeWaitEndsAt = 0L,
                    wakeCheckDeadline = 0L,
                    tlStartDeadline = 0L,
                    ringReason = RingReason.ALARM,
                    endReason = EndReason.NONE,
                    emergencyBeyondLimit = false,
                    timelapseUri = "",
                ),
            )
            else -> SessionReduction.Rejected(ERROR_SESSION_ACTIVE)
        }

        SessionEvent.StartMission ->
            if (state == SessionState.RINGING) {
                SessionReduction.Ok(current.copy(state = SessionState.MISSION))
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.StartMissionAt ->
            if (state == SessionState.RINGING) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MISSION,
                        missionLastProgressAt = event.now,
                        muteCount = if (event.usedMute) current.muteCount + 1 else current.muteCount,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.MissionProgress ->
            if (state == SessionState.MISSION) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MISSION,
                        missionProgressJson = event.json,
                        missionLastProgressAt = if (event.now > 0L) {
                            maxOf(current.missionLastProgressAt, event.now)
                        } else {
                            current.missionLastProgressAt
                        },
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.MissionTouch ->
            if (state == SessionState.MISSION) {
                SessionReduction.Ok(
                    current.copy(
                        missionLastProgressAt = maxOf(current.missionLastProgressAt, event.now),
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.MissionDone ->
            if (state == SessionState.MISSION) {
                val updatedProgressAt = if (event.now > 0L) event.now else current.missionLastProgressAt
                if (!event.isLast) {
                    SessionReduction.Ok(
                        current.copy(
                            state = SessionState.MISSION,
                            missionIndex = current.missionIndex + 1,
                            missionProgressJson = "",
                            missionLastProgressAt = updatedProgressAt,
                        ),
                    )
                } else {
                    SessionReduction.Ok(
                        current.copy(
                            state = SessionState.MISSIONS_DONE,
                            missionProgressJson = "",
                            missionLastProgressAt = updatedProgressAt,
                        ),
                    )
                }
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.MissionTimeoutReset ->
            if (state == SessionState.MISSION) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MISSION,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.StartPrep ->
            if (state == SessionState.MISSIONS_DONE) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.PREP,
                        prepEndsAt = event.prepEndsAt,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.StartMonitor ->
            if (state == SessionState.MISSIONS_DONE ||
                state == SessionState.PREP ||
                state == SessionState.WAKE_WAIT ||
                state == SessionState.WAKE_CHECK
            ) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MONITORING,
                        monitorEndsAt = event.monitorEndsAt,
                        monitorMode = event.mode,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                        tlStartDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.SetMonitorMode ->
            if (state == SessionState.MONITORING) {
                SessionReduction.Ok(current.copy(monitorMode = event.mode))
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.SetTimelapseUri ->
            if (state == SessionState.MONITORING || state == SessionState.COMPLETED) {
                SessionReduction.Ok(current.copy(timelapseUri = event.uri))
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        SessionEvent.Finish ->
            if (state == SessionState.MISSIONS_DONE ||
                state == SessionState.PREP ||
                state == SessionState.WAKE_WAIT ||
                state == SessionState.WAKE_CHECK
            ) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.COMPLETED,
                        endReason = EndReason.DONE,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                        tlStartDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.Relapse ->
            if (state == SessionState.MONITORING) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.RINGING,
                        firedAt = event.now,
                        ringStartedAt = event.now,
                        missionLastProgressAt = 0L,
                        muteCount = 0,
                        ringReason = RingReason.RELAPSE,
                        relapseCount = current.relapseCount + 1,
                        missionIndex = 0,
                        missionProgressJson = "",
                        prepEndsAt = 0L,
                        monitorEndsAt = 0L,
                        monitorMode = MonitorMode.SCREEN,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                        tlStartDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        SessionEvent.MonitorDone ->
            if (state == SessionState.MONITORING) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.COMPLETED,
                        endReason = EndReason.DONE,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.EmergencyExit ->
            if (state in ACTIVE_STATES || state == SessionState.SNOOZED) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.COMPLETED,
                        endReason = EndReason.EMERGENCY,
                        emergencyBeyondLimit = event.beyondLimit,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        SessionEvent.BootInterrupted ->
            if (state in ACTIVE_STATES) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.INTERRUPTED,
                        endReason = EndReason.BOOT_INTERRUPTED,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.AutoDismiss ->
            if (state == SessionState.RINGING) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.COMPLETED,
                        endReason = EndReason.AUTO_DISMISSED,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.Snooze ->
            if (state == SessionState.RINGING) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.SNOOZED,
                        snoozeCount = current.snoozeCount + 1,
                        snoozeUntil = event.until,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.SnoozeEnd ->
            if (state == SessionState.SNOOZED) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.RINGING,
                        ringStartedAt = event.now,
                        snoozeUntil = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.StartWakeWait ->
            if (state == SessionState.MISSIONS_DONE || state == SessionState.PREP) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.WAKE_WAIT,
                        wakeWaitEndsAt = event.endsAt,
                        wakeCheckDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.WakeWaitEnded ->
            if (state == SessionState.WAKE_WAIT) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.WAKE_CHECK,
                        wakeCheckDeadline = event.deadline,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.WakeCheckFailed ->
            if (state == SessionState.WAKE_CHECK) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.RINGING,
                        firedAt = event.now,
                        ringStartedAt = event.now,
                        missionLastProgressAt = 0L,
                        muteCount = 0,
                        ringReason = RingReason.WAKE_CHECK,
                        relapseCount = current.relapseCount + 1,
                        missionIndex = 0,
                        missionProgressJson = "",
                        prepEndsAt = 0L,
                        monitorEndsAt = 0L,
                        monitorMode = MonitorMode.SCREEN,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                        tlStartDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.StartTlWait ->
            if (state == SessionState.MISSIONS_DONE ||
                state == SessionState.PREP ||
                state == SessionState.WAKE_WAIT ||
                state == SessionState.WAKE_CHECK
            ) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.TL_START,
                        tlStartDeadline = event.deadline,
                        prepEndsAt = 0L,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.TlStarted ->
            if (state == SessionState.TL_START) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MONITORING,
                        monitorEndsAt = event.monitorEndsAt,
                        monitorMode = event.mode,
                        tlStartDeadline = 0L,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.TlStartMissed ->
            if (state == SessionState.TL_START) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.RINGING,
                        firedAt = event.now,
                        ringStartedAt = event.now,
                        missionLastProgressAt = 0L,
                        muteCount = 0,
                        ringReason = RingReason.START_MISSED,
                        relapseCount = current.relapseCount + 1,
                        missionIndex = 0,
                        missionProgressJson = "",
                        prepEndsAt = 0L,
                        monitorEndsAt = 0L,
                        monitorMode = MonitorMode.SCREEN,
                        wakeWaitEndsAt = 0L,
                        wakeCheckDeadline = 0L,
                        tlStartDeadline = 0L,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        SessionEvent.Clear ->
            if (state == SessionState.COMPLETED || state == SessionState.INTERRUPTED) {
                SessionReduction.Ok(AlarmSession(state = SessionState.IDLE))
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }
    }
}
