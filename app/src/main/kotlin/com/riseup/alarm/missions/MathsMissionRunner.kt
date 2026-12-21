package com.riseup.alarm.missions

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun MathsMissionRunner(
    config: MissionConfig.Maths,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors
    val reduceMotion = RiseupThemeTokens.reduceMotion

    val controller = remember(config) {
        MathsMissionController(
            config = config,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
            onVibrateRestart = { vibrateOnce(context, MATHS_IDLE_VIBRATE_MS) },
        )
    }

    val uiState by controller.state.collectAsState()
    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(uiState.shakeCount, reduceMotion) {
        if (reduceMotion) {
            shakeOffset.snapTo(0f)
        } else if (uiState.shakeCount > 0) {
            listOf(-18f, 18f, -12f, 12f, -6f, 6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(durationMillis = 40))
            }
        }
    }

    LaunchedEffect(uiState.submitDisabled) {
        if (uiState.submitDisabled) {
            delay(MATHS_SUBMIT_DEBOUNCE_MS)
            controller.onSubmitCooldownElapsed()
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            delay(1_000L)
            controller.checkIdle()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = uiState.problem.expression,
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = uiState.answerInput.ifEmpty { stringResource(R.string.maths_answer_placeholder) },
                    style = MaterialTheme.typography.titleLarge,
                    color = if (uiState.answerInput.isEmpty()) colors.textMuted else colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (uiState.feedback != null) {
            val isWrong = uiState.feedback == MathsFeedback.WRONG
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (isWrong) colors.danger else colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = stringResource(
                        if (isWrong) R.string.maths_wrong_answer else R.string.maths_restarted,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isWrong) colors.onAccent else colors.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space12,
                        vertical = RiseupSpacing.Space8,
                    ),
                )
            }
        }

        Text(
            text = stringResource(
                R.string.maths_solved_progress,
                uiState.solved,
                uiState.targetCount,
            ),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
        ) {
            val digitRows = listOf(
                listOf('1', '2', '3'),
                listOf('4', '5', '6'),
                listOf('7', '8', '9'),
            )
            digitRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    row.forEach { digit ->
                        KeypadKey(
                            text = digit.toString(),
                            onClick = { controller.onDigit(digit) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                KeypadKey(
                    text = stringResource(R.string.keypad_delete),
                    onClick = { controller.onDelete() },
                    modifier = Modifier.weight(1f),
                )
                KeypadKey(
                    text = "0",
                    onClick = { controller.onDigit('0') },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { controller.onSubmit() },
                    enabled = !uiState.submitDisabled && !uiState.completed,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.keypad_submit),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeypadKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 56.dp),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(
                    horizontal = RiseupSpacing.Space4,
                    vertical = RiseupSpacing.Space8,
                ),
            )
        }
    }
}

private fun vibrateOnce(context: Context, durationMs: Long) {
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
