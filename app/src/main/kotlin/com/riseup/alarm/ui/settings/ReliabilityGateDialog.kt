package com.riseup.alarm.ui.settings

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
import com.riseup.alarm.R
import com.riseup.alarm.ui.theme.RiseupThemeTokens

@Composable
fun ReliabilityGateDialog(
    visible: Boolean,
    onFixNow: () -> Unit,
    onSaveAnyway: () -> Unit,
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
                text = stringResource(R.string.reliability_gate_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.reliability_gate_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
            )
        },
        confirmButton = {
            Button(
                onClick = onFixNow,
                modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                ),
            ) {
                Text(
                    text = stringResource(R.string.reliability_gate_fix_now),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSaveAnyway,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.reliability_gate_save_anyway),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
            }
        },
    )
}
