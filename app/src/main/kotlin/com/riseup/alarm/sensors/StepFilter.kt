package com.riseup.alarm.sensors

import com.riseup.alarm.diag.DevConfig
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Shared step validation filter.
 *
 * Accepts a step event at timestamp `tStep` only if:
 * (a) interval since last accepted step >= [stepMinIntervalMs],
 * (b) mean gyro magnitude within `[tStep - 300, tStep + 300]` <= [stepGyroMax],
 * (c) vertical linear acceleration peak magnitude within `[tStep - 250, tStep + 250]` >= [stepAccelMin].
 */
class StepFilter(
    stepMinIntervalMs: Int = DevConfig.DEFAULT_STEP_MIN_INTERVAL_MS,
    stepGyroMax: Float = DevConfig.DEFAULT_STEP_GYRO_MAX,
    stepAccelMin: Float = DevConfig.DEFAULT_STEP_ACCEL_MIN,
) {
    private data class TimestampedValue(
        val tMs: Long,
        val value: Float,
    )

    private var minIntervalMs: Int = stepMinIntervalMs.coerceAtLeast(1)
    private var gyroMax: Float = stepGyroMax.coerceAtLeast(0.1f)
    private var accelMin: Float = stepAccelMin.coerceAtLeast(0.0f)

    private val gyroHistory = ArrayDeque<TimestampedValue>()
    private val accelHistory = ArrayDeque<TimestampedValue>()
    private val pendingSteps = ArrayDeque<Long>()

    private var lastAcceptedStepMs: Long? = null

    var acceptedCount: Int = 0
        private set

    var rejectedCount: Int = 0
        private set

    fun updateConfig(
        stepMinIntervalMs: Int,
        stepGyroMax: Float,
        stepAccelMin: Float,
    ) {
        this.minIntervalMs = stepMinIntervalMs.coerceAtLeast(1)
        this.gyroMax = stepGyroMax.coerceAtLeast(0.1f)
        this.accelMin = stepAccelMin.coerceAtLeast(0.0f)
    }

    fun onGyroSample(tMs: Long, gyroMag: Float) {
        if (gyroMag.isNaN() || gyroMag.isInfinite()) return
        gyroHistory.addLast(TimestampedValue(tMs, gyroMag))
        pruneHistory(gyroHistory, tMs - HISTORY_RETENTION_MS)
    }

    fun onVerticalAccelSample(tMs: Long, aVertical: Float) {
        if (aVertical.isNaN() || aVertical.isInfinite()) return
        accelHistory.addLast(TimestampedValue(tMs, abs(aVertical)))
        pruneHistory(accelHistory, tMs - HISTORY_RETENTION_MS)
    }

    /**
     * Queues a live step timestamp so `+300 ms` future gyro/accel samples can arrive before deciding.
     * Call [flushReady] as time advances.
     */
    fun submitStep(stepMs: Long) {
        pendingSteps.addLast(stepMs)
    }

    /**
     * Evaluates queued steps whose future window (`stepMs + 300 ms`) has closed by [nowMs].
     * Returns accepted timestamps in chronological order.
     */
    fun flushReady(nowMs: Long): List<Long> {
        val acceptedTimestamps = mutableListOf<Long>()
        while (pendingSteps.isNotEmpty()) {
            val stepMs = pendingSteps.first()
            if ((nowMs - stepMs) < GYRO_WINDOW_HALF_MS) break
            pendingSteps.removeFirst()
            if (recordStepNow(stepMs)) {
                acceptedTimestamps += stepMs
            }
        }
        return acceptedTimestamps
    }

    /**
     * Immediately evaluates a step at [stepMs] using currently buffered samples inside
     * `+-300 ms` (gyro) and `+-250 ms` (vertical linear acceleration).
     */
    fun recordStepNow(stepMs: Long): Boolean {
        val previousAccepted = lastAcceptedStepMs
        if (previousAccepted != null && (stepMs - previousAccepted) < minIntervalMs) {
            rejectedCount += 1
            return false
        }

        val gyroStart = stepMs - GYRO_WINDOW_HALF_MS
        val gyroEnd = stepMs + GYRO_WINDOW_HALF_MS
        var gyroSum = 0.0
        var gyroCount = 0
        for (item in gyroHistory) {
            if (item.tMs in gyroStart..gyroEnd) {
                gyroSum += item.value.toDouble()
                gyroCount += 1
            }
        }
        if (gyroCount > 0) {
            val meanGyro = (gyroSum / gyroCount).toFloat()
            if (meanGyro > gyroMax) {
                rejectedCount += 1
                return false
            }
        }

        val accelStart = stepMs - ACCEL_WINDOW_HALF_MS
        val accelEnd = stepMs + ACCEL_WINDOW_HALF_MS
        var maxVerticalPeak = 0f
        for (item in accelHistory) {
            if (item.tMs in accelStart..accelEnd && item.value > maxVerticalPeak) {
                maxVerticalPeak = item.value
            }
        }
        if (maxVerticalPeak < accelMin) {
            rejectedCount += 1
            return false
        }

        lastAcceptedStepMs = stepMs
        acceptedCount += 1
        return true
    }

    fun reset() {
        gyroHistory.clear()
        accelHistory.clear()
        pendingSteps.clear()
        lastAcceptedStepMs = null
        acceptedCount = 0
        rejectedCount = 0
    }

    private fun pruneHistory(queue: ArrayDeque<TimestampedValue>, cutoffMs: Long) {
        val safeCutoff = if (pendingSteps.isNotEmpty()) {
            minOf(cutoffMs, pendingSteps.first() - GYRO_WINDOW_HALF_MS)
        } else {
            cutoffMs
        }
        while (queue.isNotEmpty() && queue.first().tMs < safeCutoff) {
            queue.removeFirst()
        }
    }

    companion object {
        const val GYRO_WINDOW_HALF_MS = 300L
        const val ACCEL_WINDOW_HALF_MS = 250L
        private const val HISTORY_RETENTION_MS = 2_000L
    }
}

data class CadenceState(
    val cadenceSpm: Float = 0f,
    val firstWindowFilled: Boolean = false,
    val shouldCountSteps: Boolean = false,
    val showKeepRunningHint: Boolean = false,
) {
    val cadenceRoundedSpm: Int get() = cadenceSpm.roundToInt()
}

/**
 * Rolling cadence gate over [windowMillis] (`SPOT_WINDOW_MS`).
 *
 * `cadence = acceptedInWindow * 60000 / windowMillis`.
 * Steps count toward `targetSteps` only while `cadence >= minCadenceSpm` once the first window
 * has filled. If cadence stays below `minCadenceSpm` for more than 3 s, pauses counting and
 * raises `"Keep running on the spot."`.
 */
class CadenceTracker(
    spotWindowMs: Int = DevConfig.DEFAULT_SPOT_WINDOW_MS,
    spotMinCadenceSpm: Int = DevConfig.DEFAULT_SPOT_MIN_CADENCE_SPM,
) {
    private var windowMillis: Long = spotWindowMs.coerceAtLeast(1_000).toLong()
    private var minCadenceSpm: Int = spotMinCadenceSpm.coerceAtLeast(1)

    private val acceptedTimestamps = ArrayDeque<Long>()
    private var windowOriginMs: Long? = null
    private var belowMinSinceMs: Long? = null
    private var pausedForSlowCadence: Boolean = false

    fun updateConfig(spotWindowMs: Int, spotMinCadenceSpm: Int) {
        this.windowMillis = spotWindowMs.coerceAtLeast(1_000).toLong()
        this.minCadenceSpm = spotMinCadenceSpm.coerceAtLeast(1)
    }

    /**
     * Records an accepted step at [stepMs] and returns `(countedTowardTarget, cadenceState)`.
     */
    fun recordAcceptedStep(stepMs: Long): Pair<Boolean, CadenceState> {
        if (windowOriginMs == null) {
            windowOriginMs = stepMs
        }
        acceptedTimestamps.addLast(stepMs)
        val state = evaluate(stepMs)
        return state.shouldCountSteps to state
    }

    fun evaluate(nowMs: Long): CadenceState {
        prune(nowMs)
        val cadenceSpm = (acceptedTimestamps.size * 60_000f) / windowMillis.toFloat()
        val origin = windowOriginMs
        val filled = origin != null && (nowMs - origin) >= windowMillis

        if (!filled) {
            belowMinSinceMs = null
            pausedForSlowCadence = false
            return CadenceState(
                cadenceSpm = cadenceSpm,
                firstWindowFilled = false,
                shouldCountSteps = false,
                showKeepRunningHint = false,
            )
        }

        if (cadenceSpm >= minCadenceSpm.toFloat()) {
            belowMinSinceMs = null
            pausedForSlowCadence = false
        } else {
            val startedSlowAt = belowMinSinceMs
            if (startedSlowAt == null) {
                belowMinSinceMs = nowMs
            } else if ((nowMs - startedSlowAt) > SLOW_GRACE_MS) {
                pausedForSlowCadence = true
            }
        }

        val shouldCount = !pausedForSlowCadence && cadenceSpm >= minCadenceSpm.toFloat()
        return CadenceState(
            cadenceSpm = cadenceSpm,
            firstWindowFilled = true,
            shouldCountSteps = shouldCount,
            showKeepRunningHint = pausedForSlowCadence,
        )
    }

    fun stepsInWindow(nowMs: Long): Int {
        prune(nowMs)
        return acceptedTimestamps.size
    }

    fun reset() {
        acceptedTimestamps.clear()
        windowOriginMs = null
        belowMinSinceMs = null
        pausedForSlowCadence = false
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - windowMillis
        while (acceptedTimestamps.isNotEmpty() && acceptedTimestamps.first() < cutoff) {
            acceptedTimestamps.removeFirst()
        }
    }

    companion object {
        const val SLOW_GRACE_MS = 3_000L
    }
}

/**
 * Fallback step peak detector for devices lacking [android.hardware.Sensor.TYPE_STEP_DETECTOR].
 * Emits a step timestamp when acceleration magnitude peaks strictly above [thresholdMps2]
 * (`11.5 m/s2`) with at least [minPeakIntervalMs] (`280 ms`) between peaks.
 */
class AccelStepFallbackDetector(
    private val thresholdMps2: Float = DEFAULT_PEAK_THRESHOLD_MPS2,
    private val minPeakIntervalMs: Long = DEFAULT_MIN_PEAK_INTERVAL_MS,
) {
    private var prevMs: Long = Long.MIN_VALUE
    private var prevMag: Float = 0f
    private var risingAboveThreshold: Boolean = false
    private var lastPeakMs: Long? = null

    fun consumeAccel(tMs: Long, ax: Float, ay: Float, az: Float): Long? {
        if (ax.isNaN() || ay.isNaN() || az.isNaN()) return null
        val mag = sqrt((ax * ax + ay * ay + az * az).toDouble()).toFloat()

        var emittedPeakMs: Long? = null
        if (risingAboveThreshold && mag < prevMag && prevMag > thresholdMps2) {
            val prevPeak = lastPeakMs
            if (prevPeak == null || (prevMs - prevPeak) >= minPeakIntervalMs) {
                lastPeakMs = prevMs
                emittedPeakMs = prevMs
            }
            risingAboveThreshold = false
        } else if (mag > thresholdMps2 && mag >= prevMag) {
            risingAboveThreshold = true
        } else if (mag <= thresholdMps2) {
            risingAboveThreshold = false
        }

        prevMs = tMs
        prevMag = mag
        return emittedPeakMs
    }

    fun reset() {
        prevMs = Long.MIN_VALUE
        prevMag = 0f
        risingAboveThreshold = false
        lastPeakMs = null
    }

    companion object {
        const val DEFAULT_PEAK_THRESHOLD_MPS2 = 11.5f
        const val DEFAULT_MIN_PEAK_INTERVAL_MS = 280L
    }
}
