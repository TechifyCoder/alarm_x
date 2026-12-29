package com.riseup.alarm.missions

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PHOTO_DEFAULT_LABEL
import com.riseup.alarm.diag.DevConfig
import com.riseup.alarm.engine.MissionActivityClock
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PHOTO_FAIL_VIBRATE_MS = 200L

@Composable
fun PhotoMissionRunner(
    config: MissionConfig.Photo,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val devConfig by AppContainer.devConfigStore.config.collectAsStateWithLifecycle(
        initialValue = DevConfig(),
    )

    val controller = remember(config) {
        PhotoMissionController(
            config = config,
            startProgressJson = startProgressJson,
            initialCorrMin = devConfig.photoCorrMin,
            onProgress = onProgress,
            onComplete = onComplete,
            touchClock = { now -> MissionActivityClock.touch(now) },
            onFailFeedback = { vibratePhotoOnce(context, PHOTO_FAIL_VIBRATE_MS) },
            onSuccessFeedback = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vibratePhotoOnce(context, 80L)
            },
        )
    }

    val uiState by controller.state.collectAsState()
    var captureTrigger by remember { mutableIntStateOf(0) }
    var loadedRefs by remember(config.photoId) { mutableStateOf<List<Bitmap>?>(null) }

    LaunchedEffect(devConfig.photoCorrMin) {
        controller.updateThreshold(devConfig.photoCorrMin)
    }

    LaunchedEffect(config.photoId) {
        val refs = withContext(Dispatchers.IO) {
            PhotoStorage.loadReferencePhotos(context.filesDir, config.photoId)
        }
        loadedRefs = refs
        if (refs.isEmpty()) {
            controller.onReferencesMissing()
        }
    }

    DisposableEffect(config.photoId) {
        onDispose {
            loadedRefs?.forEach { if (!it.isRecycled) it.recycle() }
            loadedRefs = null
        }
    }

    if (uiState.fallbackActive) {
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
                config = PHOTO_FALLBACK_MATHS_CONFIG,
                startProgressJson = uiState.fallbackMathsJson,
                onProgress = controller::onFallbackMathsProgress,
                onComplete = onComplete,
            )
        }
        return
    }

    val displayLabel = config.label.ifBlank { PHOTO_DEFAULT_LABEL }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.photo_mission_title, displayLabel),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f),
            color = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(
                width = 1.dp,
                color = if (uiState.failedMatch || uiState.rejectedDarkOrBlank) {
                    colors.danger
                } else {
                    colors.outline
                },
            ),
        ) {
            PhotoCameraCapture(
                enabled = !uiState.completed && !uiState.fallbackActive && !loadedRefs.isNullOrEmpty(),
                captureTrigger = captureTrigger,
                onFrameCaptured = { capturedBitmap ->
                    val refsSnapshot = loadedRefs.orEmpty()
                    val cfg = devConfig.clamped()
                    scope.launch {
                        try {
                            if (refsSnapshot.isEmpty()) {
                                controller.onReferencesMissing()
                            } else {
                                val result = withContext(Dispatchers.Default) {
                                    PhotoMatcher.match(
                                        captured = capturedBitmap,
                                        references = refsSnapshot,
                                        hammingMax = cfg.photoHammingMax,
                                        corrMin = cfg.photoCorrMin,
                                    )
                                }
                                controller.onMatchEvaluated(result)
                            }
                        } finally {
                            if (!capturedBitmap.isRecycled) {
                                capturedBitmap.recycle()
                            }
                        }
                    }
                },
                onCaptureFailed = controller::onCaptureFailed,
                onCameraOpenFailed = controller::onCameraOpenFailedAfterRetries,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (uiState.failedMatch || uiState.rejectedDarkOrBlank) {
                colors.surfaceHigh
            } else {
                colors.surface
            },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(
                width = 1.dp,
                color = if (uiState.failedMatch || uiState.rejectedDarkOrBlank) {
                    colors.danger
                } else {
                    colors.outline
                },
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    uiState.rejectedDarkOrBlank -> {
                        Text(
                            text = stringResource(R.string.photo_dark_or_blank),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.danger,
                            textAlign = TextAlign.Center,
                        )
                    }
                    uiState.failedMatch -> {
                        val scoreText = uiState.lastMatchPercent?.let { pct ->
                            stringResource(R.string.photo_score_match, pct) +
                                " · " +
                                stringResource(R.string.photo_score_needs, uiState.requiredPercent)
                        } ?: stringResource(R.string.photo_score_needs, uiState.requiredPercent)
                        Text(
                            text = scoreText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.danger,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.photo_mismatch_hint, displayLabel),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                    }
                    else -> {
                        val pct = uiState.lastMatchPercent
                        val text = if (pct != null) {
                            stringResource(R.string.photo_score_match, pct)
                        } else {
                            stringResource(R.string.photo_score_needs, uiState.requiredPercent)
                        }
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                if (!uiState.isEvaluating && !uiState.completed) {
                    controller.onTakePhotoPressed()
                    captureTrigger += 1
                }
            },
            enabled = !uiState.isEvaluating && !uiState.completed && !loadedRefs.isNullOrEmpty(),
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
                text = stringResource(
                    if (uiState.isEvaluating) R.string.photo_checking else R.string.photo_take_button,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private fun vibratePhotoOnce(context: Context, durationMs: Long) {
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
