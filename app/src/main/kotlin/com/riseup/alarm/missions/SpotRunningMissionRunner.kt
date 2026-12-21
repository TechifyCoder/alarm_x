package com.riseup.alarm.missions

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.sensors.AndroidSensorGateway
import com.riseup.alarm.sensors.SensorHub
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay

@Composable
fun SpotRunningMissionRunner(
    config: MissionConfig.Running,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors
    val gateway = remember(context) { AndroidSensorGateway(context) }
    val availability = remember(gateway) { gateway.availableSensors() }
    val stepSource = remember(availability) { resolveSpotStepSource(availability) }

    LaunchedEffect(stepSource) {
        if (stepSource != SpotStepSource.STEP_DETECTOR) {
            AppLog.log("E", "SpotRunning", ERROR_NO_STEP_SENSOR)
        }
        if (stepSource == SpotStepSource.NONE) {
            AppLog.log("E", "SpotRunning", SensorHub.ERROR_NO_STEP_OR_ACCEL)
        }
    }

    if (stepSource == SpotStepSource.NONE) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surfaceHigh,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(width = 1.dp, color = colors.danger),
        ) {
            Text(
                text = stringResource(R.string.sensor_lab_no_step_or_accel),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(RiseupSpacing.Space16),
            )
        }
        return
    }

    val loadedDevConfig by produceState<DevConfig?>(initialValue = null) {
        value = AppContainer.devConfigStore.current()
    }
    val devConfig = loadedDevConfig
    if (devConfig == null) {
        Text(
            text = stringResource(R.string.sensor_lab_loading),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
        )
        return
    }

    val controller = remember(config, devConfig, stepSource) {
        SpotRunningController(
            config = config,
            startProgressJson = startProgressJson,
            devConfig = devConfig,
            stepSource = stepSource,
            onProgress = onProgress,
            onComplete = onComplete,
            onVibrateRestart = { vibrateSpotOnce(context, SPOT_IDLE_VIBRATE_MS) },
            enableLocalIdleReset = false,
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, gateway, controller, availability) {
        val hasGravity = availability[SensorTypeKey.GRAVITY] == true
        val hasLinearAccel = availability[SensorTypeKey.LINEAR_ACCELERATION] == true
        val needRawAccel = stepSource == SpotStepSource.ACCEL_FALLBACK || !hasGravity || !hasLinearAccel
        var registered = false

        fun registerSensors() {
            if (registered) return
            registered = true
            if (stepSource == SpotStepSource.STEP_DETECTOR) {
                gateway.register(
                    type = SensorTypeKey.STEP_DETECTOR,
                    onSample = { sample ->
                        val stepCount = if (sample.values.isNotEmpty() && sample.values[0] >= 1f) {
                            sample.values[0].toInt().coerceAtLeast(1)
                        } else {
                            1
                        }
                        repeat(stepCount) {
                            controller.onStepDetectorEvent(sample.timestampMillis)
                        }
                    },
                    onAccuracy = {},
                )
            }
            if (hasGravity) {
                gateway.register(
                    type = SensorTypeKey.GRAVITY,
                    onSample = { sample ->
                        if (sample.values.size >= 3) {
                            controller.onGravitySample(sample.values[0], sample.values[1], sample.values[2])
                        }
                    },
                    onAccuracy = {},
                )
            }
            if (hasLinearAccel) {
                gateway.register(
                    type = SensorTypeKey.LINEAR_ACCELERATION,
                    onSample = { sample ->
                        if (sample.values.size >= 3) {
                            controller.onLinearAccelSample(
                                tMs = sample.timestampMillis,
                                ax = sample.values[0],
                                ay = sample.values[1],
                                az = sample.values[2],
                            )
                        }
                    },
                    onAccuracy = {},
                )
            }
            if (availability[SensorTypeKey.GYROSCOPE] == true) {
                gateway.register(
                    type = SensorTypeKey.GYROSCOPE,
                    onSample = { sample ->
                        if (sample.values.size >= 3) {
                            controller.onGyroSample(
                                tMs = sample.timestampMillis,
                                gx = sample.values[0],
                                gy = sample.values[1],
                                gz = sample.values[2],
                            )
                        }
                    },
                    onAccuracy = {},
                )
            }
            if (needRawAccel && availability[SensorTypeKey.ACCELEROMETER] == true) {
                gateway.register(
                    type = SensorTypeKey.ACCELEROMETER,
                    onSample = { sample ->
                        if (sample.values.size >= 3) {
                            controller.onRawAccelSample(
                                tMs = sample.timestampMillis,
                                ax = sample.values[0],
                                ay = sample.values[1],
                                az = sample.values[2],
                                hasGravitySensor = hasGravity,
                                hasLinearAccelSensor = hasLinearAccel,
                            )
                        }
                    },
                    onAccuracy = {},
                )
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registerSensors()
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> registerSensors()
                Lifecycle.Event.ON_STOP -> {
                    if (registered) {
                        gateway.unregisterAll()
                        registered = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            gateway.unregisterAll()
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            delay(500L)
            controller.tick()
        }
    }

    val uiState by controller.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpotProgressRing(
            countedSteps = uiState.countedSteps,
            targetSteps = uiState.targetSteps,
        )

        if (uiState.lowerAccuracyMode) {
            Surface(
                color = colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Text(
                    text = stringResource(R.string.spot_lower_accuracy),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space12,
                        vertical = RiseupSpacing.Space8,
                    ),
                )
            }
        }

        SpotCadenceMeterCard(
            cadenceSpm = uiState.cadenceSpm,
            minCadenceSpm = uiState.minCadenceSpm,
        )

        SpotHintCard(hint = uiState.hint)
    }
}

@Composable
private fun SpotProgressRing(
    countedSteps: Int,
    targetSteps: Int,
) {
    val colors = RiseupThemeTokens.colors
    val progressFraction = if (targetSteps > 0) {
        (countedSteps.toFloat() / targetSteps.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier.size(216.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(216.dp)) {
            val strokePx = 14.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = colors.surfaceHigh,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (progressFraction > 0f) {
                drawArc(
                    color = colors.accent,
                    startAngle = -90f,
                    sweepAngle = 360f * progressFraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = stringResource(R.string.spot_ring_progress, countedSteps, targetSteps),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(RiseupSpacing.Space24),
        )
    }
}

@Composable
private fun SpotCadenceMeterCard(
    cadenceSpm: Int,
    minCadenceSpm: Int,
) {
    val colors = RiseupThemeTokens.colors
    val maxGauge = maxOf(minCadenceSpm * 1.5f, 180f)
    val fillFraction = (cadenceSpm.toFloat() / maxGauge).coerceIn(0f, 1f)
    val targetMarkerFraction = (minCadenceSpm.toFloat() / maxGauge).coerceIn(0f, 1f)
    val meetingCadence = cadenceSpm >= minCadenceSpm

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
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
        ) {
            Text(
                text = stringResource(R.string.spot_cadence_meter, cadenceSpm),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp),
            ) {
                val radiusPx = size.height / 2f
                drawRoundRect(
                    color = colors.surfaceHigh,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                )
                if (fillFraction > 0f) {
                    drawRoundRect(
                        color = if (meetingCadence) colors.accent else colors.textMuted,
                        topLeft = Offset.Zero,
                        size = Size(size.width * fillFraction, size.height),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                }
                val markerX = size.width * targetMarkerFraction
                drawLine(
                    color = colors.textPrimary,
                    start = Offset(markerX, 0f),
                    end = Offset(markerX, size.height),
                    strokeWidth = 3f,
                )
            }
            Text(
                text = stringResource(R.string.spot_min_cadence_label, minCadenceSpm),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun SpotHintCard(hint: SpotRunningHint) {
    val colors = RiseupThemeTokens.colors
    val isKeepRunning = hint == SpotRunningHint.KEEP_RUNNING
    val isRestarted = hint == SpotRunningHint.RESTARTED
    val containerColor = when {
        isKeepRunning -> colors.danger
        isRestarted -> colors.surfaceHigh
        else -> colors.surface
    }
    val textColor = if (isKeepRunning) colors.onAccent else colors.textPrimary
    val border = if (!isKeepRunning) BorderStroke(width = 1.dp, color = colors.outline) else null
    val textRes = when (hint) {
        SpotRunningHint.RUN_ON_SPOT -> R.string.spot_hint_run
        SpotRunningHint.KEEP_RUNNING -> R.string.spot_hint_keep_running
        SpotRunningHint.RESTARTED -> R.string.maths_restarted
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        shape = MaterialTheme.shapes.small,
        border = border,
    ) {
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(
                horizontal = RiseupSpacing.Space16,
                vertical = RiseupSpacing.Space12,
            ),
        )
    }
}

private fun vibrateSpotOnce(context: Context, durationMs: Long) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        manager.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    if (!vibrator.hasVibrator()) return
    runCatching {
        vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
