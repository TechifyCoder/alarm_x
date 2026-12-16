package com.riseup.alarm.ui.ringing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

@Composable
internal fun DebugMonitorFinishAction() {
    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    OutlinedButton(
        onClick = {
            scope.launch {
                AppContainer.sessionRepository.apply(SessionEvent.MonitorDone)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = colors.outline),
    ) {
        Text(
            text = stringResource(R.string.dev_monitor_finish),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
        )
    }
}
