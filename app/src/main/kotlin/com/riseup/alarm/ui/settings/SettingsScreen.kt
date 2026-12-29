package com.riseup.alarm.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.widget.Toast
import com.riseup.alarm.AppConfig
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.UserSettings
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.engine.AlarmAudioPlayer
import com.riseup.alarm.engine.AlarmRingingService
import com.riseup.alarm.engine.AlarmWatchdogRunner
import com.riseup.alarm.engine.AlarmWatchdogScheduler
import com.riseup.alarm.engine.INACTIVITY_LIMIT_MAX
import com.riseup.alarm.engine.INACTIVITY_LIMIT_MIN
import com.riseup.alarm.engine.MonitorPrefs
import com.riseup.alarm.engine.PrepDebugOverrides
import com.riseup.alarm.engine.RingingDebugOverrides
import com.riseup.alarm.engine.WakeWaitDebugOverrides
import com.riseup.alarm.engine.isTimelapseSessionActive
import com.riseup.alarm.engine.SCREEN_OFF_LIMIT_MAX
import com.riseup.alarm.engine.SCREEN_OFF_LIMIT_MIN
import com.riseup.alarm.engine.STUDY_SESSION_LENGTH_OPTIONS
import com.riseup.alarm.engine.TEST_ALARM_ID
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.session.SessionReduction
import com.riseup.alarm.shield.SHIELD_TEST_MODE_MS
import com.riseup.alarm.ui.icons.ChevronRightOutlineIcon
import com.riseup.alarm.ui.icons.MinusOutlineIcon
import com.riseup.alarm.ui.icons.PlusOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DEVELOPER_TAP_THRESHOLD = 7

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenDiagnostics: () -> Unit = {},
    onOpenSensorLab: () -> Unit = {},
    onOpenPhotoLab: () -> Unit = {},
    onOpenReliability: () -> Unit = {},
    onOpenTimelapseTest: () -> Unit = {},
    onOpenTimelapseEmergencyExit: () -> Unit = {},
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
    val userSettings by AppContainer.settingsStore.settings.collectAsStateWithLifecycle(
        initialValue = UserSettings(),
    )
    val monitorPrefs by AppContainer.monitorStateStore.prefs.collectAsStateWithLifecycle(
        initialValue = MonitorPrefs(),
    )
    val session by AppContainer.sessionRepository.session.collectAsStateWithLifecycle()
    val timelapseExitVisible = isTimelapseSessionActive(session)
    val heightScope = rememberCoroutineScope()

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
        if (timelapseExitVisible) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(width = 1.dp, color = colors.danger),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(onClick = onOpenTimelapseEmergencyExit)
                        .padding(RiseupSpacing.Space16),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.emergency_exit_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    ChevronRightOutlineIcon(tint = colors.danger)
                }
            }
        }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_height_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.settings_height_value, userSettings.heightCm),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                    )
                }
                Slider(
                    value = userSettings.heightCm.toFloat(),
                    onValueChange = { raw ->
                        val nextHeight = raw.roundToInt().coerceIn(
                            SettingsStore.MIN_HEIGHT_CM,
                            SettingsStore.MAX_HEIGHT_CM,
                        )
                        heightScope.launch { AppContainer.settingsStore.setHeightCm(nextHeight) }
                    },
                    valueRange = SettingsStore.MIN_HEIGHT_CM.toFloat()..SettingsStore.MAX_HEIGHT_CM.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent,
                        inactiveTrackColor = colors.outline,
                    ),
                )
            }
        }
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
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_shield_during_alarms),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = RiseupSpacing.Space12),
                )
                Switch(
                    checked = userSettings.shieldDuringAlarms,
                    onCheckedChange = { enabled ->
                        AppContainer.shieldCoordinator.setShieldSettingEnabled(
                            enabled = enabled,
                            fromUserAction = true,
                        )
                        heightScope.launch {
                            AppContainer.settingsStore.setShieldDuringAlarms(enabled)
                        }
                    },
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
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_reduce_motion_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = RiseupSpacing.Space12),
                )
                Switch(
                    checked = userSettings.reduceMotion,
                    onCheckedChange = { enabled ->
                        heightScope.launch {
                            AppContainer.settingsStore.setReduceMotion(enabled)
                        }
                    },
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
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_emergency_passes_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = RiseupSpacing.Space12),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                ) {
                    val passes = userSettings.emergencyPassesPerMonth
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.settingsStore.setEmergencyPassesPerMonth(passes - 1)
                            }
                        },
                        enabled = passes > SettingsStore.MIN_EMERGENCY_PASSES,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        MinusOutlineIcon(
                            tint = if (passes > SettingsStore.MIN_EMERGENCY_PASSES) {
                                colors.textPrimary
                            } else {
                                colors.textMuted
                            },
                        )
                    }
                    Text(
                        text = passes.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.settingsStore.setEmergencyPassesPerMonth(passes + 1)
                            }
                        },
                        enabled = passes < SettingsStore.MAX_EMERGENCY_PASSES,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        PlusOutlineIcon(
                            tint = if (passes < SettingsStore.MAX_EMERGENCY_PASSES) {
                                colors.textPrimary
                            } else {
                                colors.textMuted
                            },
                        )
                    }
                }
            }
        }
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
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_screen_off_limit_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = RiseupSpacing.Space12),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                ) {
                    val limit = monitorPrefs.screenOffLimitMin
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.monitorStateStore.setScreenOffLimitMin(limit - 1)
                            }
                        },
                        enabled = limit > SCREEN_OFF_LIMIT_MIN,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        MinusOutlineIcon(
                            tint = if (limit > SCREEN_OFF_LIMIT_MIN) colors.textPrimary else colors.textMuted,
                        )
                    }
                    Text(
                        text = limit.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.monitorStateStore.setScreenOffLimitMin(limit + 1)
                            }
                        },
                        enabled = limit < SCREEN_OFF_LIMIT_MAX,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        PlusOutlineIcon(
                            tint = if (limit < SCREEN_OFF_LIMIT_MAX) colors.textPrimary else colors.textMuted,
                        )
                    }
                }
            }
        }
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
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_inactivity_check_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = RiseupSpacing.Space12),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                ) {
                    val inactivityLimit = monitorPrefs.inactivityLimitMin
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.monitorStateStore.setInactivityLimitMin(inactivityLimit - 1)
                            }
                        },
                        enabled = inactivityLimit > INACTIVITY_LIMIT_MIN,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        MinusOutlineIcon(
                            tint = if (inactivityLimit > INACTIVITY_LIMIT_MIN) colors.textPrimary else colors.textMuted,
                        )
                    }
                    Text(
                        text = inactivityLimit.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    IconButton(
                        onClick = {
                            heightScope.launch {
                                AppContainer.monitorStateStore.setInactivityLimitMin(inactivityLimit + 1)
                            }
                        },
                        enabled = inactivityLimit < INACTIVITY_LIMIT_MAX,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        PlusOutlineIcon(
                            tint = if (inactivityLimit < INACTIVITY_LIMIT_MAX) colors.textPrimary else colors.textMuted,
                        )
                    }
                }
            }
        }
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
                    text = stringResource(R.string.settings_study_session_length_label),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    STUDY_SESSION_LENGTH_OPTIONS.forEach { optionMin ->
                        val selected = monitorPrefs.studySessionLengthMin == optionMin
                        Surface(
                            modifier = Modifier
                                .sizeIn(minWidth = 56.dp, minHeight = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable {
                                    heightScope.launch {
                                        AppContainer.monitorStateStore.setStudySessionLengthMin(optionMin)
                                    }
                                },
                            color = if (selected) colors.accent else colors.surfaceHigh,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) colors.accent else colors.outline,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_minutes_value, optionMin),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) colors.onAccent else colors.textPrimary,
                                modifier = Modifier.padding(
                                    horizontal = RiseupSpacing.Space12,
                                    vertical = RiseupSpacing.Space12,
                                ),
                            )
                        }
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space12),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_timelapse_interval_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = RiseupSpacing.Space12),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        val interval = userSettings.timelapseIntervalSec
                        IconButton(
                            onClick = {
                                heightScope.launch {
                                    AppContainer.settingsStore.setTimelapseIntervalSec(interval - 1)
                                }
                            },
                            enabled = interval > SettingsStore.MIN_TIMELAPSE_INTERVAL_SEC,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            MinusOutlineIcon(
                                tint = if (interval > SettingsStore.MIN_TIMELAPSE_INTERVAL_SEC) {
                                    colors.textPrimary
                                } else {
                                    colors.textMuted
                                },
                            )
                        }
                        Text(
                            text = interval.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                        IconButton(
                            onClick = {
                                heightScope.launch {
                                    AppContainer.settingsStore.setTimelapseIntervalSec(interval + 1)
                                }
                            },
                            enabled = interval < SettingsStore.MAX_TIMELAPSE_INTERVAL_SEC,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            PlusOutlineIcon(
                                tint = if (interval < SettingsStore.MAX_TIMELAPSE_INTERVAL_SEC) {
                                    colors.textPrimary
                                } else {
                                    colors.textMuted
                                },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_timelapse_frame_size_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = RiseupSpacing.Space12),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8)) {
                        listOf(
                            SettingsStore.FRAME_SIZE_640,
                            SettingsStore.FRAME_SIZE_960,
                        ).forEach { sizeOption ->
                            val selected = userSettings.timelapseFrameSize == sizeOption
                            Surface(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable {
                                        heightScope.launch {
                                            AppContainer.settingsStore.setTimelapseFrameSize(sizeOption)
                                        }
                                    },
                                color = if (selected) colors.accent else colors.surfaceHigh,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) colors.accent else colors.outline,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = RiseupSpacing.Space12),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = sizeOption.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onAccent else colors.textPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_keep_original_frames_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = RiseupSpacing.Space12),
                    )
                    Switch(
                        checked = userSettings.keepOriginalFrames,
                        onCheckedChange = { enabled ->
                            heightScope.launch {
                                AppContainer.settingsStore.setKeepOriginalFrames(enabled)
                            }
                        },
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_tl_start_window_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = RiseupSpacing.Space12),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                    ) {
                        val startWindowSec = userSettings.tlStartWindowSec
                        IconButton(
                            onClick = {
                                heightScope.launch {
                                    AppContainer.settingsStore.setTlStartWindowSec(startWindowSec - 30)
                                }
                            },
                            enabled = startWindowSec > SettingsStore.MIN_TL_START_WINDOW_SEC,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            MinusOutlineIcon(
                                tint = if (startWindowSec > SettingsStore.MIN_TL_START_WINDOW_SEC) {
                                    colors.textPrimary
                                } else {
                                    colors.textMuted
                                },
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_tl_start_window_value, startWindowSec),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        IconButton(
                            onClick = {
                                heightScope.launch {
                                    AppContainer.settingsStore.setTlStartWindowSec(startWindowSec + 30)
                                }
                            },
                            enabled = startWindowSec < SettingsStore.MAX_TL_START_WINDOW_SEC,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            PlusOutlineIcon(
                                tint = if (startWindowSec < SettingsStore.MAX_TL_START_WINDOW_SEC) {
                                    colors.textPrimary
                                } else {
                                    colors.textMuted
                                },
                            )
                        }
                    }
                }
            }
        }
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
                    .clickable(onClick = onOpenReliability)
                    .padding(RiseupSpacing.Space16),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.title_reliability),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                ChevronRightOutlineIcon(tint = colors.textMuted)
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
                    val scope = rememberCoroutineScope()
                    var previewRunning by remember { mutableStateOf(false) }
                    val testScheduledMessage = stringResource(R.string.developer_test_alarm_scheduled)
                    val testNowMessage = stringResource(R.string.developer_test_now_started)
                    val extraLoud10sMessage = stringResource(R.string.developer_extra_loud_10s_done)
                    val previewAudioMessage = stringResource(R.string.developer_preview_audio_started)
                    val forceFinishMessage = stringResource(R.string.developer_force_finish_done)
                    val cancelledPendingMessage = stringResource(R.string.developer_cancelled_pending_done)
                    val watchdogRunMessage = stringResource(R.string.developer_watchdog_done)
                    val shieldTestModeActive by AppContainer.shieldCoordinator.testModeActive.collectAsStateWithLifecycle()
                    val shieldTestStartedMessage = stringResource(R.string.developer_shield_test_started)
                    val shieldTestStoppedMessage = stringResource(R.string.developer_shield_test_stopped)
                    LaunchedEffect(shieldTestModeActive) {
                        if (shieldTestModeActive) {
                            delay(SHIELD_TEST_MODE_MS + 50L)
                            AppContainer.shieldCoordinator.refreshTestModeState()
                        }
                    }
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
                            .clickable(onClick = onOpenSensorLab)
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.title_sensor_lab),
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
                            .clickable(onClick = onOpenPhotoLab)
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.title_photo_lab),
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                val appCtx = context.applicationContext
                                scope.launch {
                                    val now = System.currentTimeMillis()
                                    val res = AppContainer.sessionRepository.apply(
                                        SessionEvent.Fire(alarmId = TEST_ALARM_ID, now = now),
                                    )
                                    if (res is SessionReduction.Ok) {
                                        AlarmRingingService.start(appCtx, TEST_ALARM_ID)
                                    }
                                }
                                Toast.makeText(context, testNowMessage, Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_fire_test_now_full),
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
                                RingingDebugOverrides.setNextExtraLoudSeconds(10)
                                Toast.makeText(context, extraLoud10sMessage, Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_extra_loud_10s_override),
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
                                if (previewRunning) return@clickable
                                previewRunning = true
                                val appCtx = context.applicationContext
                                Toast.makeText(context, previewAudioMessage, Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    val player = AlarmAudioPlayer(appCtx)
                                    val sample = Alarm(
                                        id = TEST_ALARM_ID,
                                        hour = 0,
                                        minute = 0,
                                        missionsJson = "[]",
                                        rampVolume = true,
                                        vibrate = true,
                                        createdAt = 0L,
                                    )
                                    try {
                                        withContext(Dispatchers.IO) { player.start(sample) }
                                        delay(10_000L)
                                    } finally {
                                        withContext(Dispatchers.IO) { player.stop() }
                                        previewRunning = false
                                    }
                                }
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_play_sound_10s),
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
                                AppLog.log("E", "Developer", "E_DEV_FORCE_FINISH")
                                Toast.makeText(context, forceFinishMessage, Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    val result = AppContainer.sessionRepository.apply(
                                        SessionEvent.EmergencyExit(beyondLimit = false),
                                    )
                                    if (result is SessionReduction.Rejected) {
                                        AppContainer.sessionRepository.apply(SessionEvent.Clear)
                                    }
                                }
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_force_finish_session),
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
                                scope.launch {
                                    AppContainer.realAlarmScheduler.cancelAllPendingAlarmsAndAwait()
                                    Toast.makeText(context, cancelledPendingMessage, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_cancel_all_pending),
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
                                val appCtx = context.applicationContext
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        AlarmWatchdogRunner.runOnce(appCtx)
                                    }
                                    AlarmWatchdogScheduler.enqueueOneTime(appCtx)
                                    Toast.makeText(context, watchdogRunMessage, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_run_watchdog_now),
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
                                if (shieldTestModeActive) {
                                    AppContainer.shieldCoordinator.disableTestMode()
                                    Toast.makeText(context, shieldTestStoppedMessage, Toast.LENGTH_SHORT).show()
                                } else {
                                    AppContainer.shieldCoordinator.enableTestMode()
                                    Toast.makeText(context, shieldTestStartedMessage, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (shieldTestModeActive) {
                                stringResource(R.string.developer_shield_test_active)
                            } else {
                                stringResource(R.string.developer_shield_test_mode)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (shieldTestModeActive) colors.accent else colors.textPrimary,
                        )
                        ChevronRightOutlineIcon(tint = colors.textMuted)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = RiseupSpacing.Space12),
                        ) {
                            Text(
                                text = stringResource(R.string.developer_monitor_override_label),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = if (monitorPrefs.monitorOverrideMin == 0) {
                                    stringResource(
                                        R.string.developer_monitor_override_default,
                                        AppConfig.MONITOR_DEFAULT_MINUTES,
                                    )
                                } else {
                                    stringResource(
                                        R.string.developer_monitor_override_minutes,
                                        monitorPrefs.monitorOverrideMin,
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textMuted,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4),
                        ) {
                            val overrideMin = monitorPrefs.monitorOverrideMin
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        AppContainer.monitorStateStore.setMonitorOverrideMin(overrideMin - 1)
                                    }
                                },
                                enabled = overrideMin > 0,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                MinusOutlineIcon(
                                    tint = if (overrideMin > 0) colors.textPrimary else colors.textMuted,
                                )
                            }
                            Text(
                                text = overrideMin.toString(),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                            )
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        AppContainer.monitorStateStore.setMonitorOverrideMin(overrideMin + 1)
                                    }
                                },
                                enabled = overrideMin < 180,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                PlusOutlineIcon(
                                    tint = if (overrideMin < 180) colors.textPrimary else colors.textMuted,
                                )
                            }
                        }
                    }
                    DebugDeveloperExtras()
                    WakeWaitDeveloperControls()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onOpenTimelapseTest)
                            .padding(vertical = RiseupSpacing.Space8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.developer_timelapse_1min_test),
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

@Composable
private fun WakeWaitDeveloperControls() {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val forceOneMin by WakeWaitDebugOverrides.forceOneMinuteWaitFlow.collectAsStateWithLifecycle()
    val forceOneMinPrep by PrepDebugOverrides.forceOneMinutePrepFlow.collectAsStateWithLifecycle()
    val skipDoneMsg = stringResource(R.string.developer_skip_wake_wait_done)
    val skipNoneMsg = stringResource(R.string.developer_skip_wake_wait_none)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable {
                scope.launch {
                    val skipped = AppContainer.wakeUpCheckFlowCoordinator.skipWakeWaitNow()
                    Toast.makeText(
                        context,
                        if (skipped) skipDoneMsg else skipNoneMsg,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .padding(vertical = RiseupSpacing.Space8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.developer_skip_wake_wait),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
        )
        ChevronRightOutlineIcon(tint = colors.textMuted)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = RiseupSpacing.Space8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.developer_wake_wait_one_min),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = RiseupSpacing.Space12),
        )
        Switch(
            checked = forceOneMin,
            onCheckedChange = { enabled -> WakeWaitDebugOverrides.setForceOneMinuteWait(enabled) },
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = RiseupSpacing.Space8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.developer_prep_one_min),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier
                .weight(1f)
                .padding(end = RiseupSpacing.Space12),
        )
        Switch(
            checked = forceOneMinPrep,
            onCheckedChange = { enabled -> PrepDebugOverrides.setForceOneMinutePrep(enabled) },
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
