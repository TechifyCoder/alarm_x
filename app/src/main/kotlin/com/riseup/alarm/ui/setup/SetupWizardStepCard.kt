package com.riseup.alarm.ui.setup

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.ui.icons.CheckCircleOutlineIcon
import com.riseup.alarm.ui.icons.CheckboxOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

@Composable
internal fun SetupWizardStepCard(
    step: SetupStepSpec,
    notificationsDenied: Boolean,
    batteryFallback: Boolean,
    activityDenied: Boolean,
    shieldUnderstood: Boolean,
    onToggleShieldUnderstood: (Boolean) -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onConfirmManualDone: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    val isSettingsStep = when (step.id) {
        SetupStepId.NOTIFICATIONS -> notificationsDenied
        SetupStepId.ALARMS,
        SetupStepId.LOCKSCREEN,
        SetupStepId.AUTOSTART,
        SetupStepId.DND,
        SetupStepId.SHIELD,
        -> true
        SetupStepId.BATTERY -> batteryFallback
        SetupStepId.ACTIVITY -> activityDenied
        SetupStepId.CAMERA -> false
    }

    val titleRes = when (step.id) {
        SetupStepId.NOTIFICATIONS -> R.string.setup_notif_title
        SetupStepId.ALARMS -> R.string.setup_alarms_title
        SetupStepId.LOCKSCREEN -> R.string.setup_lockscreen_title
        SetupStepId.BATTERY -> R.string.setup_battery_title
        SetupStepId.AUTOSTART -> R.string.setup_autostart_title
        SetupStepId.DND -> R.string.setup_dnd_title
        SetupStepId.ACTIVITY -> R.string.setup_activity_title
        SetupStepId.CAMERA -> R.string.setup_camera_title
        SetupStepId.SHIELD -> R.string.title_shield_guide
    }
    val reasonRes = when (step.id) {
        SetupStepId.NOTIFICATIONS -> R.string.setup_notif_reason
        SetupStepId.ALARMS -> R.string.setup_alarms_reason
        SetupStepId.LOCKSCREEN -> R.string.setup_lockscreen_reason
        SetupStepId.BATTERY -> R.string.setup_battery_reason
        SetupStepId.AUTOSTART -> R.string.setup_autostart_reason
        SetupStepId.DND -> R.string.setup_dnd_reason
        SetupStepId.ACTIVITY -> R.string.setup_activity_reason
        SetupStepId.CAMERA -> R.string.setup_camera_reason
        SetupStepId.SHIELD -> R.string.setup_shield_reason
    }

    val instructions: List<String> = when (step.id) {
        SetupStepId.NOTIFICATIONS -> if (notificationsDenied) {
            listOf(
                stringResource(R.string.setup_notif_denied_step_1),
                stringResource(R.string.setup_notif_denied_step_2),
                stringResource(R.string.setup_notif_denied_step_3),
            )
        } else {
            listOf(
                stringResource(R.string.setup_notif_step_1),
                stringResource(R.string.setup_notif_step_2),
            )
        }
        SetupStepId.ALARMS -> listOf(
            stringResource(R.string.setup_alarms_step_1),
            stringResource(R.string.setup_alarms_step_2),
            stringResource(R.string.setup_alarms_step_3),
        )
        SetupStepId.LOCKSCREEN -> listOf(
            stringResource(R.string.setup_lockscreen_step_1),
            stringResource(R.string.setup_lockscreen_step_2),
        )
        SetupStepId.BATTERY -> if (batteryFallback) {
            listOf(
                stringResource(R.string.setup_battery_fallback_step_1),
                stringResource(R.string.setup_battery_fallback_step_2),
                stringResource(R.string.setup_battery_fallback_step_3),
            )
        } else {
            listOf(
                stringResource(R.string.setup_battery_step_1),
                stringResource(R.string.setup_battery_step_2),
            )
        }
        SetupStepId.AUTOSTART -> shortOemAutostartSteps(Build.MANUFACTURER)
        SetupStepId.DND -> listOf(
            stringResource(R.string.setup_dnd_step_1),
            stringResource(R.string.setup_dnd_step_2),
            stringResource(R.string.setup_dnd_step_3),
        )
        SetupStepId.ACTIVITY -> listOf(
            stringResource(R.string.setup_activity_step_1),
            stringResource(R.string.setup_activity_step_2),
        )
        SetupStepId.CAMERA -> listOf(
            stringResource(R.string.setup_camera_step_1),
            stringResource(R.string.setup_camera_step_2),
        )
        SetupStepId.SHIELD -> listOf(
            stringResource(R.string.setup_shield_step_1),
            stringResource(R.string.setup_shield_step_2),
            stringResource(R.string.setup_shield_step_3),
            stringResource(R.string.setup_shield_step_4),
            stringResource(R.string.setup_shield_step_5),
        )
    }

    val primaryLabelRes = when {
        step.done -> R.string.setup_action_next
        step.id == SetupStepId.SHIELD -> R.string.shield_guide_open_accessibility
        isSettingsStep -> R.string.action_open_settings
        else -> R.string.setup_action_allow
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
                .padding(RiseupSpacing.Space24),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Text(
                text = stringResource(reasonRes),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )

            if (step.id == SetupStepId.SHIELD) {
                Text(
                    text = stringResource(R.string.setup_shield_disclosure),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8)) {
                instructions.forEachIndexed { index, line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    if (step.id == SetupStepId.SHIELD && index == 2) {
                        Text(
                            text = stringResource(R.string.setup_shield_step_3_note),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textMuted,
                            modifier = Modifier.padding(start = RiseupSpacing.Space16),
                        )
                    }
                }
            }

            ToggleHint(
                stepKey = step.id.key,
                isDone = step.done,
            )

            if (step.done) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                ) {
                    CheckCircleOutlineIcon(tint = colors.success)
                    Text(
                        text = stringResource(R.string.setup_status_done),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.success,
                    )
                }
            }

            if (step.id == SetupStepId.SHIELD && !step.done) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .toggleable(
                            value = shieldUnderstood,
                            role = Role.Checkbox,
                            onValueChange = onToggleShieldUnderstood,
                        ),
                    color = colors.surfaceHigh,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (shieldUnderstood) colors.accent else colors.outline,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = RiseupSpacing.Space16,
                                vertical = RiseupSpacing.Space12,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                    ) {
                        CheckboxOutlineIcon(
                            checked = shieldUnderstood,
                            boxTint = if (shieldUnderstood) colors.accent else colors.textMuted,
                            checkTint = colors.accent,
                        )
                        Text(
                            text = stringResource(R.string.shield_guide_understand),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onOpenAppInfo,
                    enabled = shieldUnderstood,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (shieldUnderstood) colors.outline else colors.surfaceHigh,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.shield_guide_open_app_info),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (shieldUnderstood) colors.textPrimary else colors.textMuted,
                    )
                }
            }

            val primaryEnabled = step.done || step.id != SetupStepId.SHIELD || shieldUnderstood
            Button(
                onClick = if (step.done) onNext else onPrimaryAction,
                enabled = primaryEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                    disabledContainerColor = colors.surfaceHigh,
                    disabledContentColor = colors.textMuted,
                ),
            ) {
                Text(
                    text = stringResource(primaryLabelRes),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            if (step.manual && !step.done) {
                OutlinedButton(
                    onClick = onConfirmManualDone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.reliability_action_did_this),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }

            if (canSkipSetupStep(step) && !step.done) {
                OutlinedButton(
                    onClick = onSkip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.setup_action_skip),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }

            if (isSettingsStep) {
                Text(
                    text = stringResource(R.string.setup_menu_names_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                )
            }
        }
    }
}
