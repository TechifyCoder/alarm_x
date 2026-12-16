package com.riseup.alarm.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.missions.SquatPhase
import com.riseup.alarm.missions.SquatRejectReason
import com.riseup.alarm.sensors.AndroidSensorGateway
import com.riseup.alarm.sensors.DEBUG_LOG_TAIL_LIMIT
import com.riseup.alarm.sensors.SensorAccuracyLabel
import com.riseup.alarm.sensors.SensorHub
import com.riseup.alarm.sensors.SensorSnapshot
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.sensors.formatOneDecimal
import com.riseup.alarm.sensors.formatSensorDebugLog
import com.riseup.alarm.sensors.formatTwoDecimals
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SensorLabScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val sensorHub = remember(context) {
        SensorHub(gateway = AndroidSensorGateway(context))
    }
    val snapshot by sensorHub.state.collectAsStateWithLifecycle()
    val devConfig by AppContainer.devConfigStore.config.collectAsStateWithLifecycle(initialValue = null)

    var showRationale by rememberSaveable { mutableStateOf(false) }
    var showPermanentDenied by rememberSaveable { mutableStateOf(false) }
    var showTemporaryDenied by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(devConfig) {
        devConfig?.let(sensorHub::updateDevConfig)
    }

    LaunchedEffect(snapshot.isListening) {
        while (snapshot.isListening) {
            delay(1_000L)
            sensorHub.tickCadence()
        }
    }

    DisposableEffect(lifecycleOwner, sensorHub) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                sensorHub.onStop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sensorHub.onStop()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        when (decideActivityPermissionResult(granted, shouldShowActivityRationale(context))) {
            ActivityPermissionResultAction.START_SENSORS -> {
                showTemporaryDenied = false
                sensorHub.start()
            }
            ActivityPermissionResultAction.SHOW_PERMANENT_DENIAL_DIALOG -> {
                showTemporaryDenied = false
                showPermanentDenied = true
            }
            ActivityPermissionResultAction.SHOW_DENIED_MESSAGE -> {
                showTemporaryDenied = true
            }
        }
    }

    ActivityPermissionRationaleDialog(
        visible = showRationale,
        onContinue = {
            showRationale = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                permissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            } else {
                sensorHub.start()
            }
        },
        onDismiss = { showRationale = false },
    )

    ActivityPermissionDeniedDialog(
        visible = showPermanentDenied,
        onOpenSettings = {
            showPermanentDenied = false
            openAppDetailsSettings(context)
        },
        onDismiss = { showPermanentDenied = false },
    )

    val copiedMessage = stringResource(R.string.sensor_lab_debug_copied)
    val clipLabel = stringResource(R.string.title_sensor_lab)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.surfaceHigh,
                    contentColor = colors.textPrimary,
                    shape = MaterialTheme.shapes.small,
                )
            }
        },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space12, vertical = RiseupSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    ArrowBackOutlineIcon(tint = colors.textPrimary)
                }
                Text(
                    text = stringResource(R.string.title_sensor_lab),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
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
            Button(
                onClick = {
                    when (
                        decideActivityPermissionStartAction(
                            sdkInt = Build.VERSION.SDK_INT,
                            hasPermission = hasActivityRecognitionPermission(context),
                        )
                    ) {
                        ActivityPermissionStartAction.START_SENSORS -> {
                            showTemporaryDenied = false
                            sensorHub.start()
                        }
                        ActivityPermissionStartAction.SHOW_RATIONALE -> {
                            showRationale = true
                        }
                    }
                },
                enabled = !snapshot.isListening,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                    disabledContainerColor = colors.surfaceHigh,
                    disabledContentColor = colors.textPrimary,
                ),
            ) {
                Text(
                    text = stringResource(
                        if (snapshot.isListening) {
                            R.string.sensor_lab_listening
                        } else {
                            R.string.sensor_lab_start_sensors
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            LiveTelemetryCard(
                snapshot = snapshot,
                showPermissionDeniedError = showTemporaryDenied,
            )

            SensorAvailabilityCard(availability = snapshot.availability)

            OutlinedButton(
                onClick = {
                    val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                    val androidVer = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
                    val payload = formatSensorDebugLog(
                        deviceModel = model,
                        androidVersion = androidVer,
                        availability = snapshot.availability,
                        devConfig = devConfig ?: DevConfig(),
                        lastLogLines = AppLog.lastLines(DEBUG_LOG_TAIL_LIMIT),
                    )
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, payload))
                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Text(
                    text = stringResource(R.string.sensor_lab_copy_debug_log),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(RiseupSpacing.Space16),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    Text(
                        text = stringResource(R.string.sensor_lab_path_plot_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.sensor_lab_path_plot_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                    )
                }
            }

            DevConfigCard(
                config = devConfig,
                onChange = { next ->
                    scope.launch { AppContainer.devConfigStore.setConfig(next) }
                },
                onReset = {
                    scope.launch { AppContainer.devConfigStore.resetToDefaults() }
                },
            )
        }
    }
}

@Composable
private fun LiveTelemetryCard(
    snapshot: SensorSnapshot,
    showPermissionDeniedError: Boolean,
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
                .padding(RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            Text(
                text = stringResource(R.string.sensor_lab_live_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            if (snapshot.hasStepFallbackWarning) {
                SensorLabNoticeBox(text = stringResource(R.string.sensor_lab_no_step_or_accel), isError = true)
            }
            if (showPermissionDeniedError) {
                SensorLabNoticeBox(text = stringResource(R.string.activity_permission_denied_inline), isError = true)
            }
            if (!snapshot.isListening) {
                Text(
                    text = stringResource(R.string.sensor_lab_idle_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            }
            val accuracyText = stringResource(
                when (snapshot.headingAccuracy) {
                    SensorAccuracyLabel.HIGH -> R.string.sensor_accuracy_high
                    SensorAccuracyLabel.MEDIUM -> R.string.sensor_accuracy_medium
                    SensorAccuracyLabel.LOW -> R.string.sensor_accuracy_low
                    SensorAccuracyLabel.UNRELIABLE -> R.string.sensor_accuracy_unreliable
                },
            )
            val headingValue = snapshot.headingDegrees?.let { deg ->
                stringResource(R.string.sensor_lab_heading_value, formatOneDecimal(deg), accuracyText)
            } ?: stringResource(R.string.sensor_lab_value_none)

            MetricRow(
                label = stringResource(R.string.sensor_lab_steps_total),
                value = snapshot.stepsTotal.toString(),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_steps_accepted),
                value = snapshot.acceptedSteps.toString(),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_steps_rejected),
                value = snapshot.rejectedSteps.toString(),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_cadence),
                value = stringResource(R.string.sensor_lab_cadence_value, formatOneDecimal(snapshot.cadenceSpm)),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_heading),
                value = headingValue,
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_vertical_accel),
                value = stringResource(
                    R.string.sensor_lab_accel_value,
                    formatTwoDecimals(snapshot.verticalLinearAccel),
                ),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_gyro_magnitude),
                value = stringResource(
                    R.string.sensor_lab_gyro_value,
                    formatTwoDecimals(snapshot.gyroMagnitude),
                ),
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_phone_tilt),
                value = stringResource(
                    R.string.sensor_lab_tilt_value,
                    formatOneDecimal(snapshot.phoneTiltDegrees),
                ),
            )
            val squatPhaseText = stringResource(
                when (snapshot.squatPhase) {
                    SquatPhase.IDLE -> R.string.squat_phase_idle
                    SquatPhase.DOWN_1 -> R.string.squat_phase_down_1
                    SquatPhase.UP_2 -> R.string.squat_phase_up_2
                    SquatPhase.DOWN_3 -> R.string.squat_phase_down_3
                },
            )
            val rejectReasonText = stringResource(
                when (snapshot.lastSquatRejectReason) {
                    null -> R.string.squat_reject_none
                    SquatRejectReason.TOO_FAST -> R.string.squat_reject_too_fast
                    SquatRejectReason.TOO_SLOW -> R.string.squat_reject_too_slow
                    SquatRejectReason.SHAKING -> R.string.squat_reject_shaking
                    SquatRejectReason.TILTED -> R.string.squat_reject_tilted
                    SquatRejectReason.WEAK -> R.string.squat_reject_weak
                },
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_squat_state),
                value = squatPhaseText,
            )
            MetricRow(
                label = stringResource(R.string.sensor_lab_squat_reject),
                value = rejectReasonText,
            )
        }
    }
}

@Composable
private fun SensorAvailabilityCard(
    availability: Map<SensorTypeKey, Boolean>,
) {
    val colors = RiseupThemeTokens.colors
    val availableLabel = stringResource(R.string.sensor_status_available)
    val missingLabel = stringResource(R.string.sensor_status_missing)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            Text(
                text = stringResource(R.string.sensor_lab_sensors_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            SensorTypeKey.entries.forEach { key ->
                val available = availability[key] == true
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = key.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (available) availableLabel else missingLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (available) colors.textPrimary else colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
) {
    val colors = RiseupThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun SensorLabNoticeBox(
    text: String,
    isError: Boolean,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = if (isError) colors.danger else colors.outline),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.padding(RiseupSpacing.Space12),
        )
    }
}
