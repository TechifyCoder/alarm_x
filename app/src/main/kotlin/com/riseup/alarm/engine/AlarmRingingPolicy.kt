package com.riseup.alarm.engine

import com.riseup.alarm.session.SessionState

fun shouldKeepRinging(state: SessionState): Boolean =
    state == SessionState.RINGING || state == SessionState.MISSION

fun shouldStartRingingService(
    sessionWasActive: Boolean,
    serviceAlreadyRunning: Boolean,
): Boolean = !sessionWasActive && !serviceAlreadyRunning

fun missionCounterIndices(missionIndex: Int, totalMissions: Int): Pair<Int, Int> {
    val safeTotal = totalMissions.coerceAtLeast(1)
    val safeCurrent = (missionIndex + 1).coerceIn(1, safeTotal)
    return safeCurrent to safeTotal
}
