package com.riseup.alarm.ui.ringing

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.session.SessionEvent
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.launch

@Composable
internal fun DebugMissionFinishAction() {
    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    var finishing by remember { mutableStateOf(false) }

    Button(
        onClick = {
            if (!finishing) {
                finishing = true
                scope.launch {
                    AppContainer.sessionRepository.apply(SessionEvent.MissionDone(isLast = true))
                    AppContainer.sessionRepository.apply(SessionEvent.Finish)
                    finishing = false
                }
            }
        },
        enabled = !finishing,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = colors.onAccent,
        ),
    ) {
        Text(
            text = stringResource(R.string.debug_finish_session),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
