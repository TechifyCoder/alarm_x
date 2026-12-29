package com.riseup.alarm.ui.ringing

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.formatSnoozeWakeTime
import com.riseup.alarm.engine.formatTimeLeftHms
import com.riseup.alarm.engine.shouldAutoEndAt
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.timelapse.TIMELAPSE_TEST_DURATION_SEC
import com.riseup.alarm.timelapse.TimelapsePauseReason
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.timelapse.TimelapseService
import com.riseup.alarm.ui.icons.SettingsOutlineIcon
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
fun StudyStandScreen(
    session: AlarmSession,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        // Consume back; active timelapse ends only at monitorEndsAt, hidden emergency exit, or boot interruption.
    }

    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val snap by TimelapseRuntime.snapshot.collectAsStateWithLifecycle()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var brightUntilElapsed by remember { mutableLongStateOf(0L) }

    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        val prevBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window?.attributes = window?.attributes?.apply { screenBrightness = 0.01f }
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = prevBrightness }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(brightUntilElapsed, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val remainingBrightMs = brightUntilElapsed - SystemClock.elapsedRealtime()
        if (remainingBrightMs > 0L) {
            window.attributes = window.attributes.apply { screenBrightness = 0.85f }
            delay(remainingBrightMs)
        }
        window.attributes = window.attributes.apply { screenBrightness = 0.01f }
    }

    // Camera foreground service starts only from this visible screen.
    LaunchedEffect(snap.sessionId, snap.useFrontCamera, snap.isTestMode) {
        val sessionId = if (snap.sessionId.isNotBlank()) {
            snap.sessionId
        } else if (snap.isTestMode) {
            "tl_${System.currentTimeMillis()}"
        } else {
            AppContainer.monitorStateStore.current().savedTimelapseSessionId.ifBlank {
                "tl_${System.currentTimeMillis()}"
            }
        }
        val duration = if (snap.isTestMode) TIMELAPSE_TEST_DURATION_SEC else 0
        TimelapseRuntime.clearOpenStudyStandRequest()
        TimelapseService.startCapture(
            context = context,
            sessionId = sessionId,
            useFrontCamera = snap.useFrontCamera,
            testDurationSec = duration,
        )
    }

    val targetEndsAt = if (snap.isTestMode && snap.testEndsAtMs > 0L) {
        snap.testEndsAtMs
    } else {
        session.monitorEndsAt
    }

    LaunchedEffect(targetEndsAt, session.state, snap.isTestMode) {
        var autoEndTriggered = false
        while (true) {
            val now = System.currentTimeMillis()
            nowMillis = now
            if (!snap.isTestMode &&
                session.state == SessionState.MONITORING &&
                !autoEndTriggered &&
                shouldAutoEndAt(targetEndsAt, now)
            ) {
                autoEndTriggered = true
                AppContainer.monitorCoordinator.onMonitorEndFired(targetEndsAt)
                break
            }
            delay(1_000L)
        }
    }

    val remainingMs = (targetEndsAt - nowMillis).coerceAtLeast(0L)
    val statusTextRes = when {
        snap.pauseReason == TimelapsePauseReason.LOW_STORAGE -> R.string.timelapse_notif_paused_storage
        snap.pauseReason == TimelapsePauseReason.HOT -> R.string.timelapse_notif_paused_hot
        snap.pauseReason == TimelapsePauseReason.LOW_BATTERY -> R.string.timelapse_notif_paused_battery
        else -> R.string.timelapse_stand_recording
    }
    val settingsContentDesc = stringResource(R.string.nav_settings)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        brightUntilElapsed = SystemClock.elapsedRealtime() + 10_000L
                    },
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space16),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = settingsContentDesc },
            ) {
                SettingsOutlineIcon(tint = colors.textMuted)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
            verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(statusTextRes),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = formatSnoozeWakeTime(nowMillis, ZoneId.systemDefault(), is24Hour),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
            if (targetEndsAt > 0L) {
                Text(
                    text = stringResource(
                        R.string.timelapse_stand_time_left,
                        formatTimeLeftHms(remainingMs),
                    ),
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                text = stringResource(R.string.timelapse_stand_auto_end),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.timelapse_stand_frames, snap.frameCount),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
