package com.riseup.alarm.session

const val ERROR_ILLEGAL_TRANSITION = "E_ILLEGAL_TRANSITION"
const val ERROR_SESSION_ACTIVE = "E_SESSION_ACTIVE"

private val ACTIVE_STATES: Set<SessionState> = setOf(
    SessionState.RINGING,
    SessionState.MISSION,
    SessionState.MISSIONS_DONE,
    SessionState.PREP,
    SessionState.MONITORING,
)

sealed interface SessionEvent {
    data class Fire(val alarmId: Long, val now: Long) : SessionEvent
    data object StartMission : SessionEvent
    data class MissionProgress(val json: String) : SessionEvent
    data class MissionDone(val isLast: Boolean) : SessionEvent
    data class StartPrep(val prepEndsAt: Long) : SessionEvent
    data class StartMonitor(val monitorEndsAt: Long) : SessionEvent
    data class Relapse(val now: Long) : SessionEvent
    data object MonitorDone : SessionEvent
    data object Finish : SessionEvent
    data class EmergencyExit(val beyondLimit: Boolean) : SessionEvent
    data object BootInterrupted : SessionEvent
    data object Clear : SessionEvent

    val logName: String
        get() = when (this) {
            is Fire -> "Fire"
            StartMission -> "StartMission"
            is MissionProgress -> "MissionProgress"
            is MissionDone -> "MissionDone"
            is StartPrep -> "StartPrep"
            is StartMonitor -> "StartMonitor"
            is Relapse -> "Relapse"
            MonitorDone -> "MonitorDone"
            Finish -> "Finish"
            is EmergencyExit -> "EmergencyExit"
            BootInterrupted -> "BootInterrupted"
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
        is SessionEvent.Fire -> when (state) {
            SessionState.IDLE,
            SessionState.COMPLETED,
            SessionState.INTERRUPTED,
            -> SessionReduction.Ok(
                AlarmSession(
                    alarmId = event.alarmId,
                    state = SessionState.RINGING,
                    firedAt = event.now,
                    missionIndex = 0,
                    missionProgressJson = "",
                    prepEndsAt = 0L,
                    monitorEndsAt = 0L,
                    relapseCount = 0,
                    ringReason = RingReason.ALARM,
                    endReason = EndReason.NONE,
                    emergencyBeyondLimit = false,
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

        is SessionEvent.MissionProgress ->
            if (state == SessionState.MISSION) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MISSION,
                        missionProgressJson = event.json,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        is SessionEvent.MissionDone ->
            if (state == SessionState.MISSION) {
                if (!event.isLast) {
                    SessionReduction.Ok(
                        current.copy(
                            state = SessionState.MISSION,
                            missionIndex = current.missionIndex + 1,
                            missionProgressJson = "",
                        ),
                    )
                } else {
                    SessionReduction.Ok(
                        current.copy(
                            state = SessionState.MISSIONS_DONE,
                            missionProgressJson = "",
                        ),
                    )
                }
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
            if (state == SessionState.MISSIONS_DONE || state == SessionState.PREP) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.MONITORING,
                        monitorEndsAt = event.monitorEndsAt,
                    ),
                )
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }

        SessionEvent.Finish ->
            if (state == SessionState.MISSIONS_DONE || state == SessionState.PREP) {
                SessionReduction.Ok(
                    current.copy(
                        state = SessionState.COMPLETED,
                        endReason = EndReason.DONE,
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
                        ringReason = RingReason.RELAPSE,
                        relapseCount = current.relapseCount + 1,
                        missionIndex = 0,
                        missionProgressJson = "",
                        prepEndsAt = 0L,
                        monitorEndsAt = 0L,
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
            if (state in ACTIVE_STATES) {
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

        SessionEvent.Clear ->
            if (state == SessionState.COMPLETED || state == SessionState.INTERRUPTED) {
                SessionReduction.Ok(AlarmSession(state = SessionState.IDLE))
            } else {
                SessionReduction.Rejected(ERROR_ILLEGAL_TRANSITION)
            }
    }
}
