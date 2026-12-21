package com.riseup.alarm.ui.ringing

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.formatSnoozeCountdownMmSs
import com.riseup.alarm.engine.formatSnoozeWakeTime
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SnoozedScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val wakeTimeText = remember(session.snoozeUntil, is24Hour) {
        if (session.snoozeUntil > 0L) {
            formatSnoozeWakeTime(session.snoozeUntil, ZoneId.systemDefault(), is24Hour)
        } else {
            ""
        }
    }
    var remainingMs by remember(session.snoozeUntil) {
        mutableLongStateOf((session.snoozeUntil - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    var waking by remember { mutableStateOf(false) }

    LaunchedEffect(session.snoozeUntil) {
        while (session.snoozeUntil > 0L) {
            val remaining = (session.snoozeUntil - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = remaining
            if (remaining <= 0L) {
                AppContainer.snoozeCoordinator.endSnoozeIfDue()
                break
            }
            delay(500L)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.snoozed_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = formatSnoozeCountdownMmSs(remainingMs),
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (wakeTimeText.isNotEmpty()) {
            Text(
                text = stringResource(R.string.snoozed_until, wakeTimeText),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
        Button(
            onClick = {
                if (!waking) {
                    waking = true
                    scope.launch {
                        AppContainer.snoozeCoordinator.wakeNow()
                        waking = false
                    }
                }
            },
            enabled = !waking,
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
                text = stringResource(R.string.snoozed_wake_now),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
