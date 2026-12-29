package com.riseup.alarm.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.UserSettings
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.session.SessionRepository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val EMERGENCY_PASS_HOLD_MS = 30_000L
const val EMERGENCY_BEYOND_LIMIT_HOLD_MS = 60_000L
const val EMERGENCY_NUMBER_URI = "tel:112"
const val ERROR_EMERGENCY_EXIT = "E_EMERGENCY_EXIT"
private const val EMERGENCY_TAG = "Emergency"
private val MONTH_KEY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)

fun currentEmergencyMonthKey(
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String = Instant.ofEpochMilli(nowMillis).atZone(zoneId).format(MONTH_KEY_FORMATTER)

data class EmergencyPassStatus(
    val passesPerMonth: Int,
    val usedThisMonth: Int,
    val monthKey: String,
) {
    val remaining: Int get() = (passesPerMonth - usedThisMonth).coerceAtLeast(0)
    val beyondLimit: Boolean get() = remaining <= 0
    val holdDurationMs: Long
        get() = if (beyondLimit) EMERGENCY_BEYOND_LIMIT_HOLD_MS else EMERGENCY_PASS_HOLD_MS
    val holdSecondsTotal: Int
        get() = (holdDurationMs / 1000L).toInt()
}

fun resolveEmergencyPassStatus(
    settings: UserSettings,
    currentMonthKey: String,
): EmergencyPassStatus {
    val perMonth = settings.emergencyPassesPerMonth.coerceIn(
        SettingsStore.MIN_EMERGENCY_PASSES,
        SettingsStore.MAX_EMERGENCY_PASSES,
    )
    val effectiveUsed = if (settings.emergencyMonthKey == currentMonthKey) {
        settings.emergencyUsedThisMonth.coerceAtLeast(0)
    } else {
        0
    }
    return EmergencyPassStatus(
        passesPerMonth = perMonth,
        usedThisMonth = effectiveUsed,
        monthKey = currentMonthKey,
    )
}

/**
 * In-memory hold timer backed by [SystemClock.elapsedRealtime] (or injected clock in tests).
 * Deliberately unpersisted so process death resets hold progress while keeping the alarm active.
 */
class EmergencyHoldController(
    val requiredHoldMs: Long,
    private val elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private var holdStartedAtMs: Long? = null

    var isHolding: Boolean = false
        private set

    var elapsedMs: Long = 0L
        private set

    var progress: Float = 0f
        private set

    var completed: Boolean = false
        private set

    fun startHold() {
        if (completed || isHolding) return
        holdStartedAtMs = elapsedClockMs()
        isHolding = true
        elapsedMs = 0L
        progress = 0f
    }

    /** Returns `true` exactly once when held duration reaches [requiredHoldMs]. */
    fun tick(): Boolean {
        val start = holdStartedAtMs
        if (!isHolding || completed || start == null) return false
        val safeRequired = requiredHoldMs.coerceAtLeast(1L)
        val delta = (elapsedClockMs() - start).coerceAtLeast(0L)
        elapsedMs = delta.coerceAtMost(safeRequired)
        progress = (delta.toFloat() / safeRequired.toFloat()).coerceIn(0f, 1f)
        if (delta >= safeRequired) {
            completed = true
            isHolding = false
            progress = 1f
            return true
        }
        return false
    }

    fun release() {
        if (completed) return
        holdStartedAtMs = null
        isHolding = false
        elapsedMs = 0L
        progress = 0f
    }
}

class EmergencyExitExecutor(
    private val settingsStore: SettingsStore,
    private val sessionRepository: SessionRepository,
    private val logError: (String) -> Unit = { msg -> AppLog.log("E", EMERGENCY_TAG, msg) },
) {
    private val mutex = Mutex()
    private var completedOnce = false

    suspend fun completeEmergencyExit(
        monthKey: String = currentEmergencyMonthKey(),
    ): Boolean = mutex.withLock {
        if (completedOnce) return@withLock false
        val synced = settingsStore.syncEmergencyMonth(monthKey)
        val status = resolveEmergencyPassStatus(synced, monthKey)
        val beyondLimit = status.beyondLimit

        val reduction = sessionRepository.apply(SessionEvent.EmergencyExit(beyondLimit = beyondLimit))
        if (reduction !is SessionReduction.Ok) {
            return@withLock false
        }

        if (!beyondLimit) {
            settingsStore.consumeEmergencyPass(monthKey)
        }
        completedOnce = true
        logError("$ERROR_EMERGENCY_EXIT beyondLimit=$beyondLimit")
        true
    }
}

suspend fun executeTimelapseEmergencyExit(
    settingsStore: SettingsStore,
    sessionRepository: SessionRepository,
    abortMonitor: suspend () -> Unit,
    stopCapture: () -> Unit,
    resolveSessionId: () -> String,
    hasFramesForSession: (String) -> Boolean,
    startEncode: (String) -> Unit,
    monthKey: String = currentEmergencyMonthKey(),
    logError: (String) -> Unit = { msg -> AppLog.log("E", EMERGENCY_TAG, msg) },
): String? {
    val executor = EmergencyExitExecutor(
        settingsStore = settingsStore,
        sessionRepository = sessionRepository,
        logError = logError,
    )
    if (!executor.completeEmergencyExit(monthKey = monthKey)) {
        return null
    }
    abortMonitor()
    val sid = resolveSessionId()
    stopCapture()
    if (sid.isNotBlank() && hasFramesForSession(sid)) {
        startEncode(sid)
        return sid
    }
    return ""
}

fun emergencyDialActionAndUri(): Pair<String, String> =
    Intent.ACTION_DIAL to EMERGENCY_NUMBER_URI

fun buildEmergencyDialIntent(): Intent =
    Intent(Intent.ACTION_DIAL, Uri.parse(EMERGENCY_NUMBER_URI)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun openEmergencyDialer(context: Context): Boolean =
    runCatching {
        context.startActivity(buildEmergencyDialIntent())
        true
    }.getOrDefault(false)
