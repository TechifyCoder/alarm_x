package com.riseup.alarm.shield

import android.media.AudioManager
import com.riseup.alarm.session.SessionState
import java.util.Locale

const val SHIELD_MAX_MS = 1_800_000L
const val SHIELD_TEST_MODE_MS = 120_000L
const val RISEUP_PACKAGE_NAME = "com.riseup.alarm"
const val SYSTEM_UI_PACKAGE = "com.android.systemui"

enum class ShieldVerdict {
    ALLOW,
    BLOCK,
    SUSPEND,
}

enum class ShieldThreatAction {
    NONE,
    DISMISS_NOTIFICATION_SHADE,
    DISMISS_POWER_MENU,
    BRING_RISEUP_TO_FRONT,
}

data class ShieldEnvironment(
    val ownPackage: String = RISEUP_PACKAGE_NAME,
    val enabledImePackages: Set<String> = emptySet(),
    val defaultDialerPackage: String? = null,
    val settingsPackages: Set<String> = DEFAULT_SETTINGS_PACKAGES,
    val keyguardLocked: Boolean = false,
    val dialerPackages: Set<String> = emptySet(),
) {
    companion object {
        val DEFAULT_SETTINGS_PACKAGES = setOf(
            "com.android.settings",
        )
    }
}

/**
 * In-memory timestamp updated on click/scroll/touch accessibility events. Never persisted.
 */
object InteractionClock {
    @Volatile
    var lastInteractionAt: Long = 0L
        private set

    fun recordInteraction(nowMillis: Long = System.currentTimeMillis()) {
        lastInteractionAt = nowMillis
    }

    fun reset() {
        lastInteractionAt = 0L
    }
}

fun isEnforcedSessionState(state: SessionState): Boolean = when (state) {
    SessionState.RINGING,
    SessionState.MISSION,
    SessionState.MISSIONS_DONE,
    SessionState.PREP,
    -> true

    SessionState.IDLE,
    SessionState.MONITORING,
    SessionState.SNOOZED,
    SessionState.WAKE_WAIT,
    SessionState.WAKE_CHECK,
    SessionState.TL_START,
    SessionState.COMPLETED,
    SessionState.INTERRUPTED,
    -> false
}

fun isAudioCallModeActive(audioMode: Int): Boolean =
    audioMode == AudioManager.MODE_IN_CALL ||
        audioMode == AudioManager.MODE_IN_COMMUNICATION ||
        audioMode == AudioManager.MODE_RINGTONE

object ShieldPolicy {

    private val KNOWN_INSTALLER_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.oplus.appdetail",
    )

    fun decide(
        pkg: String?,
        cls: String?,
        sessionState: SessionState,
        nowMs: Long,
        enforcementStartedAt: Long,
        callActive: Boolean,
        shieldEnabled: Boolean,
        env: ShieldEnvironment = ShieldEnvironment(),
    ): ShieldVerdict {
        if (!shieldEnabled) return ShieldVerdict.ALLOW
        if (!isEnforcedSessionState(sessionState)) return ShieldVerdict.ALLOW
        if (enforcementStartedAt > 0L && (nowMs - enforcementStartedAt) >= SHIELD_MAX_MS) {
            return ShieldVerdict.ALLOW
        }
        if (callActive) return ShieldVerdict.SUSPEND

        val cleanPkg = pkg?.trim().orEmpty()
        val cleanCls = cls?.trim().orEmpty()
        val pkgLower = cleanPkg.lowercase(Locale.US)
        val clsLower = cleanCls.lowercase(Locale.US)

        if (cleanPkg.isEmpty() && cleanCls.isEmpty()) {
            return ShieldVerdict.ALLOW
        }

        // Recents, Overview, and GlobalActions power menu are always blocked during enforcement.
        if (clsLower.contains("recents") ||
            clsLower.contains("overview") ||
            clsLower.contains("globalactions")
        ) {
            return ShieldVerdict.BLOCK
        }

        if (cleanPkg == env.ownPackage) {
            return ShieldVerdict.ALLOW
        }

        if (cleanPkg.isNotEmpty() && cleanPkg in env.enabledImePackages) {
            return ShieldVerdict.ALLOW
        }

        if (cleanPkg.isNotEmpty() && (
                cleanPkg == env.defaultDialerPackage ||
                    cleanPkg in env.dialerPackages ||
                    pkgLower.contains("incallui") ||
                    pkgLower.contains("telecom")
                )
        ) {
            return ShieldVerdict.ALLOW
        }

        if (cleanPkg == SYSTEM_UI_PACKAGE) {
            if (isNotificationShadeClass(clsLower)) {
                return ShieldVerdict.BLOCK
            }
            return if (env.keyguardLocked) ShieldVerdict.ALLOW else ShieldVerdict.BLOCK
        }

        if (cleanPkg.isNotEmpty() && cleanPkg in env.settingsPackages) {
            return ShieldVerdict.BLOCK
        }

        if (pkgLower in KNOWN_INSTALLER_PACKAGES || pkgLower.contains("packageinstaller")) {
            return ShieldVerdict.BLOCK
        }

        return ShieldVerdict.BLOCK
    }

    fun classifyThreat(
        pkg: String?,
        cls: String?,
        verdict: ShieldVerdict,
    ): ShieldThreatAction {
        if (verdict != ShieldVerdict.BLOCK) return ShieldThreatAction.NONE
        val pkgClean = pkg?.trim().orEmpty()
        val clsLower = cls?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            pkgClean == SYSTEM_UI_PACKAGE && isNotificationShadeClass(clsLower) ->
                ShieldThreatAction.DISMISS_NOTIFICATION_SHADE
            clsLower.contains("globalactions") ->
                ShieldThreatAction.DISMISS_POWER_MENU
            else -> ShieldThreatAction.BRING_RISEUP_TO_FRONT
        }
    }

    private fun isNotificationShadeClass(clsLower: String): Boolean =
        clsLower.contains("notificationshade") ||
            clsLower.contains("statusbar") ||
            clsLower.contains("quicksettings")
}

fun isExplicitSystemThreatClass(cls: String?): Boolean {
    val clsLower = cls?.trim()?.lowercase(Locale.US).orEmpty()
    if (clsLower.isEmpty()) return false
    return clsLower.contains("notificationshade") ||
        clsLower.contains("quicksettings") ||
        clsLower.contains("globalactions") ||
        clsLower.contains("recents") ||
        clsLower.contains("overview")
}

fun shouldInspectShieldWindow(
    windowType: Int,
    isFocusedOrActive: Boolean,
    pkg: String?,
    cls: String?,
): Boolean {
    if (pkg.isNullOrBlank() && cls.isNullOrBlank()) return false
    return when (windowType) {
        // Application windows (TYPE_APPLICATION = 1): ignore cached/background launchers like miui.home.
        1 -> isFocusedOrActive
        // System windows (TYPE_SYSTEM = 3): ignore permanent idle StatusBar/NavigationBar unless focused or explicit threat.
        3 -> isFocusedOrActive || isExplicitSystemThreatClass(cls)
        else -> isFocusedOrActive
    }
}
