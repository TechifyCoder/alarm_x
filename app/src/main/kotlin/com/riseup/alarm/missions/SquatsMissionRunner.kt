package com.riseup.alarm.missions

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.riseup.alarm.sensors.SensorTypeKey
import com.riseup.alarm.sensors.formatTwoDecimals
import com.riseup.alarm.sensors.gyroMagnitude
import com.riseup.alarm.sensors.uprightTiltDegrees
import com.riseup.alarm.sensors.verticalLinearAcceleration
import com.riseup.alarm.ui.theme.RiseupRadii
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.abs
import kotlinx.coroutines.delay

@Composable
fun SquatsMissionRunner(
    config: MissionConfig.Squats,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors
    val gateway = remember(context) { AndroidSensorGateway(context) }
    val availability = remember(gateway) { gateway.availableSensors() }
    val hasMotionSensors = remember(availability) { hasSquatMotionSensors(availability) }

    if (!hasMotionSensors) {
        LaunchedEffect(config) {
            AppLog.log("E", "SquatsMission", ERROR_MISSION_FALLBACK)
        }
        val fallbackConfig = remember(config) {
            resolveMissionConfigOrFallback(config) {}
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.danger),
            ) {
                Text(
                    text = stringResource(R.string.squats_missing_sensor_error),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(RiseupSpacing.Space12),
                )
            }
            MathsMissionRunner(
                config = fallbackConfig,
                startProgressJson = startProgressJson,
                onProgress = onProgress,
                onComplete = onComplete,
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

    val controller = remember(config, devConfig) {
        SquatsMissionController(
            config = config,
            startProgressJson = startProgressJson,
            devConfig = devConfig,
            onProgress = onProgress,
            onComplete = onComplete,
            onVibrateRestart = { vibrateSquatsOnce(context, SQUATS_IDLE_VIBRATE_MS) },
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, gateway, controller) {
        var gravityX = 0f
        var gravityY = 0f
        var gravityZ = 0f
        var hasGravity = false
        var latestGyroMag = 0f
        var latestTiltDeg = 0f
        var sensorsRegistered = false

        fun registerSensors() {
            if (sensorsRegistered) return
            sensorsRegistered = true
            gateway.register(
                type = SensorTypeKey.GRAVITY,
                onSample = { sample ->
                    if (sample.values.size >= 3) {
                        gravityX = sample.values[0]
                        gravityY = sample.values[1]
                        gravityZ = sample.values[2]
                        hasGravity = true
                        latestTiltDeg = uprightTiltDegrees(gravityX, gravityY, gravityZ)
                    }
                },
                onAccuracy = {},
            )
            gateway.register(
                type = SensorTypeKey.GYROSCOPE,
                onSample = { sample ->
                    if (sample.values.size >= 3) {
                        latestGyroMag = gyroMagnitude(sample.values[0], sample.values[1], sample.values[2])
                    }
                },
                onAccuracy = {},
            )
            gateway.register(
                type = SensorTypeKey.LINEAR_ACCELERATION,
                onSample = { sample ->
                    if (hasGravity && sample.values.size >= 3) {
                        val aVertical = verticalLinearAcceleration(
                            ax = sample.values[0],
                            ay = sample.values[1],
                            az = sample.values[2],
                            gx = gravityX,
                            gy = gravityY,
                            gz = gravityZ,
                        )
                        controller.onSensorSample(
                            tMs = sample.timestampMillis,
                            aVertical = aVertical,
                            gyroMag = latestGyroMag,
                            tiltDeg = latestTiltDeg,
                        )
                    }
                },
                onAccuracy = {},
            )
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registerSensors()
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> registerSensors()
                Lifecycle.Event.ON_STOP -> {
                    if (sensorsRegistered) {
                        gateway.unregisterAll()
                        sensorsRegistered = false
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
            delay(1_000L)
            controller.checkIdle()
        }
    }

    val uiState by controller.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(
                R.string.squats_counter_progress,
                uiState.completedReps,
                uiState.targetReps,
            ),
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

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
                if (!uiState.calibrated) {
                    Text(
                        text = stringResource(R.string.squats_calibrate_prompt),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                }
                Text(
                    text = stringResource(R.string.squats_instruction),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (uiState.calibrated) colors.textPrimary else colors.textMuted,
                )
            }
        }

        SquatMotionBarCard(
            aVertical = uiState.currentVerticalAccel,
            threshold = uiState.activeThreshold,
            phase = uiState.squatPhase,
        )

        val hint = uiState.hint
        if (hint != null) {
            val isRestarted = hint == SquatsHint.RESTARTED
            val hintRes = when (hint) {
                SquatsHint.TOO_FAST -> R.string.squats_hint_too_fast
                SquatsHint.TOO_SLOW -> R.string.squats_hint_too_slow
                SquatsHint.SHAKING -> R.string.squats_hint_shaking
                SquatsHint.TILTED -> R.string.squats_hint_tilted
                SquatsHint.WEAK -> R.string.squats_hint_weak
                SquatsHint.RESTARTED -> R.string.maths_restarted
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (isRestarted) colors.surfaceHigh else colors.danger,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = stringResource(hintRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isRestarted) colors.textPrimary else colors.onAccent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space16,
                        vertical = RiseupSpacing.Space12,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SquatMotionBarCard(
    aVertical: Float,
    threshold: Float,
    phase: SquatPhase,
) {
    val colors = RiseupThemeTokens.colors
    val maxScale = maxOf(threshold * 2f, 4.0f)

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
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
            ) {
                Text(
                    text = stringResource(R.string.squats_motion_up),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
                Canvas(
                    modifier = Modifier
                        .width(48.dp)
                        .height(128.dp),
                ) {
                    val cornerPx = RiseupRadii.Small.toPx()
                    drawRoundRect(
                        color = colors.surfaceHigh,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                    )
                    val centerY = size.height / 2f
                    val halfHeight = size.height / 2f
                    val thresholdOffset = ((threshold / maxScale).coerceIn(0f, 1f)) * halfHeight

                    drawLine(
                        color = colors.outline,
                        start = Offset(0f, centerY),
                        end = Offset(size.width, centerY),
                        strokeWidth = 2f,
                    )
                    drawLine(
                        color = colors.textMuted,
                        start = Offset(size.width * 0.2f, centerY - thresholdOffset),
                        end = Offset(size.width * 0.8f, centerY - thresholdOffset),
                        strokeWidth = 2f,
                    )
                    drawLine(
                        color = colors.textMuted,
                        start = Offset(size.width * 0.2f, centerY + thresholdOffset),
                        end = Offset(size.width * 0.8f, centerY + thresholdOffset),
                        strokeWidth = 2f,
                    )

                    val fraction = (aVertical / maxScale).coerceIn(-1f, 1f)
                    val barHeight = abs(fraction) * halfHeight
                    if (barHeight > 1f) {
                        val barColor = if (abs(aVertical) >= threshold) colors.accent else colors.textMuted
                        val topY = if (fraction >= 0f) centerY - barHeight else centerY
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(size.width * 0.2f, topY),
                            size = Size(size.width * 0.6f, barHeight),
                            cornerRadius = CornerRadius(cornerPx * 0.5f, cornerPx * 0.5f),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.squats_motion_down),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                Text(
                    text = stringResource(R.string.sensor_lab_squat_state),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
                Text(
                    text = stringResource(phase.labelRes()),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(
                        R.string.squats_threshold_label,
                        formatTwoDecimals(threshold),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            }
        }
    }
}

private fun SquatPhase.labelRes(): Int = when (this) {
    SquatPhase.IDLE -> R.string.squat_phase_idle
    SquatPhase.DOWN_1 -> R.string.squat_phase_down_1
    SquatPhase.UP_2 -> R.string.squat_phase_up_2
    SquatPhase.DOWN_3 -> R.string.squat_phase_down_3
}

private fun vibrateSquatsOnce(context: Context, durationMs: Long) {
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
