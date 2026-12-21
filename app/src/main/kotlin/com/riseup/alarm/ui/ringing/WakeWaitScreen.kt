package com.riseup.alarm.ui.ringing

import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.engine.WAKE_PHRASE
import com.riseup.alarm.engine.WakeWaitUiActionBus
import com.riseup.alarm.engine.formatPrepCountdownMmSs
import com.riseup.alarm.engine.formatWakeWaitMinutes
import com.riseup.alarm.engine.isWakePhraseMatch
import com.riseup.alarm.engine.shouldAllowPhraseInputEdit
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object NoOpTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = Unit
    override fun hide() = Unit
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WakeWaitScreen(
    session: AlarmSession,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val scope = rememberCoroutineScope()
    val openSheetFromNotif by WakeWaitUiActionBus.openTurnOffSheetRequested.collectAsStateWithLifecycle()

    var remainingMs by remember(session.wakeWaitEndsAt) {
        mutableLongStateOf((session.wakeWaitEndsAt - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    var showTurnOffSheet by rememberSaveable { mutableStateOf(false) }
    var showEmergencySheet by remember { mutableStateOf(false) }
    var phraseInput by rememberSaveable { mutableStateOf("") }
    var turningOff by remember { mutableStateOf(false) }

    LaunchedEffect(openSheetFromNotif) {
        if (openSheetFromNotif) {
            WakeWaitUiActionBus.consumeOpenTurnOffSheet()
            phraseInput = ""
            showTurnOffSheet = true
        }
    }

    LaunchedEffect(session.wakeWaitEndsAt) {
        while (session.wakeWaitEndsAt > 0L) {
            val remaining = (session.wakeWaitEndsAt - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = remaining
            if (remaining <= 0L) {
                AppContainer.wakeUpCheckFlowCoordinator.onWakeWaitEnded(session.wakeWaitEndsAt)
                break
            }
            delay(500L)
        }
    }

    val minutesRemaining = formatWakeWaitMinutes(remainingMs)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space24, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.wake_wait_title),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = formatPrepCountdownMmSs(remainingMs),
            style = MaterialTheme.typography.displayLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.wake_wait_body, minutesRemaining),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
        )
        OutlinedButton(
            onClick = {
                phraseInput = ""
                showTurnOffSheet = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp),
            shape = CircleShape,
            border = BorderStroke(width = 1.dp, color = colors.accent),
        ) {
            Text(
                text = stringResource(R.string.wake_wait_turn_off),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
        EmergencyTextButton(onClick = { showEmergencySheet = true })
    }

    if (showTurnOffSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val view = LocalView.current
        DisposableEffect(view) {
            val previousAutofill = view.importantForAutofill
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            onDispose {
                view.importantForAutofill = previousAutofill
            }
        }
        val phraseMatches = isWakePhraseMatch(phraseInput)

        ModalBottomSheet(
            onDismissRequest = {
                if (!turningOff) {
                    showTurnOffSheet = false
                }
            },
            sheetState = sheetState,
            containerColor = colors.surface,
            contentColor = colors.textPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space16),
                verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
            ) {
                Text(
                    text = stringResource(R.string.wake_wait_sheet_prompt),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
                Text(
                    text = WAKE_PHRASE,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                CompositionLocalProvider(LocalTextToolbar provides NoOpTextToolbar) {
                    OutlinedTextField(
                        value = phraseInput,
                        onValueChange = { next ->
                            if (shouldAllowPhraseInputEdit(phraseInput, next)) {
                                phraseInput = next
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            capitalization = KeyboardCapitalization.None,
                        ),
                        visualTransformation = VisualTransformation.None,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.outline,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary,
                            cursorColor = colors.textPrimary,
                        ),
                    )
                }
                Button(
                    onClick = {
                        if (phraseMatches && !turningOff) {
                            turningOff = true
                            scope.launch {
                                val done = AppContainer.wakeUpCheckFlowCoordinator.turnOffFromWakeWait()
                                turningOff = false
                                if (done) {
                                    showTurnOffSheet = false
                                }
                            }
                        }
                    },
                    enabled = phraseMatches && !turningOff,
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
                        text = stringResource(R.string.wake_wait_sheet_button),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }

    EmergencyExitBottomSheet(
        visible = showEmergencySheet,
        onDismiss = { showEmergencySheet = false },
    )
}
