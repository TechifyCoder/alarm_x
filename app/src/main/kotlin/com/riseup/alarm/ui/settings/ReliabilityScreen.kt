package com.riseup.alarm.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.reliability.FixPermissionFlowAction
import com.riseup.alarm.reliability.ReliabilityItem
import com.riseup.alarm.reliability.ReliabilityItemId
import com.riseup.alarm.reliability.ReliabilityLabel
import com.riseup.alarm.reliability.ReliabilityPrefs
import com.riseup.alarm.reliability.ReliabilitySnapshot
import com.riseup.alarm.reliability.ReliabilityStatus
import com.riseup.alarm.reliability.buildAppDetailsIntent
import com.riseup.alarm.reliability.buildAutostartIntents
import com.riseup.alarm.reliability.decideFixPermissionAction
import com.riseup.alarm.reliability.launchIntentWithAppDetailsFallback
import com.riseup.alarm.reliability.openSettingsFixForItem
import com.riseup.alarm.reliability.resolveOemGuidance
import com.riseup.alarm.ui.icons.ArrowBackOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
fun ReliabilityScreen(
    onBack: () -> Unit,
    onOpenShieldGuide: () -> Unit = {},
    onOpenSetupWizard: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var refreshNonce by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<ReliabilitySnapshot?>(null) }
    var selfTestScheduled by rememberSaveable { mutableStateOf(false) }
    val reliabilityPrefs by AppContainer.reliabilityStore.prefs.collectAsStateWithLifecycle(
        initialValue = ReliabilityPrefs(),
    )

    LaunchedEffect(refreshNonce) {
        snapshot = AppContainer.reliabilityChecker.check()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshNonce += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch { AppContainer.reliabilityStore.markNotificationPermissionAsked() }
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shouldShow = context.shouldShowPermissionRationaleCompat(Manifest.permission.POST_NOTIFICATIONS)
            if (decideFixPermissionAction(true, shouldShow, !shouldShow) == FixPermissionFlowAction.OPEN_APP_DETAILS) {
                launchIntentWithAppDetailsFallback(
                    intents = emptyList(),
                    packageName = context.packageName,
                    starter = { context.startActivity(it) },
                )
            }
        }
        refreshNonce += 1
    }

    val activityPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scope.launch { AppContainer.reliabilityStore.markActivityPermissionAsked() }
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val shouldShow = context.shouldShowPermissionRationaleCompat(Manifest.permission.ACTIVITY_RECOGNITION)
            if (decideFixPermissionAction(true, shouldShow, !shouldShow) == FixPermissionFlowAction.OPEN_APP_DETAILS) {
                launchIntentWithAppDetailsFallback(
                    intents = emptyList(),
                    packageName = context.packageName,
                    starter = { context.startActivity(it) },
                )
            }
        }
        refreshNonce += 1
    }

    val oemGuidance = remember { resolveOemGuidance(Build.MANUFACTURER) }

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
                    text = stringResource(R.string.title_reliability),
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
            val currentSnapshot = snapshot
            if (currentSnapshot == null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.reliability_checking),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textMuted,
                        modifier = Modifier.padding(RiseupSpacing.Space24),
                    )
                }
            } else {
                ReliabilityScoreCard(
                    percent = currentSnapshot.score.percent,
                    label = currentSnapshot.score.label,
                )

                Button(
                    onClick = onOpenSetupWizard,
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
                        text = stringResource(R.string.setup_guide_button),
                        style = MaterialTheme.typography.bodyLarge,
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
                        currentSnapshot.items.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(thickness = 1.dp, color = colors.outline)
                            }
                            ReliabilityCheckRow(
                                item = item,
                                onActionClick = {
                                    when (item.itemId) {
                                        ReliabilityItemId.AUTOSTART -> {
                                            scope.launch {
                                                AppContainer.reliabilityStore.setAutostartConfirmed(true)
                                                refreshNonce += 1
                                            }
                                        }
                                        ReliabilityItemId.NOTIFICATIONS -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                scope.launch {
                                                    val asked = AppContainer.alarmMetaStore.hasAskedNotificationPermission() ||
                                                        AppContainer.reliabilityStore.current().notificationPermissionAsked
                                                    val shouldShow = context.shouldShowPermissionRationaleCompat(
                                                        Manifest.permission.POST_NOTIFICATIONS,
                                                    )
                                                    if (decideFixPermissionAction(asked, shouldShow) ==
                                                        FixPermissionFlowAction.OPEN_APP_DETAILS
                                                    ) {
                                                        openSettingsFixForItem(context, ReliabilityItemId.NOTIFICATIONS)
                                                    } else {
                                                        AppContainer.alarmMetaStore.markNotificationPermissionAsked()
                                                        AppContainer.reliabilityStore.markNotificationPermissionAsked()
                                                        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                    }
                                                }
                                            } else {
                                                openSettingsFixForItem(context, ReliabilityItemId.NOTIFICATIONS)
                                            }
                                        }
                                        ReliabilityItemId.ACTIVITY -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                scope.launch {
                                                    val asked = AppContainer.reliabilityStore.current().activityPermissionAsked
                                                    val shouldShow = context.shouldShowPermissionRationaleCompat(
                                                        Manifest.permission.ACTIVITY_RECOGNITION,
                                                    )
                                                    if (decideFixPermissionAction(asked, shouldShow) ==
                                                        FixPermissionFlowAction.OPEN_APP_DETAILS
                                                    ) {
                                                        launchIntentWithAppDetailsFallback(
                                                            intents = listOf(buildAppDetailsIntent(context.packageName)),
                                                            packageName = context.packageName,
                                                            starter = { context.startActivity(it) },
                                                        )
                                                    } else {
                                                        AppContainer.reliabilityStore.markActivityPermissionAsked()
                                                        activityPermLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                                                    }
                                                }
                                            }
                                        }
                                        ReliabilityItemId.ACCESSIBILITY_SHIELD -> onOpenShieldGuide()
                                        else -> openSettingsFixForItem(context, item.itemId)
                                    }
                                },
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.outline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.reliability_other_accessibility_apps,
                                    currentSnapshot.otherAccessibilityServices.size,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textMuted,
                                modifier = Modifier.weight(1f),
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
                        text = stringResource(R.string.reliability_oem_title, oemGuidance.displayBrand),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = oemGuidance.stepsText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.reliability_oem_note),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textMuted,
                    )
                    Button(
                        onClick = {
                            launchIntentWithAppDetailsFallback(
                                intents = buildAutostartIntents(Build.MANUFACTURER),
                                packageName = context.packageName,
                                starter = { context.startActivity(it) },
                            )
                        },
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
                            text = stringResource(R.string.reliability_action_open_autostart),
                            style = MaterialTheme.typography.bodyLarge,
                        )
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
                        text = stringResource(R.string.reliability_self_test_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val armed = AppContainer.realAlarmScheduler.scheduleSelfTestIn60Seconds()
                                if (armed) {
                                    selfTestScheduled = true
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp),
                        shape = CircleShape,
                        border = BorderStroke(width = 1.dp, color = colors.outline),
                    ) {
                        Text(
                            text = stringResource(R.string.reliability_run_self_test),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                    }
                    if (selfTestScheduled) {
                        Text(
                            text = stringResource(R.string.reliability_self_test_armed),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textMuted,
                        )
                    }
                    val lastPassed = reliabilityPrefs.lastSelfTestPassed
                    val lastDelta = reliabilityPrefs.lastSelfTestDeltaMs
                    if (lastPassed != null && lastDelta != null) {
                        val statusText = stringResource(
                            if (lastPassed) {
                                R.string.reliability_self_test_passed
                            } else {
                                R.string.reliability_self_test_failed
                            },
                        )
                        val deltaSeconds = String.format(Locale.US, "%.1f", abs(lastDelta) / 1000.0)
                        Text(
                            text = stringResource(
                                R.string.reliability_last_self_test,
                                statusText,
                                deltaSeconds,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReliabilityScoreCard(
    percent: Int,
    label: ReliabilityLabel,
) {
    val colors = RiseupThemeTokens.colors
    val labelText = localizedReliabilityLabel(label)
    val arcColor = if (label == ReliabilityLabel.FRAGILE) colors.danger else colors.accent
    val fraction = (percent / 100f).coerceIn(0f, 1f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(RiseupSpacing.Space24),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(180.dp),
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
    }
}

@Composable
private fun ReliabilityCheckRow(
    item: ReliabilityItem,
    onActionClick: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    val titleRes = when (item.itemId) {
        ReliabilityItemId.NOTIFICATIONS -> R.string.reliability_item_notifications
        ReliabilityItemId.EXACT_ALARM -> R.string.reliability_item_exact_alarm
        ReliabilityItemId.FULL_SCREEN -> R.string.reliability_item_full_screen
        ReliabilityItemId.BATTERY -> R.string.reliability_item_battery
        ReliabilityItemId.AUTOSTART -> R.string.reliability_item_autostart
        ReliabilityItemId.ACTIVITY -> R.string.reliability_item_activity
        ReliabilityItemId.ACCESSIBILITY_SHIELD -> R.string.reliability_item_shield_accessibility
    }
    val chipTextRes = when (item.status) {
        ReliabilityStatus.OK -> R.string.reliability_chip_ok
        ReliabilityStatus.MISSING -> R.string.reliability_chip_needs_fix
        ReliabilityStatus.MANUAL -> R.string.reliability_chip_manual
    }
    val chipContainer = when (item.status) {
        ReliabilityStatus.OK -> colors.surfaceHigh
        ReliabilityStatus.MISSING -> colors.danger
        ReliabilityStatus.MANUAL -> colors.surfaceHigh
    }
    val chipTextColor = if (item.status == ReliabilityStatus.MISSING) colors.onAccent else colors.textPrimary
    val chipBorder = when (item.status) {
        ReliabilityStatus.OK -> BorderStroke(1.dp, colors.outline)
        ReliabilityStatus.MISSING -> null
        ReliabilityStatus.MANUAL -> BorderStroke(1.dp, colors.accent)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                color = chipContainer,
                shape = MaterialTheme.shapes.small,
                border = chipBorder,
            ) {
                Text(
                    text = stringResource(chipTextRes),
                    style = MaterialTheme.typography.labelMedium,
                    color = chipTextColor,
                    modifier = Modifier.padding(
                        horizontal = RiseupSpacing.Space12,
                        vertical = RiseupSpacing.Space4,
                    ),
                )
            }
        }
        if (item.status != ReliabilityStatus.OK) {
            val buttonRes = if (item.itemId == ReliabilityItemId.AUTOSTART) {
                R.string.reliability_action_did_this
            } else {
                R.string.reliability_action_fix
            }
            OutlinedButton(
                onClick = onActionClick,
                modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                border = BorderStroke(width = 1.dp, color = colors.outline),
            ) {
                Text(
                    text = stringResource(buttonRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }
        }
    }
}

@Composable
fun localizedReliabilityLabel(label: ReliabilityLabel): String = stringResource(
    when (label) {
        ReliabilityLabel.FRAGILE -> R.string.reliability_label_fragile
        ReliabilityLabel.OK -> R.string.reliability_label_ok
        ReliabilityLabel.ROCK_SOLID -> R.string.reliability_label_rock_solid
    },
)

private fun Context.shouldShowPermissionRationaleCompat(permission: String): Boolean {
    val activity = findActivitySafe() ?: return true
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
}

private tailrec fun Context.findActivitySafe(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivitySafe()
    else -> null
}
