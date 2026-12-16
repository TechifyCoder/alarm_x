package com.riseup.alarm.shield

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class AccessibilityInspectionState(
    val shieldEnabledInSystem: Boolean,
    val otherAccessibilityServices: List<String>,
)

fun isComponentEnabledInAccessibilitySettings(
    enabledServicesSetting: String?,
    packageName: String,
    serviceClassName: String,
): Boolean {
    if (enabledServicesSetting.isNullOrBlank()) return false
    return enabledServicesSetting
        .split(':')
        .asSequence()
        .map { it.trim() }
        .filter { '/' in it }
        .any { entry ->
            val pkg = entry.substringBefore('/')
            val clsRaw = entry.substringAfter('/')
            val fullCls = if (clsRaw.startsWith(".")) "$pkg$clsRaw" else clsRaw
            pkg == packageName && fullCls == serviceClassName
        }
}

fun extractOtherAccessibilityPackages(
    serviceIds: Iterable<String>,
    ownPackage: String,
): List<String> =
    serviceIds
        .asSequence()
        .mapNotNull { id ->
            val trimmed = id.trim()
            if (trimmed.isEmpty()) {
                null
            } else {
                trimmed.substringBefore('/').takeIf { it.isNotBlank() }
            }
        }
        .filter { pkg -> pkg != ownPackage }
        .distinct()
        .sorted()
        .toList()

fun inspectAccessibilityState(
    enabledServicesSetting: String?,
    enabledServiceIds: Iterable<String>,
    ownPackage: String,
    serviceClassName: String,
): AccessibilityInspectionState {
    val shieldEnabled = isComponentEnabledInAccessibilitySettings(
        enabledServicesSetting = enabledServicesSetting,
        packageName = ownPackage,
        serviceClassName = serviceClassName,
    )
    val others = extractOtherAccessibilityPackages(
        serviceIds = enabledServiceIds,
        ownPackage = ownPackage,
    )
    return AccessibilityInspectionState(
        shieldEnabledInSystem = shieldEnabled,
        otherAccessibilityServices = others,
    )
}

object AccessibilityInspector {

    fun inspect(context: Context): AccessibilityInspectionState {
        val appContext = context.applicationContext
        val ownPackage = appContext.packageName
        val serviceClass = RiseupAccessibilityService::class.java.name
        val settingValue = runCatching {
            Settings.Secure.getString(
                appContext.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
        }.getOrNull()

        val am = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val enabledIds = runCatching {
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.mapNotNull { info ->
                    info.id ?: info.resolveInfo?.serviceInfo?.packageName
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        return inspectAccessibilityState(
            enabledServicesSetting = settingValue,
            enabledServiceIds = enabledIds,
            ownPackage = ownPackage,
            serviceClassName = serviceClass,
        )
    }

    fun isShieldEnabled(context: Context): Boolean = inspect(context).shieldEnabledInSystem
}
