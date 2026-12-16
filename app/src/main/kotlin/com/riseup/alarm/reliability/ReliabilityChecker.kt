package com.riseup.alarm.reliability

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.shield.AccessibilityInspector
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

enum class ReliabilityItemId(val id: String) {
    NOTIFICATIONS("notifications"),
    EXACT_ALARM("exact_alarm"),
    FULL_SCREEN("full_screen"),
    BATTERY("battery"),
    AUTOSTART("autostart"),
    ACTIVITY("activity"),
    ACCESSIBILITY_SHIELD("accessibility_shield"),
}

enum class ReliabilityStatus {
    OK,
    MISSING,
    MANUAL,
}

enum class ReliabilityLabel {
    FRAGILE,
    OK,
    ROCK_SOLID,
}

data class ReliabilityItem(
    val id: String,
    val itemId: ReliabilityItemId,
    val title: String,
    val status: ReliabilityStatus,
    val critical: Boolean,
)

data class ReliabilityScore(
    val percent: Int,
    val label: ReliabilityLabel,
    val earnedWeight: Int,
    val totalWeight: Int,
)

data class ReliabilitySnapshot(
    val items: List<ReliabilityItem>,
    val score: ReliabilityScore,
    val otherAccessibilityServices: List<String> = emptyList(),
) {
    val hasCriticalMissing: Boolean
        get() = items.any { it.critical && it.status == ReliabilityStatus.MISSING }
}

data class ReliabilitySystemSignals(
    val sdkInt: Int,
    val hasPostNotificationsPermission: Boolean,
    val canScheduleExactAlarms: Boolean,
    val hasUseExactAlarmPermission: Boolean,
    val canUseFullScreenIntent: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val autostartConfirmed: Boolean,
    val hasRunningMission: Boolean,
    val hasActivityRecognitionPermission: Boolean,
    val includeAccessibilityShield: Boolean = false,
    val hasAccessibilityShield: Boolean = false,
    val otherAccessibilityPackages: List<String> = emptyList(),
)

fun interface ReliabilitySignalReader {
    fun readSignals(autostartConfirmed: Boolean, hasRunningMission: Boolean): ReliabilitySystemSignals
}

class AndroidReliabilitySignalReader(
    private val context: Context,
    private val onOtherAccessibilityServices: (List<String>) -> Unit = {},
) : ReliabilitySignalReader {
    private val appContext = context.applicationContext

    override fun readSignals(
        autostartConfirmed: Boolean,
        hasRunningMission: Boolean,
    ): ReliabilitySystemSignals {
        val sdkInt = Build.VERSION.SDK_INT
        val hasNotif = if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val canExact = if (sdkInt >= Build.VERSION_CODES.S) {
            runCatching { alarmManager?.canScheduleExactAlarms() == true }.getOrDefault(false)
        } else {
            true
        }
        val hasUseExact = if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.USE_EXACT_ALARM,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }

        val notificationManager =
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val canFsi = if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { notificationManager?.canUseFullScreenIntent() == true }.getOrDefault(false)
        } else {
            true
        }

        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = runCatching {
            powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        }.getOrDefault(false)

        val hasActivity = if (sdkInt >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACTIVITY_RECOGNITION,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val inspection = AccessibilityInspector.inspect(appContext)
        onOtherAccessibilityServices(inspection.otherAccessibilityServices)

        return ReliabilitySystemSignals(
            sdkInt = sdkInt,
            hasPostNotificationsPermission = hasNotif,
            canScheduleExactAlarms = canExact,
            hasUseExactAlarmPermission = hasUseExact,
            canUseFullScreenIntent = canFsi,
            isIgnoringBatteryOptimizations = ignoringBattery,
            autostartConfirmed = autostartConfirmed,
            hasRunningMission = hasRunningMission,
            hasActivityRecognitionPermission = hasActivity,
            includeAccessibilityShield = true,
            hasAccessibilityShield = inspection.shieldEnabledInSystem,
            otherAccessibilityPackages = inspection.otherAccessibilityServices,
        )
    }
}

fun evaluateReliability(signals: ReliabilitySystemSignals): ReliabilitySnapshot {
    val items = buildList {
        val notifStatus = if (signals.sdkInt < 33 || signals.hasPostNotificationsPermission) {
            ReliabilityStatus.OK
        } else {
            ReliabilityStatus.MISSING
        }
        add(
            ReliabilityItem(
                id = ReliabilityItemId.NOTIFICATIONS.id,
                itemId = ReliabilityItemId.NOTIFICATIONS,
                title = "Notifications",
                status = notifStatus,
                critical = true,
            ),
        )

        val exactStatus = if (
            signals.sdkInt < 31 ||
            signals.canScheduleExactAlarms ||
            signals.hasUseExactAlarmPermission
        ) {
            ReliabilityStatus.OK
        } else {
            ReliabilityStatus.MISSING
        }
        add(
            ReliabilityItem(
                id = ReliabilityItemId.EXACT_ALARM.id,
                itemId = ReliabilityItemId.EXACT_ALARM,
                title = "Exact alarms",
                status = exactStatus,
                critical = true,
            ),
        )

        val fullScreenStatus = if (signals.sdkInt < 34 || signals.canUseFullScreenIntent) {
            ReliabilityStatus.OK
        } else {
            ReliabilityStatus.MISSING
        }
        add(
            ReliabilityItem(
                id = ReliabilityItemId.FULL_SCREEN.id,
                itemId = ReliabilityItemId.FULL_SCREEN,
                title = "Full-screen alarms",
                status = fullScreenStatus,
                critical = true,
            ),
        )

        val batteryStatus = if (signals.isIgnoringBatteryOptimizations) {
            ReliabilityStatus.OK
        } else {
            ReliabilityStatus.MISSING
        }
        add(
            ReliabilityItem(
                id = ReliabilityItemId.BATTERY.id,
                itemId = ReliabilityItemId.BATTERY,
                title = "Battery optimization",
                status = batteryStatus,
                critical = true,
            ),
        )

        val autostartStatus = if (signals.autostartConfirmed) {
            ReliabilityStatus.OK
        } else {
            ReliabilityStatus.MANUAL
        }
        add(
            ReliabilityItem(
                id = ReliabilityItemId.AUTOSTART.id,
                itemId = ReliabilityItemId.AUTOSTART,
                title = "Autostart",
                status = autostartStatus,
                critical = false,
            ),
        )

        if (signals.hasRunningMission) {
            val activityStatus = if (signals.sdkInt < 29 || signals.hasActivityRecognitionPermission) {
                ReliabilityStatus.OK
            } else {
                ReliabilityStatus.MISSING
            }
            add(
                ReliabilityItem(
                    id = ReliabilityItemId.ACTIVITY.id,
                    itemId = ReliabilityItemId.ACTIVITY,
                    title = "Physical activity",
                    status = activityStatus,
                    critical = false,
                ),
            )
        }

        if (signals.includeAccessibilityShield) {
            val shieldStatus = if (signals.hasAccessibilityShield) {
                ReliabilityStatus.OK
            } else {
                ReliabilityStatus.MISSING
            }
            add(
                ReliabilityItem(
                    id = ReliabilityItemId.ACCESSIBILITY_SHIELD.id,
                    itemId = ReliabilityItemId.ACCESSIBILITY_SHIELD,
                    title = "Shield (accessibility)",
                    status = shieldStatus,
                    critical = false,
                ),
            )
        }
    }

    return ReliabilitySnapshot(
        items = items,
        score = computeReliabilityScore(items),
        otherAccessibilityServices = signals.otherAccessibilityPackages,
    )
}

fun computeReliabilityScore(items: List<ReliabilityItem>): ReliabilityScore {
    var earned = 0
    var total = 0
    for (item in items) {
        val weight = if (item.critical) 2 else 1
        total += weight
        if (item.status == ReliabilityStatus.OK) {
            earned += weight
        }
    }
    val percent = if (total == 0) 100 else ((earned.toFloat() / total.toFloat()) * 100f).roundToInt()
    val label = reliabilityLabelForPercent(percent)
    return ReliabilityScore(
        percent = percent,
        label = label,
        earnedWeight = earned,
        totalWeight = total,
    )
}

fun reliabilityLabelForPercent(percent: Int): ReliabilityLabel = when {
    percent < 60 -> ReliabilityLabel.FRAGILE
    percent < 90 -> ReliabilityLabel.OK
    else -> ReliabilityLabel.ROCK_SOLID
}

fun shouldShowReliabilityBanner(
    score: ReliabilityScore,
    hasCriticalMissing: Boolean,
    dismissedLocalDate: String?,
    todayLocalDate: String,
): Boolean {
    if (score.label != ReliabilityLabel.FRAGILE && !hasCriticalMissing) return false
    return dismissedLocalDate != todayLocalDate
}

class ReliabilityChecker(
    private val signalReader: ReliabilitySignalReader,
    private val reliabilityStore: ReliabilityStore,
    private val alarmRepository: AlarmRepository,
) {
    suspend fun check(): ReliabilitySnapshot {
        val prefs = reliabilityStore.current()
        val alarms = runCatching { alarmRepository.observeAll().first() }.getOrDefault(emptyList())
        val hasRunning = alarms.any { alarm ->
            decodeMissions(alarm.missionsJson).any { it is MissionConfig.Running }
        }
        val signals = signalReader.readSignals(
            autostartConfirmed = prefs.autostartConfirmed,
            hasRunningMission = hasRunning,
        )
        return evaluateReliability(signals)
    }

    /**
     * Synchronous critical check suitable for gate prompts when no DataStore read is awaited.
     */
    fun hasCriticalMissingSync(hasRunningMission: Boolean = false): Boolean {
        val signals = signalReader.readSignals(
            autostartConfirmed = false,
            hasRunningMission = hasRunningMission,
        )
        return evaluateReliability(signals).hasCriticalMissing
    }
}
