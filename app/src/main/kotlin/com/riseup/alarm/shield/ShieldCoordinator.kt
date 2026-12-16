package com.riseup.alarm.shield

import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.session.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Coordinates shield enforcement start timestamps, safety auto-release (`SHIELD_MAX_MS`),
 * and the 2-minute Developer test mode valve.
 */
class ShieldCoordinator(
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val logInfo: (String) -> Unit = { msg -> AppLog.log("I", SHIELD_TAG, msg) },
    private val logWarn: (String) -> Unit = { msg -> AppLog.log("W", SHIELD_TAG, msg) },
) {
    private val lock = Any()
    private var enforcementStartedAtMs: Long = 0L
    private var testModeExpiresAtMs: Long = 0L
    private var testModeReleasedForSession: Boolean = false
    private var disabledLoggedForSession: Boolean = false

    private val _testModeActive = MutableStateFlow(false)
    val testModeActive: StateFlow<Boolean> = _testModeActive.asStateFlow()

    private val _shieldSettingEnabled = MutableStateFlow(true)
    val shieldSettingEnabled: StateFlow<Boolean> = _shieldSettingEnabled.asStateFlow()

    private val _otherAccessibilityServices = MutableStateFlow<List<String>>(emptyList())
    val otherAccessibilityServices: StateFlow<List<String>> = _otherAccessibilityServices.asStateFlow()

    fun setShieldSettingEnabled(enabled: Boolean, fromUserAction: Boolean = false) {
        synchronized(lock) {
            val changed = _shieldSettingEnabled.value != enabled
            _shieldSettingEnabled.value = enabled
            if (!enabled && (fromUserAction || changed)) {
                disabledLoggedForSession = true
                logInfo(LOG_SHIELD_DISABLED_BY_USER)
            } else if (enabled) {
                disabledLoggedForSession = false
            }
        }
    }

    fun updateOtherAccessibilityServices(packages: List<String>) {
        synchronized(lock) {
            _otherAccessibilityServices.value = packages
        }
    }

    fun logServiceLostIfEnforced(sessionState: SessionState?): Boolean {
        if (sessionState == null || !isEnforcedSessionState(sessionState)) return false
        logWarn(LOG_SHIELD_LOST)
        return true
    }

    fun enableTestMode(): Long {
        val expiresAt: Long
        synchronized(lock) {
            val now = clockMillis()
            expiresAt = now + SHIELD_TEST_MODE_MS
            testModeExpiresAtMs = expiresAt
            testModeReleasedForSession = false
            _testModeActive.value = true
            logInfo("shield test mode enabled for 120s")
        }
        return expiresAt
    }

    fun disableTestMode() {
        synchronized(lock) {
            testModeExpiresAtMs = 0L
            testModeReleasedForSession = false
            if (_testModeActive.value) {
                _testModeActive.value = false
                logInfo("shield test mode disabled")
            }
        }
    }

    fun refreshTestModeState(): Boolean {
        synchronized(lock) {
            val now = clockMillis()
            if (_testModeActive.value && now >= testModeExpiresAtMs) {
                _testModeActive.value = false
                testModeExpiresAtMs = 0L
                testModeReleasedForSession = true
                logInfo("shield test mode expired")
            }
            return _testModeActive.value
        }
    }

    fun onSessionStateChanged(state: SessionState) {
        synchronized(lock) {
            if (isEnforcedSessionState(state)) {
                if (enforcementStartedAtMs == 0L) {
                    enforcementStartedAtMs = clockMillis()
                }
            } else {
                enforcementStartedAtMs = 0L
                testModeReleasedForSession = false
                disabledLoggedForSession = false
            }
        }
    }

    fun evaluateWindow(
        pkg: String?,
        cls: String?,
        sessionState: SessionState,
        callActive: Boolean,
        env: ShieldEnvironment,
        shieldEnabled: Boolean = true,
    ): ShieldVerdict {
        val now = clockMillis()
        val effectiveStart: Long
        val testModeBlockedByExpiry: Boolean
        val effectiveShieldEnabled: Boolean

        synchronized(lock) {
            if (isEnforcedSessionState(sessionState)) {
                if (enforcementStartedAtMs == 0L) {
                    enforcementStartedAtMs = now
                }
            } else {
                enforcementStartedAtMs = 0L
                testModeReleasedForSession = false
                disabledLoggedForSession = false
            }

            if (_testModeActive.value && now >= testModeExpiresAtMs) {
                _testModeActive.value = false
                testModeExpiresAtMs = 0L
                testModeReleasedForSession = true
                logInfo("shield test mode expired")
            }
            testModeBlockedByExpiry = testModeReleasedForSession
            effectiveShieldEnabled = shieldEnabled && _shieldSettingEnabled.value
            if (isEnforcedSessionState(sessionState) && !_shieldSettingEnabled.value && !disabledLoggedForSession) {
                disabledLoggedForSession = true
                logInfo(LOG_SHIELD_DISABLED_BY_USER)
            }

            effectiveStart = enforcementStartedAtMs
        }

        if (testModeBlockedByExpiry) {
            return ShieldVerdict.ALLOW
        }

        return ShieldPolicy.decide(
            pkg = pkg,
            cls = cls,
            sessionState = sessionState,
            nowMs = now,
            enforcementStartedAt = effectiveStart,
            callActive = callActive,
            shieldEnabled = effectiveShieldEnabled,
            env = env,
        )
    }

    companion object {
        private const val SHIELD_TAG = "Shield"
        const val LOG_SHIELD_DISABLED_BY_USER = "shield disabled by user"
        const val LOG_SHIELD_LOST = "shield service lost"
    }
}
