package com.riseup.alarm.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riseup.alarm.R
import com.riseup.alarm.reliability.buildAccessibilitySettingsIntent
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.shield.AccessibilityInspector
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.icons.CheckboxOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens

/**
 * Pure gating helper enforcing that disclosure must be acknowledged before setup buttons enable.
 */
fun areShieldGuideActionsEnabled(understood: Boolean): Boolean = understood

@Composable
fun ShieldGuideScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var understood by rememberSaveable { mutableStateOf(false) }
    var shieldEnabled by rememberSaveable {
        mutableStateOf(AccessibilityInspector.isShieldEnabled(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        shieldEnabled = AccessibilityInspector.isShieldEnabled(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                shieldEnabled = AccessibilityInspector.isShieldEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val actionsEnabled = areShieldGuideActionsEnabled(understood)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RiseupSpacing.Space12, vertical = RiseupSpacing.Space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    ArrowBackOutlineIcon(tint = colors.textPrimary)
                }
                Text(
                    text = stringResource(R.string.title_shield_guide),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (shieldEnabled) colors.success else colors.outline,
                ),
            ) {
                Text(
                    text = stringResource(
                        if (shieldEnabled) R.string.shield_guide_status_on else R.string.shield_guide_status_off,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (shieldEnabled) colors.success else colors.textMuted,
                    modifier = Modifier.padding(RiseupSpacing.Space16),
                )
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
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                ) {
                    Text(
                        text = stringResource(R.string.shield_guide_disclosure),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .toggleable(
                                value = understood,
                                role = Role.Checkbox,
                                onValueChange = { understood = it },
                            ),
                        color = colors.surfaceHigh,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (understood) colors.accent else colors.outline,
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
                                checked = understood,
                                boxTint = if (understood) colors.accent else colors.textMuted,
                                checkTint = colors.accent,
                            )
                            Text(
                                text = stringResource(R.string.shield_guide_understand),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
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
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
                ) {
                    Text(
                        text = stringResource(R.string.shield_guide_steps),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    OutlinedButton(
                        onClick = {
                            launchIntentWithAppDetailsFallback(
                                intents = listOf(buildAppDetailsIntent(context.packageName)),
                                packageName = context.packageName,
                                starter = { context.startActivity(it) },
                            )
                        },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp),
                        shape = CircleShape,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (actionsEnabled) colors.outline else colors.surfaceHigh,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.shield_guide_open_app_info),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (actionsEnabled) colors.textPrimary else colors.textMuted,
                        )
                    }
                    Button(
                        onClick = {
                            launchIntentWithAppDetailsFallback(
                                intents = listOf(buildAccessibilitySettingsIntent()),
                                packageName = context.packageName,
                                starter = { context.startActivity(it) },
                            )
                        },
                        enabled = actionsEnabled,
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
                            text = stringResource(R.string.shield_guide_open_accessibility),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}
