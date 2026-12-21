package com.riseup.alarm.ui.ringing

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riseup.alarm.R
import com.riseup.alarm.session.AlarmSession
import com.riseup.alarm.timelapse.TimelapseEncodeRuntime
import com.riseup.alarm.timelapse.TimelapseEncodeService
import com.riseup.alarm.timelapse.TimelapseEncodeStatus
import com.riseup.alarm.timelapse.buildPlayVideoIntent
import com.riseup.alarm.timelapse.buildShareVideoIntent
import com.riseup.alarm.timelapse.extractVideoThumbnail
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun TimelapseEncodeScreen(
    session: AlarmSession,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val encodeSnap by TimelapseEncodeRuntime.snapshot.collectAsStateWithLifecycle()

    LaunchedEffect(encodeSnap.status) {
        if (encodeSnap.status == TimelapseEncodeStatus.CANCELLED) {
            onDone()
        }
    }

    when (encodeSnap.status) {
        TimelapseEncodeStatus.SUCCEEDED -> {
            val effectiveUri = encodeSnap.encodedUri.ifBlank { session.timelapseUri }
            SessionCompleteSummaryContent(
                timelapseUri = effectiveUri,
                savedFilePath = encodeSnap.savedFilePath,
                busy = false,
                onDone = onDone,
                modifier = modifier,
            )
        }
        TimelapseEncodeStatus.NO_FRAMES -> {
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
                    text = stringResource(R.string.timelapse_encode_no_frames),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onDone,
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
                        text = stringResource(R.string.action_done),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        TimelapseEncodeStatus.FAILED -> {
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
                    text = stringResource(R.string.timelapse_encode_failed_body),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.danger,
                    textAlign = TextAlign.Center,
                )
                if (encodeSnap.sessionId.isNotBlank()) {
                    Button(
                        onClick = {
                            TimelapseEncodeService.start(context, encodeSnap.sessionId)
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
                            text = stringResource(R.string.action_try_again),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onDone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.action_done),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
        TimelapseEncodeStatus.ENCODING,
        TimelapseEncodeStatus.IDLE,
        TimelapseEncodeStatus.CANCELLED,
        -> {
            val fraction = (encodeSnap.percent.coerceIn(0, 100) / 100f)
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
                    text = stringResource(R.string.timelapse_encode_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.timelapse_encode_percent, encodeSnap.percent),
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceHigh),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(colors.accent),
                    )
                }
                OutlinedButton(
                    onClick = { TimelapseEncodeService.cancelEncode(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}

@Composable
fun SessionCompleteSummaryContent(
    timelapseUri: String,
    savedFilePath: String,
    busy: Boolean,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val noPlayerMsg = stringResource(R.string.timelapse_summary_no_player)
    val shareTitle = stringResource(R.string.timelapse_summary_share)
    var thumbnail by remember(timelapseUri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(timelapseUri) {
        thumbnail = if (timelapseUri.isNotBlank()) {
            withContext(Dispatchers.IO) {
                extractVideoThumbnail(context, timelapseUri)
            }
        } else {
            null
        }
    }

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
            text = stringResource(R.string.missions_done_session_complete),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )

        if (timelapseUri.isNotBlank()) {
            thumbnail?.let { bmp ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                    color = colors.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.timelapse_stand_recording),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (savedFilePath.isNotBlank()) {
                Text(
                    text = stringResource(R.string.timelapse_summary_saved_path, savedFilePath),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space12),
            ) {
                OutlinedButton(
                    onClick = {
                        val intent = buildPlayVideoIntent(Uri.parse(timelapseUri))
                        runCatching { context.startActivity(intent) }.onFailure {
                            Toast.makeText(context, noPlayerMsg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.timelapse_summary_play),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val share = Intent.createChooser(
                            buildShareVideoIntent(Uri.parse(timelapseUri)),
                            shareTitle,
                        )
                        runCatching { context.startActivity(share) }.onFailure {
                            Toast.makeText(context, noPlayerMsg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp),
                    shape = CircleShape,
                    border = BorderStroke(width = 1.dp, color = colors.outline),
                ) {
                    Text(
                        text = stringResource(R.string.timelapse_summary_share),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }

        Button(
            onClick = onDone,
            enabled = !busy,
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
                text = stringResource(R.string.action_done),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
