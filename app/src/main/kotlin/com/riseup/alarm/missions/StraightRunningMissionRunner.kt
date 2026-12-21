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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.sensors.AndroidSensorGateway
import com.riseup.alarm.sensors.SensorHub
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private data class StraightMissionSettings(
    val devConfig: DevConfig,
    val heightCm: Int,
)

@Composable
fun StraightRunningMissionRunner(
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
    val hasRotationSensor = availability[SensorTypeKey.ROTATION_VECTOR] == true

    LaunchedEffect(stepSource) {
        if (stepSource != SpotStepSource.STEP_DETECTOR) {
            AppLog.log("E", "StraightRunning", ERROR_NO_STEP_SENSOR)
        }
        if (stepSource == SpotStepSource.NONE) {
            AppLog.log("E", "StraightRunning", SensorHub.ERROR_NO_STEP_OR_ACCEL)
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

    val loadedSettings by produceState<StraightMissionSettings?>(initialValue = null) {
        val devCfg = AppContainer.devConfigStore.current()
        val height = runCatching { AppContainer.settingsStore.settings.first().heightCm }
            .getOrDefault(SettingsStore.DEFAULT_HEIGHT_CM)
        value = StraightMissionSettings(devConfig = devCfg, heightCm = height)
    }
    val missionSettings = loadedSettings
    if (missionSettings == null) {
        Text(
            text = stringResource(R.string.sensor_lab_loading),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
        )
        return
    }

    val controller = remember(config, missionSettings, stepSource) {
        StraightRunningController(
            config = config,
            startProgressJson = startProgressJson,
            devConfig = missionSettings.devConfig,
            heightCm = missionSettings.heightCm,
            stepSource = stepSource,
            hasRotationSensor = hasRotationSensor,
            onProgress = onProgress,
            onComplete = onComplete,
            onVibrateRestart = { vibrateStraightOnce(context, STRAIGHT_IDLE_VIBRATE_MS) },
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
                        val count = if (sample.values.isNotEmpty() && sample.values[0] >= 1f) {
                            sample.values[0].toInt().coerceAtLeast(1)
                        } else {
                            1
                        }
                        repeat(count) {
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
            if (hasRotationSensor) {
                gateway.register(
                    type = SensorTypeKey.ROTATION_VECTOR,
                    onSample = { sample ->
                        if (sample.values.isNotEmpty()) {
                            val flat = sample.values[0]
                            val upright = if (sample.values.size >= 2) sample.values[1] else flat
                            controller.onRotationSample(flat, upright, sample.accuracy)
                        }
                    },
                    onAccuracy = { acc -> controller.onRotationAccuracyChanged(acc) },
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
        StraightDistanceRing(
            netDisplacementMeters = uiState.netDisplacementMeters,
            targetMeters = uiState.targetMeters,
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

        CompassAndStepsCard(
            headingDegrees = uiState.headingDegrees,
            acceptedSteps = uiState.acceptedSteps,
            cadenceSpm = uiState.cadenceSpm,
        )

        if (uiState.circlingWarning) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.danger,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = stringResource(R.string.straight_circling_warning),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onAccent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space16,
                        vertical = RiseupSpacing.Space12,
                    ),
                )
            }
        }

        if (uiState.showCompassCalibrationHint) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Text(
                    text = stringResource(R.string.straight_compass_calibrate),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space16,
                        vertical = RiseupSpacing.Space12,
                    ),
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (uiState.restarted) colors.surfaceHigh else colors.surface,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Text(
                text = stringResource(
                    if (uiState.restarted) R.string.maths_restarted else R.string.straight_hint_walk,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(
                    horizontal = RiseupSpacing.Space16,
                    vertical = RiseupSpacing.Space12,
                ),
            )
        }
    }
}

@Composable
private fun StraightDistanceRing(
    netDisplacementMeters: Float,
    targetMeters: Int,
) {
    val colors = RiseupThemeTokens.colors
    val displayMeters = netDisplacementMeters.roundToInt().coerceIn(0, targetMeters)
    val fraction = if (targetMeters > 0) {
        (netDisplacementMeters / targetMeters.toFloat()).coerceIn(0f, 1f)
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
            if (fraction > 0f) {
                drawArc(
                    color = colors.accent,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = stringResource(R.string.straight_ring_progress, displayMeters, targetMeters),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(RiseupSpacing.Space24),
        )
    }
}

@Composable
private fun CompassAndStepsCard(
    headingDegrees: Float,
    acceptedSteps: Int,
    cadenceSpm: Int,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space16),
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(modifier = Modifier.size(56.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension * 0.44f
                val strokeWidth = 2.dp.toPx()
                drawCircle(
                    color = colors.outline,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth),
                )
                val angleRad = headingDegrees * PI / 180.0
                val sinA = sin(angleRad).toFloat()
                val cosA = cos(angleRad).toFloat()
                val tip = Offset(center.x + radius * 0.72f * sinA, center.y - radius * 0.72f * cosA)
                val tail = Offset(center.x - radius * 0.45f * sinA, center.y + radius * 0.45f * cosA)
                drawLine(
                    color = colors.accent,
                    start = tail,
                    end = tip,
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = colors.accent,
                    radius = 4.dp.toPx(),
                    center = tip,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
            ) {
                Text(
                    text = stringResource(R.string.straight_steps_count, acceptedSteps),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.spot_cadence_meter, cadenceSpm),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
                Text(
                    text = stringResource(
                        R.string.straight_heading_degrees,
                        headingDegrees.roundToInt(),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            }
        }
    }
}

private fun vibrateStraightOnce(context: Context, durationMs: Long) {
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
