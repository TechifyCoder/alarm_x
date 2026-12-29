package com.riseup.alarm.missions

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.QR_DEFAULT_LABEL
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay

@Composable
fun QrMissionRunner(
    config: MissionConfig.Qr,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
    tryMode: Boolean = false,
    onTryCameraUnavailable: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors
    val haptic = LocalHapticFeedback.current

    val controller = remember(config, tryMode) {
        QrMissionController(
            config = config,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
            touchClock = if (tryMode) {
                {}
            } else {
                { now -> com.riseup.alarm.engine.MissionActivityClock.touch(now) }
            },
            onWrongFeedback = { vibrateQrOnce(context, QR_WRONG_VIBRATE_MS) },
            onSuccessFeedback = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vibrateQrOnce(context, 80L)
            },
        )
    }

    val uiState by controller.state.collectAsState()
    var torchEnabled by rememberSaveable { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.wrongCodeVisible, uiState.wrongFeedbackExpiresAt) {
        while (uiState.wrongCodeVisible) {
            controller.onTick()
            delay(100L)
        }
    }

    if (uiState.fallbackActive && !tryMode) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.danger),
            ) {
                Text(
                    text = stringResource(R.string.tl_start_camera_not_working),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(RiseupSpacing.Space12),
                )
            }
            MathsMissionRunner(
                config = QR_FALLBACK_MATHS_CONFIG,
                startProgressJson = uiState.fallbackMathsJson,
                onProgress = controller::onFallbackMathsProgress,
                onComplete = onComplete,
            )
        }
        return
    }

    val displayLabel = config.label.ifBlank { QR_DEFAULT_LABEL }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.qr_scan_title, displayLabel),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
            color = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(
                width = 1.dp,
                color = if (uiState.wrongCodeVisible) colors.danger else colors.outline,
            ),
        ) {
            QrCameraScanner(
                enabled = !uiState.completed && !uiState.fallbackActive,
                torchEnabled = torchEnabled && hasFlashUnit,
                onTorchAvailableChanged = { available ->
                    hasFlashUnit = available
                    if (!available) torchEnabled = false
                },
                onCodeDecoded = controller::onDecodedText,
                onCameraOpenFailed = {
                    if (tryMode) {
                        onTryCameraUnavailable()
                    } else {
                        controller.onCameraOpenFailedAfterRetries()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (shouldShowQrTorchControl(hasFlashUnit)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.qr_torch_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    Switch(
                        checked = torchEnabled,
                        onCheckedChange = { torchEnabled = it },
                        modifier = Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 56.dp),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onAccent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceHigh,
                            uncheckedBorderColor = colors.outline,
                        ),
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (uiState.wrongCodeVisible) colors.surfaceHigh else colors.surface,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(
                width = 1.dp,
                color = if (uiState.wrongCodeVisible) colors.danger else colors.outline,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (uiState.wrongCodeVisible) R.string.qr_wrong_code else R.string.qr_looking_status,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (uiState.wrongCodeVisible) colors.danger else colors.textMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun vibrateQrOnce(context: Context, durationMs: Long) {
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
