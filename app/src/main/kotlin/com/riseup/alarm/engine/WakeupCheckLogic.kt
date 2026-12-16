package com.riseup.alarm.engine

import com.riseup.alarm.AppConfig
import kotlin.random.Random

const val INACTIVITY_LIMIT_DEFAULT_MIN = 10
const val INACTIVITY_LIMIT_MIN = 5
const val INACTIVITY_LIMIT_MAX = 20
const val INACTIVITY_OTHER_A11Y_LIMIT_MIN = 5
const val INACTIVITY_RESCHEDULE_COALESCE_MS = 30_000L
const val WAKEUP_CHECK_TIMEOUT_MS = 30_000L
const val WAKEUP_CHECK_CALL_POSTPONE_MS = 60_000L

const val LOG_CHECK_PASSED = "CHECK_PASSED"
const val LOG_CHECK_TIMEOUT = "CHECK_TIMEOUT"
const val LOG_CHECK_POSTPONED_CALL = "CHECK_POSTPONED_CALL"

const val WAKEUP_CHECK_CHANNEL_ID = "wakeup_check"
const val WAKEUP_CHECK_NOTIFICATION_ID = 1003
const val INACTIVITY_CHECK_REQUEST_CODE = -501
const val WAKEUP_TIMEOUT_REQUEST_CODE = -502
const val EXTRA_OPEN_WAKEUP_CHECK = "open_wakeup_check"

val STUDY_SESSION_LENGTH_OPTIONS: List<Int> = listOf(30, 45, 60, 90)

fun clampInactivityLimitMin(minutes: Int): Int =
    minutes.coerceIn(INACTIVITY_LIMIT_MIN, INACTIVITY_LIMIT_MAX)

fun normalizeStudySessionLengthMin(minutes: Int): Int =
    if (minutes in STUDY_SESSION_LENGTH_OPTIONS) minutes else AppConfig.MONITOR_DEFAULT_MINUTES

fun resolveEffectiveMonitorMinutes(
    overrideMinutes: Int,
    studySessionLengthMin: Int,
): Int = if (overrideMinutes > 0) {
    clampMonitorOverrideMin(overrideMinutes)
} else {
    normalizeStudySessionLengthMin(studySessionLengthMin)
}

fun effectiveInactivityLimitMin(
    configuredMinutes: Int,
    otherAccessibilityServices: Collection<String>,
): Int = if (otherAccessibilityServices.isNotEmpty()) {
    INACTIVITY_OTHER_A11Y_LIMIT_MIN
} else {
    clampInactivityLimitMin(configuredMinutes)
}

fun shouldCoalesceInactivityReschedule(
    nowMillis: Long,
    lastScheduledAtMillis: Long,
): Boolean = lastScheduledAtMillis > 0L &&
    (nowMillis - lastScheduledAtMillis) in 0L until INACTIVITY_RESCHEDULE_COALESCE_MS

fun computeCoalescedInactivityTrigger(
    desiredTriggerMillis: Long,
    nowMillis: Long,
    lastScheduledAtMillis: Long,
): Long = if (shouldCoalesceInactivityReschedule(nowMillis, lastScheduledAtMillis)) {
    maxOf(desiredTriggerMillis, lastScheduledAtMillis + INACTIVITY_RESCHEDULE_COALESCE_MS)
} else {
    desiredTriggerMillis
}

fun isPendingCheckTimedOut(
    pendingStartedAtMillis: Long,
    nowMillis: Long,
): Boolean = pendingStartedAtMillis > 0L &&
    (nowMillis - pendingStartedAtMillis) >= WAKEUP_CHECK_TIMEOUT_MS

data class WakeupCheckButtonPlacement(
    val number: Int,
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float,
)

data class WakeupCheckChallenge(
    val targetNumber: Int,
    val buttons: List<WakeupCheckButtonPlacement>,
)

fun rectsOverlapWithGap(
    a: WakeupCheckButtonPlacement,
    b: WakeupCheckButtonPlacement,
    minGapDp: Float = 4f,
): Boolean =
    a.xDp < (b.xDp + b.widthDp + minGapDp) &&
        (a.xDp + a.widthDp + minGapDp) > b.xDp &&
        a.yDp < (b.yDp + b.heightDp + minGapDp) &&
        (a.yDp + a.heightDp + minGapDp) > b.yDp

fun generateWakeupCheckChallenge(
    screenWidthDp: Float = 360f,
    screenHeightDp: Float = 720f,
    edgeMarginDp: Float = 16f,
    headerReservedTopDp: Float = 148f,
    buttonWidthDp: Float = 84f,
    buttonHeightDp: Float = 56f,
    random: Random = Random.Default,
): WakeupCheckChallenge {
    val safeW = buttonWidthDp.coerceAtLeast(56f)
    val safeH = buttonHeightDp.coerceAtLeast(56f)
    val chosenNumbers = mutableSetOf<Int>()
    while (chosenNumbers.size < 4) {
        chosenNumbers += random.nextInt(10, 100)
    }
    val numbers = chosenNumbers.toList().shuffled(random)
    val target = numbers[random.nextInt(numbers.size)]

    val minX = edgeMarginDp
    val maxX = (screenWidthDp - edgeMarginDp - safeW).coerceAtLeast(minX)
    val minY = (edgeMarginDp + headerReservedTopDp)
        .coerceAtMost((screenHeightDp - edgeMarginDp - safeH).coerceAtLeast(edgeMarginDp))
    val maxY = (screenHeightDp - edgeMarginDp - safeH).coerceAtLeast(minY)

    val placements = mutableListOf<WakeupCheckButtonPlacement>()
    for (num in numbers) {
        var placed: WakeupCheckButtonPlacement? = null
        repeat(400) {
            if (placed != null) return@repeat
            val x = if (maxX > minX) minX + random.nextFloat() * (maxX - minX) else minX
            val y = if (maxY > minY) minY + random.nextFloat() * (maxY - minY) else minY
            val candidate = WakeupCheckButtonPlacement(num, x, y, safeW, safeH)
            if (placements.none { rectsOverlapWithGap(it, candidate, minGapDp = 4f) }) {
                placed = candidate
            }
        }
        if (placed != null) {
            placements += placed
        }
    }

    if (placements.size < 4) {
        // Deterministic non-overlapping 2x2 grid fallback for very compact viewports.
        val colGap = ((maxX - minX).coerceAtLeast(safeW + 8f))
        val col1 = minX
        val col2 = (minX + colGap).coerceAtMost(maxX)
        val rowGap = ((maxY - minY).coerceAtLeast(safeH + 8f))
        val row1 = minY
        val row2 = (minY + rowGap).coerceAtMost(maxY)
        val fallbackCoords = listOf(col1 to row1, col2 to row1, col1 to row2, col2 to row2)
        placements.clear()
        numbers.forEachIndexed { idx, num ->
            val (x, y) = fallbackCoords[idx]
            placements += WakeupCheckButtonPlacement(num, x, y, safeW, safeH)
        }
    }

    return WakeupCheckChallenge(targetNumber = target, buttons = placements)
}
