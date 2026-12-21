package com.riseup.alarm.ui.setup

import java.util.Locale

enum class SetupStepId(val key: String, val critical: Boolean, val manual: Boolean) {
    NOTIFICATIONS("notifications", critical = true, manual = false),
    ALARMS("alarms", critical = true, manual = false),
    LOCKSCREEN("lockscreen", critical = true, manual = false),
    BATTERY("battery", critical = true, manual = false),
    AUTOSTART("autostart", critical = false, manual = true),
    DND("dnd", critical = false, manual = true),
    ACTIVITY("activity", critical = false, manual = false),
    CAMERA("camera", critical = false, manual = false),
    SHIELD("shield", critical = false, manual = false),
}

data class SetupStepSpec(
    val id: SetupStepId,
    val critical: Boolean = id.critical,
    val manual: Boolean = id.manual,
    val done: Boolean = false,
)

data class SetupWizardSignals(
    val sdkInt: Int,
    val manufacturer: String,
    val hasPostNotificationsPermission: Boolean,
    val canScheduleExactAlarms: Boolean,
    val hasUseExactAlarmPermission: Boolean,
    val canUseFullScreenIntent: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val autostartConfirmed: Boolean,
    val dndConfirmed: Boolean,
    val hasRunningMission: Boolean,
    val hasActivityRecognitionPermission: Boolean,
    val hasTimelapseAlarm: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val hasAccessibilityShield: Boolean = false,
)

private val AUTOSTART_MANUFACTURERS = setOf(
    "xiaomi",
    "redmi",
    "poco",
    "oppo",
    "realme",
    "oneplus",
    "vivo",
    "iqoo",
    "huawei",
    "honor",
)

fun requiresAutostartStep(manufacturer: String): Boolean =
    manufacturer.trim().lowercase(Locale.US) in AUTOSTART_MANUFACTURERS

fun isStepDone(id: SetupStepId, signals: SetupWizardSignals): Boolean = when (id) {
    SetupStepId.NOTIFICATIONS -> signals.sdkInt < 33 || signals.hasPostNotificationsPermission
    SetupStepId.ALARMS -> signals.sdkInt < 31 || signals.canScheduleExactAlarms || signals.hasUseExactAlarmPermission
    SetupStepId.LOCKSCREEN -> signals.sdkInt < 34 || signals.canUseFullScreenIntent
    SetupStepId.BATTERY -> signals.isIgnoringBatteryOptimizations
    SetupStepId.AUTOSTART -> signals.autostartConfirmed
    SetupStepId.DND -> signals.dndConfirmed
    SetupStepId.ACTIVITY -> signals.sdkInt < 29 || signals.hasActivityRecognitionPermission
    SetupStepId.CAMERA -> signals.hasCameraPermission
    SetupStepId.SHIELD -> signals.hasAccessibilityShield
}

fun buildSetupSteps(signals: SetupWizardSignals): List<SetupStepSpec> = buildList {
    if (signals.sdkInt >= 33) {
        add(SetupStepSpec(SetupStepId.NOTIFICATIONS, done = isStepDone(SetupStepId.NOTIFICATIONS, signals)))
    }
    val exactAllowed = signals.canScheduleExactAlarms || signals.hasUseExactAlarmPermission
    if (signals.sdkInt >= 31 && !exactAllowed) {
        add(SetupStepSpec(SetupStepId.ALARMS, done = false))
    }
    if (signals.sdkInt >= 34 && !signals.canUseFullScreenIntent) {
        add(SetupStepSpec(SetupStepId.LOCKSCREEN, done = false))
    }
    add(SetupStepSpec(SetupStepId.BATTERY, done = isStepDone(SetupStepId.BATTERY, signals)))
    if (requiresAutostartStep(signals.manufacturer)) {
        add(SetupStepSpec(SetupStepId.AUTOSTART, done = isStepDone(SetupStepId.AUTOSTART, signals)))
    }
    add(SetupStepSpec(SetupStepId.DND, done = isStepDone(SetupStepId.DND, signals)))
    if (signals.hasRunningMission) {
        add(SetupStepSpec(SetupStepId.ACTIVITY, done = isStepDone(SetupStepId.ACTIVITY, signals)))
    }
    if (signals.hasTimelapseAlarm) {
        add(SetupStepSpec(SetupStepId.CAMERA, done = isStepDone(SetupStepId.CAMERA, signals)))
    }
    add(SetupStepSpec(SetupStepId.SHIELD, done = isStepDone(SetupStepId.SHIELD, signals)))
}

fun refreshSetupStepStatuses(
    stepIds: List<SetupStepId>,
    signals: SetupWizardSignals,
): List<SetupStepSpec> = stepIds.map { id ->
    SetupStepSpec(id = id, done = isStepDone(id, signals))
}

fun canSkipSetupStep(step: SetupStepSpec): Boolean = !step.critical

fun findFirstMissingCriticalStepIndex(steps: List<SetupStepSpec>): Int {
    val index = steps.indexOfFirst { it.critical && !it.done }
    return if (index >= 0) index else 0
}

fun countRemainingSetupSteps(steps: List<SetupStepSpec>): Int = steps.count { !it.done }

fun shortOemAutostartSteps(manufacturer: String): List<String> =
    when (manufacturer.trim().lowercase(Locale.US)) {
        "xiaomi", "redmi", "poco" -> listOf(
            "1. Tap Open settings.",
            "2. Turn on Autostart for Riseup.",
            "3. Open Battery saver and choose No restrictions.",
            "4. In Recents, lock Riseup.",
        )
        "oppo", "realme", "oneplus" -> listOf(
            "1. Tap Open settings.",
            "2. Turn on Auto launch for Riseup.",
            "3. Open Battery usage and allow background activity.",
            "4. In Recents, lock Riseup.",
        )
        "vivo", "iqoo" -> listOf(
            "1. Tap Open settings.",
            "2. Turn on Autostart for Riseup.",
            "3. Allow background power consumption for Riseup.",
        )
        "huawei", "honor" -> listOf(
            "1. Tap Open settings.",
            "2. Set Riseup Launch to Manage manually.",
            "3. Turn on Auto-launch and Run in background.",
        )
        else -> listOf(
            "1. Tap Open settings.",
            "2. Turn on Autostart if your phone has it.",
        )
    }

fun countWordsInLine(line: String): Int =
    line.trim().split(Regex("""\s+""")).count { it.isNotEmpty() }
