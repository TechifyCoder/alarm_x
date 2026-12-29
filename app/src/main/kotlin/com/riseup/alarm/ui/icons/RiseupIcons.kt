package com.riseup.alarm.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val IconSize = 24.dp
private val IconStrokeWidth = 1.8.dp

/** Rounded-outline alarm clock icon drawn directly in Compose. */
@Composable
fun AlarmOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val center = Offset(size.width / 2f, size.height * 0.54f)
        val radius = size.minDimension * 0.34f

        drawCircle(color = tint, radius = radius, center = center, style = stroke)

        drawLine(
            color = tint,
            start = Offset(size.width * 0.16f, size.height * 0.24f),
            end = Offset(size.width * 0.30f, size.height * 0.14f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.84f, size.height * 0.24f),
            end = Offset(size.width * 0.70f, size.height * 0.14f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )

        drawLine(
            color = tint,
            start = center,
            end = Offset(center.x, center.y - radius * 0.56f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = center,
            end = Offset(center.x + radius * 0.42f, center.y + radius * 0.22f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline settings gear icon drawn directly in Compose. */
@Composable
fun SettingsOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val center = Offset(size.width / 2f, size.height / 2f)
        val innerRadius = size.minDimension * 0.14f
        val ringRadius = size.minDimension * 0.29f
        val spokeStart = size.minDimension * 0.31f
        val spokeEnd = size.minDimension * 0.42f

        drawCircle(color = tint, radius = innerRadius, center = center, style = stroke)
        drawCircle(color = tint, radius = ringRadius, center = center, style = stroke)

        for (index in 0 until 8) {
            val angle = index * (PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(center.x + cosA * spokeStart, center.y + sinA * spokeStart),
                end = Offset(center.x + cosA * spokeEnd, center.y + sinA * spokeEnd),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Rounded-outline plus icon drawn directly in Compose. */
@Composable
fun PlusOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val arm = size.minDimension * 0.30f

        drawLine(
            color = tint,
            start = Offset(cx - arm, cy),
            end = Offset(cx + arm, cy),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(cx, cy - arm),
            end = Offset(cx, cy + arm),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline trash icon drawn directly in Compose. */
@Composable
fun TrashOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height

        drawLine(
            color = tint,
            start = Offset(w * 0.20f, h * 0.28f),
            end = Offset(w * 0.80f, h * 0.28f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.37f, h * 0.16f),
            size = Size(w * 0.26f, h * 0.12f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.26f, h * 0.28f),
            size = Size(w * 0.48f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.42f, h * 0.44f),
            end = Offset(w * 0.42f, h * 0.68f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.58f, h * 0.44f),
            end = Offset(w * 0.58f, h * 0.68f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline back arrow icon drawn directly in Compose. */
@Composable
fun ArrowBackOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val w = size.width
        val h = size.height

        drawLine(
            color = tint,
            start = Offset(w * 0.78f, h * 0.50f),
            end = Offset(w * 0.24f, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.46f, h * 0.26f),
            end = Offset(w * 0.22f, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.46f, h * 0.74f),
            end = Offset(w * 0.22f, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline upward chevron icon drawn directly in Compose. */
@Composable
fun ChevronUpOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val w = size.width
        val h = size.height

        drawLine(
            color = tint,
            start = Offset(w * 0.26f, h * 0.62f),
            end = Offset(w * 0.50f, h * 0.36f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.36f),
            end = Offset(w * 0.74f, h * 0.62f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline downward chevron icon drawn directly in Compose. */
@Composable
fun ChevronDownOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val w = size.width
        val h = size.height

        drawLine(
            color = tint,
            start = Offset(w * 0.26f, h * 0.38f),
            end = Offset(w * 0.50f, h * 0.64f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.64f),
            end = Offset(w * 0.74f, h * 0.38f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline right chevron icon drawn directly in Compose. */
@Composable
fun ChevronRightOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val w = size.width
        val h = size.height

        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.26f),
            end = Offset(w * 0.64f, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.64f, h * 0.50f),
            end = Offset(w * 0.38f, h * 0.74f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline minus icon drawn directly in Compose. */
@Composable
fun MinusOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val arm = size.minDimension * 0.28f
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawLine(
            color = tint,
            start = Offset(cx - arm, cy),
            end = Offset(cx + arm, cy),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/** Rounded-outline checkbox icon drawn directly in Compose. */
@Composable
fun CheckboxOutlineIcon(
    checked: Boolean,
    boxTint: Color,
    checkTint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val inset = size.minDimension * 0.16f
        val boxSize = size.minDimension - (inset * 2f)
        val corner = size.minDimension * 0.16f

        drawRoundRect(
            color = boxTint,
            topLeft = Offset(inset, inset),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(corner, corner),
            style = stroke,
        )
        if (checked) {
            val w = size.width
            val h = size.height
            drawLine(
                color = checkTint,
                start = Offset(w * 0.30f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.66f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = checkTint,
                start = Offset(w * 0.44f, h * 0.66f),
                end = Offset(w * 0.70f, h * 0.36f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Rounded-outline maths mission icon drawn directly in Compose. */
@Composable
fun MathsOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        val inset = w * 0.14f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(w - inset * 2f, h - inset * 2f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = stroke,
        )
        // Plus sign (top-left)
        drawLine(tint, Offset(w * 0.36f, h * 0.28f), Offset(w * 0.36f, h * 0.44f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.28f, h * 0.36f), Offset(w * 0.44f, h * 0.36f), strokeWidth, StrokeCap.Round)
        // Minus sign (top-right)
        drawLine(tint, Offset(w * 0.58f, h * 0.36f), Offset(w * 0.72f, h * 0.36f), strokeWidth, StrokeCap.Round)
        // Equals sign (bottom)
        drawLine(tint, Offset(w * 0.30f, h * 0.62f), Offset(w * 0.70f, h * 0.62f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.30f, h * 0.72f), Offset(w * 0.70f, h * 0.72f), strokeWidth, StrokeCap.Round)
    }
}

/** Rounded-outline squats mission icon drawn directly in Compose. */
@Composable
fun SquatsOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        // Head
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.50f, h * 0.22f),
            style = stroke,
        )
        // Torso
        drawLine(tint, Offset(w * 0.50f, h * 0.34f), Offset(w * 0.46f, h * 0.56f), strokeWidth, StrokeCap.Round)
        // Arms forward for balance
        drawLine(tint, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.76f, h * 0.42f), strokeWidth, StrokeCap.Round)
        // Thighs bent out and down
        drawLine(tint, Offset(w * 0.46f, h * 0.56f), Offset(w * 0.70f, h * 0.62f), strokeWidth, StrokeCap.Round)
        // Shins straight to floor
        drawLine(tint, Offset(w * 0.70f, h * 0.62f), Offset(w * 0.64f, h * 0.86f), strokeWidth, StrokeCap.Round)
        // Back knee suggestion
        drawLine(tint, Offset(w * 0.46f, h * 0.56f), Offset(w * 0.28f, h * 0.68f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.28f, h * 0.68f), Offset(w * 0.36f, h * 0.86f), strokeWidth, StrokeCap.Round)
    }
}

/** Rounded-outline running mission icon drawn directly in Compose. */
@Composable
fun RunningOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        // Head
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.62f, h * 0.22f),
            style = stroke,
        )
        // Forward-leaning torso
        drawLine(tint, Offset(w * 0.56f, h * 0.34f), Offset(w * 0.44f, h * 0.58f), strokeWidth, StrokeCap.Round)
        // Arms
        drawLine(tint, Offset(w * 0.52f, h * 0.40f), Offset(w * 0.76f, h * 0.46f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.52f, h * 0.40f), Offset(w * 0.28f, h * 0.46f), strokeWidth, StrokeCap.Round)
        // Front striding leg
        drawLine(tint, Offset(w * 0.44f, h * 0.58f), Offset(w * 0.68f, h * 0.68f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.68f, h * 0.68f), Offset(w * 0.76f, h * 0.86f), strokeWidth, StrokeCap.Round)
        // Trailing leg
        drawLine(tint, Offset(w * 0.44f, h * 0.58f), Offset(w * 0.28f, h * 0.72f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.28f, h * 0.72f), Offset(w * 0.20f, h * 0.84f), strokeWidth, StrokeCap.Round)
    }
}

/** Rounded-outline check circle icon drawn directly in Compose. */
@Composable
fun CheckCircleOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.38f,
            center = Offset(w / 2f, h / 2f),
            style = stroke,
        )
        drawLine(tint, Offset(w * 0.33f, h * 0.52f), Offset(w * 0.45f, h * 0.64f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.45f, h * 0.64f), Offset(w * 0.68f, h * 0.38f), strokeWidth, StrokeCap.Round)
    }
}

/** Rounded-outline QR code mission icon drawn directly in Compose. */
@Composable
fun QrOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        val box = w * 0.28f
        val corner = CornerRadius(w * 0.05f, w * 0.05f)
        // Top-left finder
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(box, box),
            cornerRadius = corner,
            style = stroke,
        )
        // Top-right finder
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.56f, h * 0.16f),
            size = Size(box, box),
            cornerRadius = corner,
            style = stroke,
        )
        // Bottom-left finder
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.56f),
            size = Size(box, box),
            cornerRadius = corner,
            style = stroke,
        )
        // Bottom-right code pattern marks
        drawLine(tint, Offset(w * 0.58f, h * 0.58f), Offset(w * 0.72f, h * 0.58f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.58f, h * 0.58f), Offset(w * 0.58f, h * 0.72f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.82f, h * 0.66f), Offset(w * 0.82f, h * 0.82f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.68f, h * 0.82f), Offset(w * 0.82f, h * 0.82f), strokeWidth, StrokeCap.Round)
    }
}

/** Rounded-outline camera/photo mission icon drawn directly in Compose. */
@Composable
fun PhotoOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(IconSize)) {
        val strokeWidth = IconStrokeWidth.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        // Outer camera body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.28f),
            size = Size(w * 0.72f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke,
        )
        // Top viewfinder bump
        drawLine(tint, Offset(w * 0.34f, h * 0.28f), Offset(w * 0.40f, h * 0.18f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.40f, h * 0.18f), Offset(w * 0.60f, h * 0.18f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.60f, h * 0.18f), Offset(w * 0.66f, h * 0.28f), strokeWidth, StrokeCap.Round)
        // Lens circle
        drawCircle(
            color = tint,
            radius = w * 0.15f,
            center = Offset(w * 0.50f, h * 0.54f),
            style = stroke,
        )
    }
}
