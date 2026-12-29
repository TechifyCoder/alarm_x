package com.riseup.alarm.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.util.Locale
import kotlin.math.roundToInt

private data class DevConfigSliderSpec(
    @param:StringRes val labelRes: Int,
    val min: Float,
    val max: Float,
    val steps: Int = 0,
    val currentValue: (DevConfig) -> Float,
    val formatValue: (DevConfig) -> String,
    val applyValue: (DevConfig, Float) -> DevConfig,
)

private val DEV_CONFIG_SLIDERS = listOf(
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_step_min_interval_ms,
        min = DevConfig.STEP_MIN_INTERVAL_MIN.toFloat(),
        max = DevConfig.STEP_MIN_INTERVAL_MAX.toFloat(),
        currentValue = { it.stepMinIntervalMs.toFloat() },
        formatValue = { "${it.stepMinIntervalMs} ms" },
        applyValue = { cfg, v -> cfg.copy(stepMinIntervalMs = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_step_max_interval_ms,
        min = DevConfig.STEP_MAX_INTERVAL_MIN.toFloat(),
        max = DevConfig.STEP_MAX_INTERVAL_MAX.toFloat(),
        currentValue = { it.stepMaxIntervalMs.toFloat() },
        formatValue = { "${it.stepMaxIntervalMs} ms" },
        applyValue = { cfg, v -> cfg.copy(stepMaxIntervalMs = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_step_gyro_max,
        min = DevConfig.STEP_GYRO_MAX_MIN,
        max = DevConfig.STEP_GYRO_MAX_MAX,
        currentValue = { it.stepGyroMax },
        formatValue = { formatFloat(it.stepGyroMax, 1) },
        applyValue = { cfg, v -> cfg.copy(stepGyroMax = roundFloat(v, 10)) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_step_accel_min,
        min = DevConfig.STEP_ACCEL_MIN_MIN,
        max = DevConfig.STEP_ACCEL_MIN_MAX,
        currentValue = { it.stepAccelMin },
        formatValue = { formatFloat(it.stepAccelMin, 1) },
        applyValue = { cfg, v -> cfg.copy(stepAccelMin = roundFloat(v, 10)) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_spot_min_cadence_spm,
        min = DevConfig.SPOT_MIN_CADENCE_MIN.toFloat(),
        max = DevConfig.SPOT_MIN_CADENCE_MAX.toFloat(),
        currentValue = { it.spotMinCadenceSpm.toFloat() },
        formatValue = { "${it.spotMinCadenceSpm} spm" },
        applyValue = { cfg, v -> cfg.copy(spotMinCadenceSpm = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_spot_window_ms,
        min = DevConfig.SPOT_WINDOW_MIN.toFloat(),
        max = DevConfig.SPOT_WINDOW_MAX.toFloat(),
        currentValue = { it.spotWindowMs.toFloat() },
        formatValue = { "${it.spotWindowMs} ms" },
        applyValue = { cfg, v -> cfg.copy(spotWindowMs = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_squat_min_cycle_ms,
        min = DevConfig.SQUAT_MIN_CYCLE_MIN.toFloat(),
        max = DevConfig.SQUAT_MIN_CYCLE_MAX.toFloat(),
        currentValue = { it.squatMinCycleMs.toFloat() },
        formatValue = { "${it.squatMinCycleMs} ms" },
        applyValue = { cfg, v -> cfg.copy(squatMinCycleMs = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_squat_max_cycle_ms,
        min = DevConfig.SQUAT_MAX_CYCLE_MIN.toFloat(),
        max = DevConfig.SQUAT_MAX_CYCLE_MAX.toFloat(),
        currentValue = { it.squatMaxCycleMs.toFloat() },
        formatValue = { "${it.squatMaxCycleMs} ms" },
        applyValue = { cfg, v -> cfg.copy(squatMaxCycleMs = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_squat_min_peak,
        min = DevConfig.SQUAT_MIN_PEAK_MIN,
        max = DevConfig.SQUAT_MIN_PEAK_MAX,
        currentValue = { it.squatMinPeak },
        formatValue = { formatFloat(it.squatMinPeak, 1) },
        applyValue = { cfg, v -> cfg.copy(squatMinPeak = roundFloat(v, 10)) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_squat_gyro_max,
        min = DevConfig.SQUAT_GYRO_MAX_MIN,
        max = DevConfig.SQUAT_GYRO_MAX_MAX,
        currentValue = { it.squatGyroMax },
        formatValue = { formatFloat(it.squatGyroMax, 1) },
        applyValue = { cfg, v -> cfg.copy(squatGyroMax = roundFloat(v, 10)) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_squat_tilt_max_deg,
        min = DevConfig.SQUAT_TILT_MAX_MIN.toFloat(),
        max = DevConfig.SQUAT_TILT_MAX_MAX.toFloat(),
        currentValue = { it.squatTiltMaxDeg.toFloat() },
        formatValue = { "${it.squatTiltMaxDeg} deg" },
        applyValue = { cfg, v -> cfg.copy(squatTiltMaxDeg = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_stride_factor,
        min = DevConfig.STRIDE_FACTOR_MIN,
        max = DevConfig.STRIDE_FACTOR_MAX,
        currentValue = { it.strideFactor },
        formatValue = { formatFloat(it.strideFactor, 2) },
        applyValue = { cfg, v -> cfg.copy(strideFactor = roundFloat(v, 100)) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_heading_smooth_steps,
        min = DevConfig.HEADING_SMOOTH_STEPS_MIN.toFloat(),
        max = DevConfig.HEADING_SMOOTH_STEPS_MAX.toFloat(),
        steps = DevConfig.HEADING_SMOOTH_STEPS_MAX - DevConfig.HEADING_SMOOTH_STEPS_MIN - 1,
        currentValue = { it.headingSmoothSteps.toFloat() },
        formatValue = { it.headingSmoothSteps.toString() },
        applyValue = { cfg, v -> cfg.copy(headingSmoothSteps = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_photo_hamming_max,
        min = DevConfig.PHOTO_HAMMING_MAX_MIN.toFloat(),
        max = DevConfig.PHOTO_HAMMING_MAX_MAX.toFloat(),
        steps = DevConfig.PHOTO_HAMMING_MAX_MAX - DevConfig.PHOTO_HAMMING_MAX_MIN - 1,
        currentValue = { it.photoHammingMax.toFloat() },
        formatValue = { it.photoHammingMax.toString() },
        applyValue = { cfg, v -> cfg.copy(photoHammingMax = v.roundToInt()) },
    ),
    DevConfigSliderSpec(
        labelRes = R.string.devcfg_photo_corr_min,
        min = DevConfig.PHOTO_CORR_MIN_MIN,
        max = DevConfig.PHOTO_CORR_MIN_MAX,
        currentValue = { it.photoCorrMin },
        formatValue = { formatFloat(it.photoCorrMin, 2) },
        applyValue = { cfg, v -> cfg.copy(photoCorrMin = roundFloat(v, 100)) },
    ),
)

private fun roundFloat(value: Float, scale: Int): Float = (value * scale).roundToInt() / scale.toFloat()

private fun formatFloat(value: Float, decimals: Int): String =
    String.format(Locale.US, "%.${decimals}f", value)

@Composable
fun DevConfigCard(
    config: DevConfig?,
    onChange: (DevConfig) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                text = stringResource(R.string.sensor_lab_dev_config_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            if (config == null) {
                Text(
                    text = stringResource(R.string.sensor_lab_loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            } else {
                DEV_CONFIG_SLIDERS.forEach { spec ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(spec.labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = spec.formatValue(config),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textMuted,
                            )
                        }
                        Slider(
                            value = spec.currentValue(config).coerceIn(spec.min, spec.max),
                            onValueChange = { raw ->
                                onChange(spec.applyValue(config, raw).clamped())
                            },
                            valueRange = spec.min..spec.max,
                            steps = spec.steps,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                                inactiveTrackColor = colors.outline,
                                activeTickColor = colors.onAccent,
                                inactiveTickColor = colors.textMuted,
                            ),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.sensor_lab_reset_defaults),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}

@Composable
fun PhotoThresholdsCard(
    config: DevConfig?,
    onChange: (DevConfig) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val photoSpecs = DEV_CONFIG_SLIDERS.takeLast(2)
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                text = stringResource(R.string.photo_lab_thresholds_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            if (config == null) {
                Text(
                    text = stringResource(R.string.sensor_lab_loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            } else {
                photoSpecs.forEach { spec ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(spec.labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = spec.formatValue(config),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textMuted,
                            )
                        }
                        Slider(
                            value = spec.currentValue(config).coerceIn(spec.min, spec.max),
                            onValueChange = { raw ->
                                onChange(spec.applyValue(config, raw).clamped())
                            },
                            valueRange = spec.min..spec.max,
                            steps = spec.steps,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                                inactiveTrackColor = colors.outline,
                                activeTickColor = colors.onAccent,
                                inactiveTickColor = colors.textMuted,
                            ),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.sensor_lab_reset_defaults),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}
