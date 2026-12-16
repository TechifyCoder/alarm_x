package com.riseup.alarm.shield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.riseup.alarm.AppContainer
import com.riseup.alarm.MainActivity
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Accessibility shield keeping Riseup visible during enforced alarm session states.
 * Never reads or logs window text or user content; inspects only package and class names.
 */
class RiseupAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sessionObserverJob: Job? = null
    private var verificationJob: Job? = null
    private var overlayController: ShieldGuardOverlayController? = null
    private var wakeupCheckOverlay: WakeupCheckOverlayController? = null
    private var lastInterventionAtMs: Long = 0L
    private var lastPackageRefreshMs: Long = 0L
    private var lostLogged: Boolean = false
    private var cachedSettingsPackages: Set<String> = ShieldEnvironment.DEFAULT_SETTINGS_PACKAGES
    private var cachedDialerPackages: Set<String> = emptySet()
    private var cachedImePackages: Set<String> = emptySet()

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppContainer.init(applicationContext)
        isServiceConnected = true
        lostLogged = false
        initOverlayController()
        ensureFallbackServiceInfo()
        refreshCachedPackages()
        val inspection = AccessibilityInspector.inspect(applicationContext)
        AppContainer.shieldCoordinator.updateOtherAccessibilityServices(inspection.otherAccessibilityServices)
        startSessionObserver()
        AppLog.log("I", SHIELD_SERVICE_TAG, "shield service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType

        if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
            eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START ||
            eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_END
        ) {
            InteractionClock.recordInteraction(System.currentTimeMillis())
        }

        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName?.toString() == packageName
        ) {
            overlayController?.onMainActivityInFront()
        }

        val sessionState = AppContainer.sessionRepository.session.value.state
        if (!isEnforcedSessionState(sessionState)) {
            overlayController?.dismiss()
            return
        }

        val env = currentEnvironment()
        val callActive = currentCallActive()
        val coordinator = AppContainer.shieldCoordinator
        val ownInFront = isOwnPackageInFront()

        val candidates = collectWindowPackageClasses(event, ownInFront)
        for ((pkg, cls) in candidates) {
            val verdict = coordinator.evaluateWindow(
                pkg = pkg,
                cls = cls,
                sessionState = sessionState,
                callActive = callActive,
                env = env,
            )
            if (verdict == ShieldVerdict.SUSPEND) {
                overlayController?.dismiss()
                verificationJob?.cancel()
                return
            }
            val threat = ShieldPolicy.classifyThreat(pkg, cls, verdict)
            if (threat != ShieldThreatAction.NONE) {
                if (ownInFront && threat == ShieldThreatAction.BRING_RISEUP_TO_FRONT) {
                    continue
                }
                enforceThreatAction(pkg, cls, threat, ownInFront)
                return
            }
        }
        if (ownInFront) {
            overlayController?.onMainActivityInFront()
        }
    }

    override fun onInterrupt() {
        verificationJob?.cancel()
        overlayController?.releaseAll()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        overlayController?.releaseAll()
        wakeupCheckOverlay?.dismiss()
        activeInstance = null
        logIfLostMidSession()
        isServiceConnected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        overlayController?.releaseAll()
        overlayController = null
        wakeupCheckOverlay?.dismiss()
        wakeupCheckOverlay = null
        activeInstance = null
        logIfLostMidSession()
        isServiceConnected = false
        verificationJob?.cancel()
        sessionObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun logIfLostMidSession() {
        if (lostLogged) return
        val state = runCatching { AppContainer.sessionRepository.session.value.state }.getOrNull()
        if (AppContainer.shieldCoordinator.logServiceLostIfEnforced(state)) {
            lostLogged = true
        }
    }

    private fun startSessionObserver() {
        sessionObserverJob?.cancel()
        sessionObserverJob = serviceScope.launch {
            AppContainer.sessionRepository.session.collect { session ->
                AppContainer.shieldCoordinator.onSessionStateChanged(session.state)
                if (!isEnforcedSessionState(session.state)) {
                    verificationJob?.cancel()
                    overlayController?.dismiss()
                }
            }
        }
    }

    private fun ensureFallbackServiceInfo() {
        val current = serviceInfo ?: return
        if (current.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) {
            current.flags = current.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            current.notificationTimeout = 50L
            runCatching { setServiceInfo(current) }
        }
    }

    private fun collectWindowPackageClasses(
        event: AccessibilityEvent,
        ownInFront: Boolean,
    ): List<Pair<String?, String?>> {
        val list = mutableListOf<Pair<String?, String?>>()
        val activeWindows: List<AccessibilityWindowInfo> = runCatching { windows }.getOrDefault(emptyList())
        for (window in activeWindows) {
            val windowType = window.type
            if (windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
                windowType == AccessibilityWindowInfo.TYPE_INPUT_METHOD
            ) {
                continue
            }
            val isFocusedOrActive = window.isFocused || window.isActive
            val root = runCatching { window.root }.getOrNull()
            if (root != null) {
                try {
                    val pkg = root.packageName?.toString()
                    val cls = root.className?.toString()
                    if (shouldInspectShieldWindow(windowType, isFocusedOrActive, pkg, cls)) {
                        list += pkg to cls
                    }
                } finally {
                    recycleCompat(root)
                }
            }
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val eventPkg = event.packageName?.toString()
            val eventCls = event.className?.toString()
            if (!eventPkg.isNullOrBlank() || !eventCls.isNullOrBlank()) {
                val explicitThreat = isExplicitSystemThreatClass(eventCls)
                if (explicitThreat || !ownInFront) {
                    list += eventPkg to eventCls
                }
            }
        }
        return list
    }

    private fun initOverlayController() {
        if (overlayController != null) return
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        overlayController = ShieldGuardOverlayController(
            host = AndroidShieldOverlayHost(
                context = this,
                windowManager = windowManager,
                overlayText = getString(R.string.shield_guard_overlay_text),
            ),
            timer = HandlerOverlayTimer(),
            maxDurationMs = GUARD_OVERLAY_MAX_MS,
        )
        wakeupCheckOverlay = WakeupCheckOverlayController(
            context = this,
            windowManager = windowManager,
        )
        activeInstance = this
    }

    private fun enforceThreatAction(
        pkg: String?,
        cls: String?,
        threat: ShieldThreatAction,
        ownInFront: Boolean,
    ) {
        val now = System.currentTimeMillis()
        if ((now - lastInterventionAtMs) < INTERVENTION_COOLDOWN_MS) return
        lastInterventionAtMs = now

        if (!ownInFront || threat != ShieldThreatAction.BRING_RISEUP_TO_FRONT) {
            overlayController?.onBlock()
        }

        val logPkg = pkg?.takeIf { it.isNotBlank() } ?: "unknown"
        val logCls = cls?.takeIf { it.isNotBlank() } ?: "unknown"
        AppLog.log("W", SHIELD_SERVICE_TAG, "shield blocked pkg=$logPkg cls=$logCls")

        when (threat) {
            ShieldThreatAction.NONE -> Unit
            ShieldThreatAction.DISMISS_NOTIFICATION_SHADE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                } else {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
            ShieldThreatAction.DISMISS_POWER_MENU -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                relaunchMainActivity()
            }
            ShieldThreatAction.BRING_RISEUP_TO_FRONT -> {
                relaunchMainActivity()
                scheduleFrontVerification()
            }
        }
    }

    private fun relaunchMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        }
        runCatching { startActivity(intent) }
    }

    private fun scheduleFrontVerification() {
        verificationJob?.cancel()
        verificationJob = serviceScope.launch {
            delay(RELAUNCH_VERIFY_DELAY_MS)
            val state = AppContainer.sessionRepository.session.value.state
            if (!isEnforcedSessionState(state) || currentCallActive()) return@launch
            if (!isOwnPackageInFront()) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                delay(GLOBAL_ACTION_STEP_DELAY_MS)
                performGlobalAction(GLOBAL_ACTION_HOME)
                delay(GLOBAL_ACTION_STEP_DELAY_MS)
                relaunchMainActivity()
            }
        }
    }

    private fun isOwnPackageInFront(): Boolean {
        val activeWindows = runCatching { windows }.getOrDefault(emptyList())
        for (window in activeWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (!window.isFocused && !window.isActive) continue
            val root = runCatching { window.root }.getOrNull()
            if (root != null) {
                try {
                    if (root.packageName?.toString() == packageName) return true
                } finally {
                    recycleCompat(root)
                }
            }
        }
        return false
    }

    private fun currentCallActive(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        return isAudioCallModeActive(mode)
    }

    private fun currentEnvironment(): ShieldEnvironment {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val telecomManager = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val defaultDialer = runCatching { telecomManager?.defaultDialerPackage }.getOrNull()
        val now = System.currentTimeMillis()
        if ((now - lastPackageRefreshMs) >= PACKAGE_CACHE_TTL_MS) {
            refreshCachedPackages()
        }
        return ShieldEnvironment(
            ownPackage = packageName,
            enabledImePackages = cachedImePackages,
            defaultDialerPackage = defaultDialer,
            settingsPackages = cachedSettingsPackages,
            keyguardLocked = keyguardManager?.isKeyguardLocked == true,
            dialerPackages = cachedDialerPackages,
        )
    }

    private fun refreshCachedPackages() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        cachedImePackages = runCatching {
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        }.getOrDefault(emptySet())

        val pm = packageManager
        val intents = listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
        )
        val resolved = mutableSetOf<String>()
        resolved += ShieldEnvironment.DEFAULT_SETTINGS_PACKAGES
        intents.forEach { intent ->
            val matches = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
            }.getOrDefault(emptyList())
            matches.forEach { info ->
                info.activityInfo?.packageName?.let(resolved::add)
            }
        }
        cachedSettingsPackages = resolved

        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
        val dialMatches = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(dialIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(dialIntent, 0)
            }
        }.getOrDefault(emptyList())
        cachedDialerPackages = dialMatches
            .mapNotNull { info -> info.activityInfo?.packageName }
            .toSet()

        lastPackageRefreshMs = System.currentTimeMillis()
    }

    private fun recycleCompat(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    companion object {
        private const val SHIELD_SERVICE_TAG = "ShieldService"
        private const val INTERVENTION_COOLDOWN_MS = 350L
        private const val PACKAGE_CACHE_TTL_MS = 30_000L
        private const val RELAUNCH_VERIFY_DELAY_MS = 400L
        private const val GLOBAL_ACTION_STEP_DELAY_MS = 80L
        const val LOG_SHIELD_LOST = "shield service lost"

        @Volatile
        var isServiceConnected: Boolean = false
            private set

        @Volatile
        private var activeInstance: RiseupAccessibilityService? = null

        fun showWakeupCheckOverlay(
            check: com.riseup.alarm.engine.ActiveWakeupCheck,
            onTapNumber: (Int) -> Unit,
        ): Boolean = activeInstance?.wakeupCheckOverlay?.showOrUpdate(check, onTapNumber) ?: false

        fun dismissWakeupCheckOverlay() {
            activeInstance?.wakeupCheckOverlay?.dismiss()
        }
    }
}
