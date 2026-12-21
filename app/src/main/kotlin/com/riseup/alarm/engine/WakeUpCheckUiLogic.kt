package com.riseup.alarm.engine

import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val WAKE_CHECK_TAP_GUARD_MS = 300L
const val WAKE_WAIT_CHANNEL_ID = "wake_wait"
const val WAKE_CHECK_CHANNEL_ID = "wake_check"
const val WAKE_WAIT_NOTIFICATION_ID = 1005
const val WAKE_CHECK_NOTIFICATION_ID = 1006
const val EXTRA_OPEN_TURN_OFF_SHEET = "open_turn_off_wake_check"
const val EXTRA_FROM_WAKE_CHECK = "from_wake_check"

private val MULTIPLE_SPACES_REGEX = Regex("\\s+")

/**
 * In-memory flag raised when the user taps the "Turn off now" notification action
 * during `WAKE_WAIT`, opening the confirmation bottom sheet inside `WakeWaitScreen`.
 */
object WakeWaitUiActionBus {
    private val _openTurnOffSheetRequested = MutableStateFlow(false)
    val openTurnOffSheetRequested: StateFlow<Boolean> = _openTurnOffSheetRequested.asStateFlow()

    fun requestOpenTurnOffSheet() {
        _openTurnOffSheetRequested.value = true
    }

    fun consumeOpenTurnOffSheet() {
        _openTurnOffSheetRequested.value = false
    }
}

fun normalizeWakePhrase(raw: String): String {
    val collapsed = raw.trim()
        .lowercase(Locale.US)
        .replace(MULTIPLE_SPACES_REGEX, " ")
    return if (collapsed.endsWith(".")) {
        collapsed.dropLast(1).trimEnd()
    } else {
        collapsed
    }
}

fun isWakePhraseMatch(
    input: String,
    expectedPhrase: String = WAKE_PHRASE,
): Boolean {
    if (input.isBlank()) return false
    return normalizeWakePhrase(input) == normalizeWakePhrase(expectedPhrase)
}

fun formatWakeWaitMinutes(remainingMillis: Long): Int {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    if (safeMillis == 0L) return 1
    return ((safeMillis + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
}

fun formatWakeCheckSeconds(remainingMillis: Long): Int {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    if (safeMillis == 0L) return 0
    return ((safeMillis + 999L) / 1_000L).toInt()
}

fun canAcceptWakeCheckTap(
    screenOpenedElapsedMs: Long,
    nowElapsedMs: Long,
    alreadySubmitting: Boolean,
): Boolean = !alreadySubmitting && (nowElapsedMs - screenOpenedElapsedMs) >= WAKE_CHECK_TAP_GUARD_MS

fun shouldAllowPhraseInputEdit(
    previousText: String,
    nextText: String,
): Boolean {
    // Allow deletions and normal keystrokes; reject bulk paste/autofill insertions.
    if (nextText.length <= previousText.length) return true
    return (nextText.length - previousText.length) <= 2
}
