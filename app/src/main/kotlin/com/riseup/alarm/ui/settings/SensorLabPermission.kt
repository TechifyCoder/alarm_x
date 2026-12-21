package com.riseup.alarm.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.R
import com.riseup.alarm.ui.theme.RiseupThemeTokens

enum class ActivityPermissionStartAction {
    START_SENSORS,
    SHOW_RATIONALE,
}

enum class ActivityPermissionResultAction {
    START_SENSORS,
    SHOW_DENIED_MESSAGE,
    SHOW_PERMANENT_DENIAL_DIALOG,
}

fun decideActivityPermissionStartAction(
    sdkInt: Int,
    hasPermission: Boolean,
): ActivityPermissionStartAction =
    if (sdkInt < Build.VERSION_CODES.Q || hasPermission) {
        ActivityPermissionStartAction.START_SENSORS
    } else {
        ActivityPermissionStartAction.SHOW_RATIONALE
    }

fun decideActivityPermissionResult(
    granted: Boolean,
    shouldShowRationale: Boolean,
): ActivityPermissionResultAction = when {
    granted -> ActivityPermissionResultAction.START_SENSORS
    !shouldShowRationale -> ActivityPermissionResultAction.SHOW_PERMANENT_DENIAL_DIALOG
    else -> ActivityPermissionResultAction.SHOW_DENIED_MESSAGE
}

fun hasActivityRecognitionPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACTIVITY_RECOGNITION,
    ) == PackageManager.PERMISSION_GRANTED
}

fun shouldShowActivityRationale(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val activity = context.findHostActivity() ?: return true
    return ActivityCompat.shouldShowRequestPermissionRationale(
        activity,
        Manifest.permission.ACTIVITY_RECOGNITION,
    )
}

fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
fun ActivityPermissionRationaleDialog(
    visible: Boolean,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = RiseupThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceHigh,
        shape = MaterialTheme.shapes.medium,
        title = {
            Text(
                text = stringResource(R.string.activity_permission_rationale_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.activity_permission_rationale_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        },
        confirmButton = {
            Button(
                onClick = onContinue,
                modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_continue),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_not_now),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }
        },
    )
}

@Composable
fun ActivityPermissionDeniedDialog(
    visible: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val colors = RiseupThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceHigh,
        shape = MaterialTheme.shapes.medium,
        title = {
            Text(
                text = stringResource(R.string.activity_permission_denied_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.activity_permission_denied_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        },
        confirmButton = {
            Button(
                onClick = onOpenSettings,
                modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.action_open_settings),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_not_now),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }
        },
    )
}
