package com.riseup.alarm.sensors

import com.riseup.alarm.diag.DevConfig
import kotlin.math.abs

const val FLAT_GRAVITY_Z_THRESHOLD_MPS2 = 6.5f

enum class HeadingOrientationMode {
    FLAT,
    UPRIGHT,
}

fun selectHeadingOrientationMode(gravityZ: Float): HeadingOrientationMode =
    if (abs(gravityZ) >= FLAT_GRAVITY_Z_THRESHOLD_MPS2) {
        HeadingOrientationMode.FLAT
    } else {
        HeadingOrientationMode.UPRIGHT
    }

/**
 * Pure Kotlin heading provider choosing flat vs upright azimuth from gravity Z,
 * tracking accuracy, and smoothing at each accepted step via [CircularHeadingSmoother].
 */
class HeadingProvider {
    private val stepSmoother = CircularHeadingSmoother()

    var orientationMode: HeadingOrientationMode = HeadingOrientationMode.UPRIGHT
        private set

    var latestRawHeadingDegrees: Float = 0f
        private set

    var hasHeading: Boolean = false
        private set

    var accuracy: SensorAccuracyLabel = SensorAccuracyLabel.UNRELIABLE
        private set

    fun onGravityZ(gravityZ: Float) {
        if (!gravityZ.isNaN() && !gravityZ.isInfinite()) {
            orientationMode = selectHeadingOrientationMode(gravityZ)
        }
    }

    fun onRotationAzimuths(
        flatAzimuthDegrees: Float,
        uprightAzimuthDegrees: Float,
        accuracyValue: Int,
    ): Float {
        val selected = when (orientationMode) {
            HeadingOrientationMode.FLAT -> flatAzimuthDegrees
            HeadingOrientationMode.UPRIGHT -> uprightAzimuthDegrees
        }
        latestRawHeadingDegrees = normalizeDegrees(selected)
        hasHeading = true
        accuracy = accuracyFromAndroidValue(accuracyValue)
        return latestRawHeadingDegrees
    }

    fun onAccuracyChanged(accuracyValue: Int) {
        accuracy = accuracyFromAndroidValue(accuracyValue)
    }

    fun sampleAtAcceptedStep(smoothSteps: Int = DevConfig.DEFAULT_HEADING_SMOOTH_STEPS): Float =
        stepSmoother.add(latestRawHeadingDegrees, smoothSteps)

    fun reset() {
        stepSmoother.reset()
        latestRawHeadingDegrees = 0f
        hasHeading = false
        accuracy = SensorAccuracyLabel.UNRELIABLE
    }
}
