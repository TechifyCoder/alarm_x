package com.riseup.alarm.reliability

import android.content.ComponentName
import android.content.Intent
import java.util.Locale

enum class OemFamily {
    XIAOMI,
    OPPO,
    VIVO,
    SAMSUNG,
    HUAWEI,
    OTHERS,
}

data class OemGuidance(
    val family: OemFamily,
    val displayBrand: String,
    val stepsText: String,
)

data class OemComponentTarget(
    val packageName: String,
    val className: String,
)

fun resolveOemGuidance(manufacturer: String): OemGuidance {
    val clean = manufacturer.trim()
    val lower = clean.lowercase(Locale.US)
    val family = when (lower) {
        "xiaomi", "redmi", "poco" -> OemFamily.XIAOMI
        "oppo", "realme", "oneplus" -> OemFamily.OPPO
        "vivo", "iqoo" -> OemFamily.VIVO
        "samsung" -> OemFamily.SAMSUNG
        "huawei", "honor" -> OemFamily.HUAWEI
        else -> OemFamily.OTHERS
    }
    val displayBrand = when (lower) {
        "xiaomi" -> "Xiaomi"
        "redmi" -> "Redmi"
        "poco" -> "Poco"
        "oppo" -> "Oppo"
        "realme" -> "Realme"
        "oneplus" -> "OnePlus"
        "vivo" -> "Vivo"
        "iqoo" -> "iQOO"
        "samsung" -> "Samsung"
        "huawei" -> "Huawei"
        "honor" -> "Honor"
        "" -> "your phone"
        else -> clean.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
        }
    }
    val stepsText = when (family) {
        OemFamily.XIAOMI ->
            "1. Open Security > Permissions > Autostart and turn Riseup on. 2. Open Settings > Apps > Riseup > Battery saver and choose No restrictions. 3. In Recents, long press Riseup and tap Lock."
        OemFamily.OPPO ->
            "1. Open Settings > Apps > Riseup > Battery usage and allow background activity. 2. Turn on Auto launch for Riseup. 3. In Recents, lock the Riseup card."
        OemFamily.VIVO ->
            "1. Open Settings > Battery > Background power consumption and allow Riseup. 2. Turn on Autostart for Riseup."
        OemFamily.SAMSUNG ->
            "1. Open Settings > Apps > Riseup > Battery and choose Unrestricted. 2. Remove Riseup from Sleeping apps and Deep sleeping apps."
        OemFamily.HUAWEI ->
            "1. Open Settings > Apps > Launch > Riseup and choose Manage manually. 2. Turn on Auto-launch, Secondary launch and Run in background."
        OemFamily.OTHERS ->
            "Open Settings > Apps > Riseup > Battery and allow background activity. Turn on Autostart if your phone has it."
    }
    return OemGuidance(
        family = family,
        displayBrand = displayBrand,
        stepsText = stepsText,
    )
}

fun autostartComponentTargetsForFamily(family: OemFamily): List<OemComponentTarget> = when (family) {
    OemFamily.XIAOMI -> listOf(
        OemComponentTarget(
            packageName = "com.miui.securitycenter",
            className = "com.miui.permcenter.autostart.AutoStartManagementActivity",
        ),
    )
    OemFamily.OPPO -> listOf(
        OemComponentTarget(
            packageName = "com.coloros.safecenter",
            className = "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        ),
        OemComponentTarget(
            packageName = "com.oplus.battery",
            className = "com.oplus.powermanager.fuelgaue.PowerControlActivity",
        ),
        OemComponentTarget(
            packageName = "com.oneplus.security",
            className = "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        ),
    )
    OemFamily.VIVO -> listOf(
        OemComponentTarget(
            packageName = "com.iqoo.secure",
            className = "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
        ),
        OemComponentTarget(
            packageName = "com.vivo.permissionmanager",
            className = "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        ),
    )
    OemFamily.SAMSUNG -> listOf(
        OemComponentTarget(
            packageName = "com.samsung.android.lool",
            className = "com.samsung.android.sm.battery.ui.BatteryActivity",
        ),
        OemComponentTarget(
            packageName = "com.samsung.android.sm",
            className = "com.samsung.android.sm.ui.battery.BatteryActivity",
        ),
    )
    OemFamily.HUAWEI -> listOf(
        OemComponentTarget(
            packageName = "com.huawei.systemmanager",
            className = "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        ),
        OemComponentTarget(
            packageName = "com.huawei.systemmanager",
            className = "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
        ),
    )
    OemFamily.OTHERS -> emptyList()
}

fun buildAutostartIntents(manufacturer: String): List<Intent> {
    val guidance = resolveOemGuidance(manufacturer)
    return autostartComponentTargetsForFamily(guidance.family).map { target ->
        Intent().apply {
            component = ComponentName(target.packageName, target.className)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
