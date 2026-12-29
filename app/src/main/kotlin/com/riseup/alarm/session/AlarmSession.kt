package com.riseup.alarm.session

import kotlinx.serialization.Serializable

@Serializable
enum class SessionState {
    IDLE,
    RINGING,
    MISSION,
    MISSIONS_DONE,
    PREP,
    MONITORING,
    SNOOZED,
    WAKE_WAIT,
    WAKE_CHECK,
    TL_START,
    COMPLETED,
    INTERRUPTED,
}

@Serializable
enum class EndReason {
    NONE,
    DONE,
    EMERGENCY,
    BOOT_INTERRUPTED,
    AUTO_DISMISSED,
}

@Serializable
enum class RingReason {
    ALARM,
    RELAPSE,
    WAKE_CHECK,
    START_MISSED,
}

@Serializable
enum class MonitorMode {
    SCREEN,
    STAND,
}

@Serializable
data class AlarmSession(
    val alarmId: Long = 0L,
    val state: SessionState = SessionState.IDLE,
    val firedAt: Long = 0L,
    val ringStartedAt: Long = 0L,
    val missionLastProgressAt: Long = 0L,
    val muteCount: Int = 0,
    val missionIndex: Int = 0,
    val missionProgressJson: String = "",
    val prepEndsAt: Long = 0L,
    val monitorEndsAt: Long = 0L,
    val monitorMode: MonitorMode = MonitorMode.SCREEN,
    val relapseCount: Int = 0,
    val snoozeCount: Int = 0,
    val snoozeUntil: Long = 0L,
    val wakeWaitEndsAt: Long = 0L,
    val wakeCheckDeadline: Long = 0L,
    val tlStartDeadline: Long = 0L,
    val ringReason: RingReason = RingReason.ALARM,
    val endReason: EndReason = EndReason.NONE,
    val emergencyBeyondLimit: Boolean = false,
    val timelapseUri: String = "",
)
