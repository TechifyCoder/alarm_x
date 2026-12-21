package com.riseup.alarm.reliability

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.riseup.alarm.diag.AppLog

enum class FixPermissionFlowAction {
    REQUEST_RUNTIME_PERMISSION,
    OPEN_APP_DETAILS,
}

fun decideFixPermissionAction(
    hasAskedOnce: Boolean,
    shouldShowRationale: Boolean,
    isPermanentlyDeniedAfterResult: Boolean = false,
): FixPermissionFlowAction = when {
    isPermanentlyDeniedAfterResult -> FixPermissionFlowAction.OPEN_APP_DETAILS
    hasAskedOnce && !shouldShowRationale -> FixPermissionFlowAction.OPEN_APP_DETAILS
    else -> FixPermissionFlowAction.REQUEST_RUNTIME_PERMISSION
}

fun buildAppDetailsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:$packageName")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun buildNotificationSettingsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun buildExactAlarmSettingsIntent(packageName: String, sdkInt: Int = Build.VERSION.SDK_INT): Intent =
    if (sdkInt >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    } else {
        buildAppDetailsIntent(packageName)
    }

fun buildFullScreenSettingsIntent(packageName: String, sdkInt: Int = Build.VERSION.SDK_INT): Intent =
    if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    } else {
        buildAppDetailsIntent(packageName)
    }

fun buildBatteryOptimizationIntent(packageName: String): Intent =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:$packageName")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun buildAccessibilitySettingsIntent(): Intent =
    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

fun buildDndSettingsIntents(): List<Intent> = listOf(
    Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
    Intent(Settings.ACTION_SOUND_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
)

fun buildBatterySettingsFallbackIntents(): List<Intent> = listOf(
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    },
)

fun <T> launchTargetsWithFallback(
    targets: List<T>,
    starter: (T) -> Unit,
    fallbackAppDetails: () -> Unit,
    logWarn: (String) -> Unit = { msg -> AppLog.log("W", "Reliability", msg) },
): Boolean {
    for (target in targets) {
        val launched = runCatching {
            starter(target)
            true
        }.onFailure { err ->
            logWarn("intent fallback after ${err::class.java.simpleName}")
        }.getOrDefault(false)
        if (launched) return true
    }
    return runCatching {
        fallbackAppDetails()
        true
    }.getOrDefault(false)
}

fun launchIntentWithAppDetailsFallback(
    intents: List<Intent>,
    packageName: String,
    starter: (Intent) -> Unit,
    logWarn: (String) -> Unit = { msg -> AppLog.log("W", "Reliability", msg) },
): Boolean = launchTargetsWithFallback(
    targets = intents,
    starter = starter,
    fallbackAppDetails = { starter(buildAppDetailsIntent(packageName)) },
    logWarn = logWarn,
)

fun openSettingsFixForItem(
    context: Context,
    itemId: ReliabilityItemId,
) {
    val pkg = context.packageName
    val primary = when (itemId) {
        ReliabilityItemId.NOTIFICATIONS -> listOf(buildNotificationSettingsIntent(pkg))
        ReliabilityItemId.EXACT_ALARM -> listOf(buildExactAlarmSettingsIntent(pkg))
        ReliabilityItemId.FULL_SCREEN -> listOf(buildFullScreenSettingsIntent(pkg))
        ReliabilityItemId.BATTERY -> listOf(
            buildBatteryOptimizationIntent(pkg),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        ReliabilityItemId.AUTOSTART -> buildAutostartIntents(Build.MANUFACTURER)
        ReliabilityItemId.ACTIVITY -> listOf(buildAppDetailsIntent(pkg))
        ReliabilityItemId.ACCESSIBILITY_SHIELD -> listOf(buildAccessibilitySettingsIntent())
    }
    launchIntentWithAppDetailsFallback(
        intents = primary,
        packageName = pkg,
        starter = { intent -> context.startActivity(intent) },
    )
}
