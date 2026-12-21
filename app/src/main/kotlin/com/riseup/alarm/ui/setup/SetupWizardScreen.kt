package com.riseup.alarm.ui.setup

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.reliability.ReliabilityItemId
import com.riseup.alarm.reliability.buildAccessibilitySettingsIntent
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.buildAutostartIntents
import com.riseup.alarm.reliability.buildBatteryOptimizationIntent
import com.riseup.alarm.reliability.buildBatterySettingsFallbackIntents
import com.riseup.alarm.reliability.buildDndSettingsIntents
import com.riseup.alarm.reliability.buildExactAlarmSettingsIntent
import com.riseup.alarm.reliability.buildFullScreenSettingsIntent
import com.riseup.alarm.reliability.buildNotificationSettingsIntent
import com.riseup.alarm.reliability.decideFixPermissionAction
import com.riseup.alarm.reliability.FixPermissionFlowAction
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

@Composable
fun SetupWizardScreen(
    onClose: () -> Unit,
    startAtFirstMissingCritical: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: SetupWizardViewModel = viewModel(
        key = "setup_wizard_$startAtFirstMissingCritical",
        factory = SetupWizardViewModel.factory(
            signalReader = AppContainer.reliabilitySignalReader,
            reliabilityStore = AppContainer.reliabilityStore,
            alarmRepository = AppContainer.alarmRepository,
            startAtFirstMissingCritical = startAtFirstMissingCritical,
        ),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (!viewModel.goBack()) {
            onClose()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.markNotificationAsked()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shouldShow = context.shouldShowRationaleSafe(Manifest.permission.POST_NOTIFICATIONS)
            if (decideFixPermissionAction(true, shouldShow, !shouldShow) ==
                FixPermissionFlowAction.OPEN_APP_DETAILS
            ) {
                viewModel.markNotificationsPermanentlyDenied()
            }
        }
        viewModel.refresh()
    }

    val activityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.markActivityAsked()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val shouldShow = context.shouldShowRationaleSafe(Manifest.permission.ACTIVITY_RECOGNITION)
            if (decideFixPermissionAction(true, shouldShow, !shouldShow) ==
                FixPermissionFlowAction.OPEN_APP_DETAILS
            ) {
                viewModel.markActivityPermanentlyDenied()
            }
        }
        viewModel.refresh()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space12, vertical = RiseupSpacing.Space8),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    IconButton(
                        onClick = {
                            if (!viewModel.goBack()) {
                                onClose()
                            }
                        },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        ArrowBackOutlineIcon(tint = colors.textPrimary)
                    }
                    Text(
                        text = stringResource(R.string.title_setup_wizard),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (!uiState.isLoading && uiState.steps.isNotEmpty() && !uiState.isCompleteStep) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = RiseupSpacing.Space12),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.setup_step_progress,
                                uiState.currentStepIndex + 1,
                                uiState.steps.size,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted,
                        )
                        SetupProgressBar(
                            currentIndex = uiState.currentStepIndex,
                            totalSteps = uiState.steps.size,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            when {
                uiState.isLoading -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(width = 1.dp, color = colors.outline),
                    ) {
                        Text(
                            text = stringResource(R.string.reliability_checking),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textMuted,
                            modifier = Modifier.padding(RiseupSpacing.Space24),
                        )
                    }
                }
                uiState.isCompleteStep -> {
                    SetupReadyCard(
                        score = uiState.reliabilityScore,
                        selfTestArmed = uiState.selfTestArmed,
                        onTestAlarm = {
                            scope.launch {
                                val armed = AppContainer.realAlarmScheduler.scheduleSelfTestIn60Seconds()
                                if (armed) {
                                    viewModel.markSelfTestArmed()
                                }
                            }
                        },
                        onDone = onClose,
                    )
                }
                else -> {
                    val step = uiState.currentStep ?: return@Column
                    SetupWizardStepCard(
                        step = step,
                        notificationsDenied = uiState.notificationsPermanentlyDenied,
                        batteryFallback = uiState.batteryFallbackMode,
                        activityDenied = uiState.activityPermanentlyDenied,
                        shieldUnderstood = uiState.shieldUnderstood,
                        onToggleShieldUnderstood = viewModel::setShieldUnderstood,
                        onPrimaryAction = {
                            when (step.id) {
                                SetupStepId.NOTIFICATIONS -> {
                                    if (uiState.notificationsPermanentlyDenied ||
                                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                                    ) {
                                        launchIntentWithAppDetailsFallback(
                                            intents = listOf(buildNotificationSettingsIntent(context.packageName)),
                                            packageName = context.packageName,
                                            starter = { context.startActivity(it) },
                                        )
                                    } else {
                                        scope.launch {
                                            val asked = AppContainer.alarmMetaStore.hasAskedNotificationPermission() ||
                                                AppContainer.reliabilityStore.current().notificationPermissionAsked
                                            val shouldShow = context.shouldShowRationaleSafe(
                                                Manifest.permission.POST_NOTIFICATIONS,
                                            )
                                            if (decideFixPermissionAction(asked, shouldShow) ==
                                                FixPermissionFlowAction.OPEN_APP_DETAILS
                                            ) {
                                                viewModel.markNotificationsPermanentlyDenied()
                                                launchIntentWithAppDetailsFallback(
                                                    intents = listOf(buildNotificationSettingsIntent(context.packageName)),
                                                    packageName = context.packageName,
                                                    starter = { context.startActivity(it) },
                                                )
                                            } else {
                                                AppContainer.alarmMetaStore.markNotificationPermissionAsked()
                                                viewModel.markNotificationAsked()
                                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }
                                    }
                                }
                                SetupStepId.ALARMS -> launchIntentWithAppDetailsFallback(
                                    intents = listOf(buildExactAlarmSettingsIntent(context.packageName)),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                                SetupStepId.LOCKSCREEN -> launchIntentWithAppDetailsFallback(
                                    intents = listOf(buildFullScreenSettingsIntent(context.packageName)),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                                SetupStepId.BATTERY -> {
                                    if (!uiState.batteryFallbackMode) {
                                        val launched = runCatching {
                                            context.startActivity(buildBatteryOptimizationIntent(context.packageName))
                                            true
                                        }.getOrDefault(false)
                                        if (!launched) {
                                            viewModel.enableBatteryFallbackMode()
                                            launchIntentWithAppDetailsFallback(
                                                intents = buildBatterySettingsFallbackIntents(),
                                                packageName = context.packageName,
                                                starter = { context.startActivity(it) },
                                            )
                                        } else {
                                            viewModel.enableBatteryFallbackMode()
                                        }
                                    } else {
                                        launchIntentWithAppDetailsFallback(
                                            intents = buildBatterySettingsFallbackIntents(),
                                            packageName = context.packageName,
                                            starter = { context.startActivity(it) },
                                        )
                                    }
                                }
                                SetupStepId.AUTOSTART -> launchIntentWithAppDetailsFallback(
                                    intents = buildAutostartIntents(Build.MANUFACTURER),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                                SetupStepId.DND -> launchIntentWithAppDetailsFallback(
                                    intents = buildDndSettingsIntents(),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                                SetupStepId.ACTIVITY -> {
                                    if (uiState.activityPermanentlyDenied ||
                                        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                                    ) {
                                        launchIntentWithAppDetailsFallback(
                                            intents = listOf(buildAppDetailsIntent(context.packageName)),
                                            packageName = context.packageName,
                                            starter = { context.startActivity(it) },
                                        )
                                    } else {
                                        scope.launch {
                                            val asked = AppContainer.reliabilityStore.current().activityPermissionAsked
                                            val shouldShow = context.shouldShowRationaleSafe(
                                                Manifest.permission.ACTIVITY_RECOGNITION,
                                            )
                                            if (decideFixPermissionAction(asked, shouldShow) ==
                                                FixPermissionFlowAction.OPEN_APP_DETAILS
                                            ) {
                                                viewModel.markActivityPermanentlyDenied()
                                                launchIntentWithAppDetailsFallback(
                                                    intents = listOf(buildAppDetailsIntent(context.packageName)),
                                                    packageName = context.packageName,
                                                    starter = { context.startActivity(it) },
                                                )
                                            } else {
                                                viewModel.markActivityAsked()
                                                activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                                            }
                                        }
                                    }
                                }
                                SetupStepId.CAMERA -> launchIntentWithAppDetailsFallback(
                                    intents = listOf(buildAppDetailsIntent(context.packageName)),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                                SetupStepId.SHIELD -> launchIntentWithAppDetailsFallback(
                                    intents = listOf(buildAccessibilitySettingsIntent()),
                                    packageName = context.packageName,
                                    starter = { context.startActivity(it) },
                                )
                            }
                        },
                        onOpenAppInfo = {
                            launchIntentWithAppDetailsFallback(
                                intents = listOf(buildAppDetailsIntent(context.packageName)),
                                packageName = context.packageName,
                                starter = { context.startActivity(it) },
                            )
                        },
                        onConfirmManualDone = {
                            when (step.id) {
                                SetupStepId.AUTOSTART -> viewModel.markAutostartDone()
                                SetupStepId.DND -> viewModel.markDndDone()
                                else -> Unit
                            }
                        },
                        onNext = viewModel::goNext,
                        onSkip = viewModel::skipCurrentStep,
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupReadyCard(
    score: com.riseup.alarm.reliability.ReliabilityScore,
    selfTestArmed: Boolean,
    onTestAlarm: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Text(
                text = stringResource(R.string.setup_ready_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            SetupReadyRing(
                percent = score.percent,
                label = score.label,
            )
            if (selfTestArmed) {
                Text(
                    text = stringResource(R.string.reliability_self_test_armed),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = onTestAlarm,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.setup_test_my_alarm),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            OutlinedButton(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Text(
                    text = stringResource(R.string.setup_status_done),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }
        }
    }
}

private fun Context.shouldShowRationaleSafe(permission: String): Boolean {
    val activity = findActivitySafe() ?: return true
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
}

private tailrec fun Context.findActivitySafe(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivitySafe()
    else -> null
}
