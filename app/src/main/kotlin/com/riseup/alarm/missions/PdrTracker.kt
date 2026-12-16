package com.riseup.alarm.missions

import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.diag.DevConfig
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val STRIDE_MIN_METERS = 0.50f
const val STRIDE_MAX_METERS = 1.00f
const val CIRCLING_MIN_STEPS = 20
const val CIRCLING_PATH_RATIO = 2.5f

data class PdrPoint(
    val x: Float,
    val y: Float,
)

fun computeStrideMeters(
    heightCm: Int,
    strideFactor: Float,
): Float {
    val clampedHeight = heightCm.coerceIn(SettingsStore.MIN_HEIGHT_CM, SettingsStore.MAX_HEIGHT_CM)
    val safeFactor = if (strideFactor.isNaN() || strideFactor.isInfinite()) {
        DevConfig.DEFAULT_STRIDE_FACTOR
    } else {
        strideFactor.coerceIn(DevConfig.STRIDE_FACTOR_MIN, DevConfig.STRIDE_FACTOR_MAX)
    }
    return (safeFactor * (clampedHeight / 100f)).coerceIn(STRIDE_MIN_METERS, STRIDE_MAX_METERS)
}

/**
 * Pure pedestrian dead-reckoning tracker starting at (0, 0).
 * Heading is clockwise degrees from +Y (0 deg = +Y North, 90 deg = +X East):
 * `x += stride * sin(h)`, `y += stride * cos(h)`.
 */
class PdrTracker(
    strideMeters: Float = DevConfig.DEFAULT_STRIDE_FACTOR * (SettingsStore.DEFAULT_HEIGHT_CM / 100f),
    initialX: Float = 0f,
    initialY: Float = 0f,
    initialAcceptedSteps: Int = 0,
) {
    var strideMeters: Float = strideMeters.coerceIn(STRIDE_MIN_METERS, STRIDE_MAX_METERS)
        private set

    var x: Float = initialX
        private set

    var y: Float = initialY
        private set

    var acceptedSteps: Int = initialAcceptedSteps.coerceAtLeast(0)
        private set

    private val points = mutableListOf(PdrPoint(0f, 0f)).apply {
        if (initialX != 0f || initialY != 0f) {
            add(PdrPoint(initialX, initialY))
        }
    }

    val netDisplacement: Float
        get() = sqrt((x * x + y * y).toDouble()).toFloat()

    val pathLength: Float
        get() = acceptedSteps * strideMeters

    val isCircling: Boolean
        get() = acceptedSteps >= CIRCLING_MIN_STEPS &&
            pathLength > CIRCLING_PATH_RATIO * netDisplacement

    val pathPoints: List<PdrPoint>
        get() = points.toList()

    fun updateStrideMeters(strideMeters: Float) {
        this.strideMeters = strideMeters.coerceIn(STRIDE_MIN_METERS, STRIDE_MAX_METERS)
    }

    fun recordStep(headingDegrees: Float) {
        val rad = Math.toRadians(headingDegrees.toDouble())
        x += (strideMeters * sin(rad)).toFloat()
        y += (strideMeters * cos(rad)).toFloat()
        acceptedSteps += 1
        points += PdrPoint(x, y)
    }

    fun reset() {
        x = 0f
        y = 0f
        acceptedSteps = 0
        points.clear()
        points += PdrPoint(0f, 0f)
    }
}
