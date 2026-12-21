package com.riseup.alarm.ui.home

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

/**
 * Returns an `onAddAlarm` callback that runs the API 33+ POST_NOTIFICATIONS rationale
 * on the user's first tap, handling permanent denial via a settings dialog.
 */
@Composable
fun rememberAddAlarmWithNotificationFlow(
    onProceed: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = RiseupThemeTokens.colors

    var showRationale by rememberSaveable { mutableStateOf(false) }
    var showDeniedDialog by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onProceed()
        } else {
            val activity = context.findActivity()
            val canAskAgain = if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            } else {
                true
            }
            if (!canAskAgain) {
                showDeniedDialog = true
            } else {
                onProceed()
            }
        }
    }

    if (showRationale) {
        AlertDialog(
            onDismissRequest = {
                showRationale = false
                onProceed()
            },
            containerColor = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            title = {
                Text(
                    text = stringResource(R.string.notification_rationale_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notification_rationale_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRationale = false
                        scope.launch { AppContainer.alarmMetaStore.markNotificationPermissionAsked() }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onProceed()
                        }
                    },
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
                    onClick = {
                        showRationale = false
                        scope.launch { AppContainer.alarmMetaStore.markNotificationPermissionAsked() }
                        onProceed()
                    },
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

    if (showDeniedDialog) {
        AlertDialog(
            onDismissRequest = {
                showDeniedDialog = false
                onProceed()
            },
            containerColor = colors.surfaceHigh,
            shape = MaterialTheme.shapes.medium,
            title = {
                Text(
                    text = stringResource(R.string.notification_denied_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notification_denied_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeniedDialog = false
                        openAppNotificationSettings(context)
                    },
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
                    onClick = {
                        showDeniedDialog = false
                        onProceed()
                    },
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

    return {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onProceed()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                onProceed()
            } else {
                scope.launch {
                    val alreadyAsked = AppContainer.alarmMetaStore.hasAskedNotificationPermission()
                    if (!alreadyAsked) {
                        showRationale = true
                    } else {
                        onProceed()
                    }
                }
            }
        }
    }
}

@Composable
fun ExactAlarmDeniedDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    val colors = RiseupThemeTokens.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceHigh,
        shape = MaterialTheme.shapes.medium,
        title = {
            Text(
                text = stringResource(R.string.exact_alarm_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.exact_alarm_dialog_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    openExactAlarmSettings(context)
                },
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

private fun openExactAlarmSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
