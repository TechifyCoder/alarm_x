package com.riseup.alarm.ui.setup

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.reliability.ReliabilityLabel
import com.riseup.alarm.ui.settings.localizedReliabilityLabel
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay

@Composable
internal fun SetupProgressBar(
    currentIndex: Int,
    totalSteps: Int,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val reduceMotion = RiseupThemeTokens.reduceMotion
    val targetFraction = if (totalSteps <= 0) 1f else {
        ((currentIndex + 1).coerceAtMost(totalSteps).toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
    }
    val fraction = if (reduceMotion) {
        targetFraction
    } else {
        val animated by animateFloatAsState(
            targetValue = targetFraction,
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            label = "setup_progress",
        )
        animated
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(colors.surfaceHigh),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(8.dp)
                .clip(CircleShape)
                .background(colors.accent),
        )
    }
}

/**
 * Mini Settings-style illustration showing a "Riseup" row whose switch toggles on.
 * Stays static in the target state when [RiseupThemeTokens.reduceMotion] is true.
 */
@Composable
internal fun ToggleHint(
    stepKey: String,
    isDone: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val reduceMotion = RiseupThemeTokens.reduceMotion
    var visuallyOn by remember(stepKey, isDone, reduceMotion) {
        mutableStateOf(isDone || reduceMotion)
    }

    LaunchedEffect(stepKey, isDone, reduceMotion) {
        if (reduceMotion || isDone) {
            visuallyOn = true
        } else {
            visuallyOn = false
            delay(350L)
            visuallyOn = true
        }
    }

    val thumbProgress = if (reduceMotion) {
        if (visuallyOn) 1f else 0f
    } else {
        val animated by animateFloatAsState(
            targetValue = if (visuallyOn) 1f else 0f,
            animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            label = "toggle_hint",
        )
        animated
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            val trackColor = if (thumbProgress > 0.5f) colors.accent else colors.outline
            val thumbColor = if (thumbProgress > 0.5f) colors.onAccent else colors.textPrimary
            Canvas(
                modifier = Modifier
                    .width(52.dp)
                    .height(28.dp),
            ) {
                val radius = size.height / 2f
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(radius, radius),
                )
                val paddingPx = 4.dp.toPx()
                val thumbRadius = radius - paddingPx
                val minX = radius
                val maxX = size.width - radius
                val cx = minX + (maxX - minX) * thumbProgress.coerceIn(0f, 1f)
                drawCircle(
                    color = thumbColor,
                    radius = thumbRadius,
                    center = Offset(cx, radius),
                )
            }
        }
    }
}

@Composable
internal fun SetupReadyRing(
    percent: Int,
    label: ReliabilityLabel,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val labelText = localizedReliabilityLabel(label)
    val arcColor = if (label == ReliabilityLabel.FRAGILE) colors.danger else colors.accent
    val fraction = (percent / 100f).coerceIn(0f, 1f)

    Box(
        modifier = modifier.size(180.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(180.dp)) {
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
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
            modifier = Modifier.padding(RiseupSpacing.Space16),
        ) {
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}
