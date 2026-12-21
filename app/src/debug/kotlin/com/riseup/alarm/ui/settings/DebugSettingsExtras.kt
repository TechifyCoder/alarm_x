package com.riseup.alarm.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PreRingLockDebugOverride
import com.riseup.alarm.data.encodeMissions
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val MON_TO_SAT_MASK = 0b0111111
private const val SUNDAY_MASK = 0b1000000

@Composable
internal fun DebugDeveloperExtras() {
    val colors = RiseupThemeTokens.colors
    val ignoreLock by PreRingLockDebugOverride.ignoreLockFlow.collectAsStateWithLifecycle()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = RiseupSpacing.Space8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.developer_ignore_pre_ring_lock),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = RiseupSpacing.Space12),
        )
        Switch(
            checked = ignoreLock,
            onCheckedChange = { enabled -> PreRingLockDebugOverride.setIgnoreLock(enabled) },
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                checkedBorderColor = colors.accent,
                uncheckedThumbColor = colors.textMuted,
                uncheckedTrackColor = colors.surfaceHigh,
                uncheckedBorderColor = colors.outline,
            ),
        )
    }
}

@Composable
internal fun DebugSettingsExtras() {
    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    val weekdayLabel = stringResource(R.string.debug_seed_weekday_label)
    val sundayLabel = stringResource(R.string.debug_seed_sunday_label)

    Button(
        onClick = {
            scope.launch(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val mathsJson = encodeMissions(
                    listOf(MissionConfig.Maths(difficulty = MathsDifficulty.MEDIUM, count = 3)),
                )
                AppContainer.alarmRepository.insert(
                    Alarm(
                        hour = 5,
                        minute = 30,
                        repeatDaysMask = MON_TO_SAT_MASK,
                        label = weekdayLabel,
                        enabled = true,
                        missionsJson = mathsJson,
                        createdAt = now,
                    ),
                )
                AppContainer.alarmRepository.insert(
                    Alarm(
                        hour = 7,
                        minute = 0,
                        repeatDaysMask = SUNDAY_MASK,
                        label = sundayLabel,
                        enabled = true,
                        missionsJson = mathsJson,
                        createdAt = now + 1L,
                    ),
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = colors.onAccent,
        ),
    ) {
        Text(
            text = stringResource(R.string.debug_seed_alarms),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
