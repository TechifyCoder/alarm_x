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
    COMPLETED,
    INTERRUPTED,
}

@Serializable
enum class EndReason {
    NONE,
    DONE,
    EMERGENCY,
    BOOT_INTERRUPTED,
}

@Serializable
enum class RingReason {
    ALARM,
    RELAPSE,
}

@Serializable
data class AlarmSession(
    val alarmId: Long = 0L,
    val state: SessionState = SessionState.IDLE,
    val firedAt: Long = 0L,
    val missionIndex: Int = 0,
    val missionProgressJson: String = "",
    val prepEndsAt: Long = 0L,
    val monitorEndsAt: Long = 0L,
    val relapseCount: Int = 0,
    val ringReason: RingReason = RingReason.ALARM,
    val endReason: EndReason = EndReason.NONE,
    val emergencyBeyondLimit: Boolean = false,
)
