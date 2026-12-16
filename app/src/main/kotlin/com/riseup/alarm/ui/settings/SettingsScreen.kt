package com.riseup.alarm.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.ui.icons.ChevronRightOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

private const val DEVELOPER_TAP_THRESHOLD = 7

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenDiagnostics: () -> Unit = {},
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    var versionTapCount by rememberSaveable { mutableIntStateOf(0) }
    var developerUnlocked by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
    ) {
        Text(
            text = stringResource(R.string.title_settings),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable {
                        if (!developerUnlocked) {
                            versionTapCount += 1
                            if (versionTapCount >= DEVELOPER_TAP_THRESHOLD) {
                                developerUnlocked = true
                            }
                        }
                    }
                    .padding(RiseupSpacing.Space16),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_version_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = versionName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            }
        }
        if (developerUnlocked) {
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
                    Text(
                        text = stringResource(R.string.section_developer),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    val testScheduledMessage = stringResource(R.string.developer_test_alarm_scheduled)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onOpenDiagnostics)
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.title_diagnostics),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        ChevronRightOutlineIcon(tint = colors.textMuted)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                AppContainer.realAlarmScheduler.scheduleTestAlarmIn10Seconds()
                                Toast.makeText(context, testScheduledMessage, Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_fire_test_alarm),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        ChevronRightOutlineIcon(tint = colors.textMuted)
                    }
                }
            }
        }
        DebugSettingsExtras()
    }
}
