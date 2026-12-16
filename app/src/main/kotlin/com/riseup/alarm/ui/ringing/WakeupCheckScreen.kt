package com.riseup.alarm.ui.ringing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.WAKEUP_CHECK_TIMEOUT_MS
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WakeupCheckScreen(
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back while answering the wake-up check.
    }

    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    val activeCheck by AppContainer.wakeupCheckCoordinator.activeCheck.collectAsStateWithLifecycle()
    val check = activeCheck ?: return

    var remainingFraction by remember(check.startedAtMillis) {
        mutableFloatStateOf(1f)
    }

    LaunchedEffect(check.startedAtMillis) {
        while (true) {
            val elapsed = (System.currentTimeMillis() - check.startedAtMillis).coerceAtLeast(0L)
            remainingFraction = (1f - (elapsed.toFloat() / WAKEUP_CHECK_TIMEOUT_MS.toFloat()))
                .coerceIn(0f, 1f)
            if (elapsed >= WAKEUP_CHECK_TIMEOUT_MS) {
                AppContainer.wakeupCheckCoordinator.onCheckTimeoutFired()
                break
            }
            delay(100L)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space24),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.wakeup_check_prompt, check.challenge.targetNumber),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surfaceHigh),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(remainingFraction)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.accent),
                )
            }
        }

        check.challenge.buttons.forEach { placement ->
            val maxX = (maxWidth - placement.widthDp.dp - 16.dp).coerceAtLeast(16.dp)
            val maxY = (maxHeight - placement.heightDp.dp - 16.dp).coerceAtLeast(148.dp)
            val clampedX = placement.xDp.dp.coerceIn(16.dp, maxX)
            val clampedY = placement.yDp.dp.coerceIn(148.dp, maxY)
            Surface(
                modifier = Modifier
                    .offset(x = clampedX, y = clampedY)
                    .size(width = placement.widthDp.dp, height = placement.heightDp.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        scope.launch {
                            AppContainer.wakeupCheckCoordinator.onAnswerTapped(placement.number)
                        }
                    },
                color = colors.surfaceHigh,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = placement.number.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}
