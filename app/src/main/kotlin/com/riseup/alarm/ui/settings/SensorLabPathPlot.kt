package com.riseup.alarm.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.missions.PdrPoint
import com.riseup.alarm.sensors.formatTwoDecimals
import com.riseup.alarm.ui.theme.RiseupRadii
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlin.math.abs

@Composable
fun SensorLabPathPlotCard(
    pathPoints: List<PdrPoint>,
    netDisplacementMeters: Float,
    pathLengthMeters: Float,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors

    Surface(
        modifier = modifier.fillMaxWidth(),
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
                text = stringResource(R.string.sensor_lab_path_plot_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
            ) {
                val cornerPx = RiseupRadii.Small.toPx()
                drawRoundRect(
                    color = colors.surfaceHigh,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                )

                val paddingPx = 20.dp.toPx()
                val usableW = (size.width - paddingPx * 2f).coerceAtLeast(1f)
                val usableH = (size.height - paddingPx * 2f).coerceAtLeast(1f)
                val maxExtent = pathPoints.maxOfOrNull { maxOf(abs(it.x), abs(it.y)) } ?: 0f
                val halfSpanMeters = maxOf(maxExtent, 1.0f)
                val scale = minOf(usableW, usableH) / (halfSpanMeters * 2f)

                val centerX = size.width / 2f
                val centerY = size.height / 2f

                fun toOffset(p: PdrPoint): Offset =
                    Offset(centerX + p.x * scale, centerY - p.y * scale)

                if (pathPoints.size > 1) {
                    val path = Path().apply {
                        val first = toOffset(pathPoints.first())
                        moveTo(first.x, first.y)
                        for (index in 1 until pathPoints.size) {
                            val pt = toOffset(pathPoints[index])
                            lineTo(pt.x, pt.y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = colors.accent,
                        style = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // Origin (start) marker
                val origin = toOffset(PdrPoint(0f, 0f))
                drawCircle(
                    color = colors.textPrimary,
                    radius = 6.dp.toPx(),
                    center = origin,
                )
                drawCircle(
                    color = colors.background,
                    radius = 3.dp.toPx(),
                    center = origin,
                )

                // Current position marker when moved
                if (pathPoints.size > 1) {
                    drawCircle(
                        color = colors.accent,
                        radius = 5.dp.toPx(),
                        center = toOffset(pathPoints.last()),
                    )
                }
            }

            if (pathPoints.size <= 1) {
                Text(
                    text = stringResource(R.string.sensor_lab_path_plot_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space4)) {
                Text(
                    text = stringResource(
                        R.string.sensor_lab_net_displacement,
                        formatTwoDecimals(netDisplacementMeters),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(
                        R.string.sensor_lab_path_length,
                        formatTwoDecimals(pathLengthMeters),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textMuted,
                )
            }
        }
    }
}
