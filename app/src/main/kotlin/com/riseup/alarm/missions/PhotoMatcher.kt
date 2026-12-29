package com.riseup.alarm.missions

import android.graphics.Bitmap
import com.riseup.alarm.diag.DevConfig
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

const val PHOTO_TARGET_SIZE = 32
const val PHOTO_DHASH_COLS = 9
const val PHOTO_DHASH_ROWS = 8
const val PHOTO_BLOCK_GRID = 8
const val PHOTO_MIN_STD_DEV = 15.0
const val PHOTO_MIN_MEAN_BRIGHTNESS = 25.0

enum class PhotoRejectionReason {
    NONE,
    DARK_OR_BLANK,
}

class RawArgbImage(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        require(argbPixels.size >= width * height) { "Pixel buffer smaller than width * height." }
    }
}

data class PhotoStats(
    val meanBrightness: Double,
    val stdDev: Double,
)

data class PhotoSignature(
    val dHash: Long,
    val normalizedBlockMeans: DoubleArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoSignature) return false
        return dHash == other.dHash && normalizedBlockMeans.contentEquals(other.normalizedBlockMeans)
    }

    override fun hashCode(): Int = 31 * dHash.hashCode() + normalizedBlockMeans.contentHashCode()
}

data class PhotoMatchResult(
    val passed: Boolean,
    val rejectedDarkOrBlank: Boolean = false,
    val rejectionReason: PhotoRejectionReason = PhotoRejectionReason.NONE,
    val hammingDistance: Int = 64,
    val correlation: Float = 0f,
    val matchPercent: Int = 0,
    val matchedReferenceIndex: Int = -1,
)

fun computeMatchPercent(correlation: Float): Int =
    (correlation.coerceIn(0f, 1f) * 100f).roundToInt()

fun computeRequiredPercent(corrMin: Float): Int =
    (corrMin.coerceIn(0f, 1f) * 100f).roundToInt()

fun evaluateMatchDecision(
    hamming: Int,
    correlation: Float,
    hammingMax: Int = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
    corrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    isDarkOrBlank: Boolean = false,
    matchedReferenceIndex: Int = 0,
): PhotoMatchResult {
    if (isDarkOrBlank) {
        return PhotoMatchResult(
            passed = false,
            rejectedDarkOrBlank = true,
            rejectionReason = PhotoRejectionReason.DARK_OR_BLANK,
            hammingDistance = 64,
            correlation = 0f,
            matchPercent = 0,
            matchedReferenceIndex = -1,
        )
    }
    val passed = hamming <= hammingMax && correlation >= corrMin
    return PhotoMatchResult(
        passed = passed,
        rejectedDarkOrBlank = false,
        rejectionReason = PhotoRejectionReason.NONE,
        hammingDistance = hamming,
        correlation = correlation,
        matchPercent = computeMatchPercent(correlation),
        matchedReferenceIndex = matchedReferenceIndex,
    )
}

object PhotoMatcher {

    fun match(
        captured: Bitmap,
        reference: Bitmap,
        hammingMax: Int = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
        corrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    ): PhotoMatchResult = match(
        captured = captured,
        references = listOf(reference),
        hammingMax = hammingMax,
        corrMin = corrMin,
    )

    fun match(
        captured: Bitmap,
        references: List<Bitmap>,
        hammingMax: Int = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
        corrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    ): PhotoMatchResult {
        if (references.isEmpty()) {
            return PhotoMatchResult(passed = false, matchedReferenceIndex = -1)
        }
        val capRaw = bitmapToRawArgb(captured)
        val refRaw = references.map(::bitmapToRawArgb)
        return matchRaw(
            captured = capRaw,
            references = refRaw,
            hammingMax = hammingMax,
            corrMin = corrMin,
        )
    }

    fun matchRaw(
        captured: RawArgbImage,
        reference: RawArgbImage,
        hammingMax: Int = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
        corrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    ): PhotoMatchResult = matchRaw(
        captured = captured,
        references = listOf(reference),
        hammingMax = hammingMax,
        corrMin = corrMin,
    )

    fun matchRaw(
        captured: RawArgbImage,
        references: List<RawArgbImage>,
        hammingMax: Int = DevConfig.DEFAULT_PHOTO_HAMMING_MAX,
        corrMin: Float = DevConfig.DEFAULT_PHOTO_CORR_MIN,
    ): PhotoMatchResult {
        if (references.isEmpty()) {
            return PhotoMatchResult(passed = false, matchedReferenceIndex = -1)
        }

        val capturedGray = toGrayscaleArray(captured)
        val stats = computeBrightnessAndStdDev(capturedGray)
        if (isDarkOrBlank(stats)) {
            return evaluateMatchDecision(
                hamming = 64,
                correlation = 0f,
                hammingMax = hammingMax,
                corrMin = corrMin,
                isDarkOrBlank = true,
            )
        }

        val capSignature = extractSignatureFromGray(capturedGray, captured.width, captured.height)
        val candidates = references.mapIndexed { index, refImage ->
            val refSignature = extractSignature(refImage)
            val hamming = java.lang.Long.bitCount(capSignature.dHash xor refSignature.dHash)
            val correlation = computeBlockPearsonCorrelation(
                capSignature.normalizedBlockMeans,
                refSignature.normalizedBlockMeans,
            )
            evaluateMatchDecision(
                hamming = hamming,
                correlation = correlation,
                hammingMax = hammingMax,
                corrMin = corrMin,
                isDarkOrBlank = false,
                matchedReferenceIndex = index,
            )
        }

        val bestPass = candidates
            .filter { it.passed }
            .maxWithOrNull(
                compareBy<PhotoMatchResult> { it.correlation }
                    .thenByDescending { -it.hammingDistance },
            )
        if (bestPass != null) return bestPass

        return candidates.maxWithOrNull(
            compareBy<PhotoMatchResult> { it.correlation }
                .thenByDescending { -it.hammingDistance },
        ) ?: PhotoMatchResult(passed = false)
    }

    fun analyzeRawBrightness(image: RawArgbImage): PhotoStats {
        val gray = toGrayscaleArray(image)
        return computeBrightnessAndStdDev(gray)
    }

    fun extractSignature(image: RawArgbImage): PhotoSignature {
        val gray = toGrayscaleArray(image)
        return extractSignatureFromGray(gray, image.width, image.height)
    }

    private fun extractSignatureFromGray(
        gray: IntArray,
        width: Int,
        height: Int,
    ): PhotoSignature {
        val resized32 = resizeBoxInt(gray, width, height, PHOTO_TARGET_SIZE, PHOTO_TARGET_SIZE)
        val equalized32 = equalizeHistogram32x32(resized32)

        val dHashGrid = resizeBoxDouble(
            equalized32,
            PHOTO_TARGET_SIZE,
            PHOTO_TARGET_SIZE,
            PHOTO_DHASH_COLS,
            PHOTO_DHASH_ROWS,
        )
        var hash = 0L
        var bit = 0
        for (row in 0 until PHOTO_DHASH_ROWS) {
            val offset = row * PHOTO_DHASH_COLS
            for (col in 0 until PHOTO_DHASH_COLS - 1) {
                if (dHashGrid[offset + col] > dHashGrid[offset + col + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }

        val blockMeans = resizeBoxDouble(
            equalized32,
            PHOTO_TARGET_SIZE,
            PHOTO_TARGET_SIZE,
            PHOTO_BLOCK_GRID,
            PHOTO_BLOCK_GRID,
        )
        val normalizedBlocks = normalizeVector(blockMeans)
        return PhotoSignature(
            dHash = hash,
            normalizedBlockMeans = normalizedBlocks,
        )
    }

    private fun bitmapToRawArgb(bitmap: Bitmap): RawArgbImage {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return RawArgbImage(width = width, height = height, argbPixels = pixels)
    }

    private fun toGrayscaleArray(image: RawArgbImage): IntArray {
        val count = image.width * image.height
        val out = IntArray(count)
        val pixels = image.argbPixels
        for (i in 0 until count) {
            val argb = pixels[i]
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            out[i] = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255)
        }
        return out
    }

    private fun computeBrightnessAndStdDev(gray: IntArray): PhotoStats {
        if (gray.isEmpty()) return PhotoStats(meanBrightness = 0.0, stdDev = 0.0)
        var sum = 0.0
        for (v in gray) {
            sum += v
        }
        val mean = sum / gray.size
        var sqDiff = 0.0
        for (v in gray) {
            val d = v - mean
            sqDiff += d * d
        }
        return PhotoStats(
            meanBrightness = mean,
            stdDev = sqrt(sqDiff / gray.size),
        )
    }

    private fun isDarkOrBlank(stats: PhotoStats): Boolean =
        stats.stdDev < PHOTO_MIN_STD_DEV || stats.meanBrightness < PHOTO_MIN_MEAN_BRIGHTNESS

    private fun resizeBoxInt(
        src: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int,
    ): IntArray {
        val doubles = resizeBoxDouble(src, srcWidth, srcHeight, dstWidth, dstHeight)
        return IntArray(doubles.size) { idx -> doubles[idx].roundToInt().coerceIn(0, 255) }
    }

    private fun resizeBoxDouble(
        src: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int,
    ): DoubleArray {
        if (srcWidth == dstWidth && srcHeight == dstHeight) {
            return DoubleArray(srcWidth * srcHeight) { idx -> src[idx].toDouble() }
        }
        val out = DoubleArray(dstWidth * dstHeight)
        val scaleX = srcWidth.toDouble() / dstWidth.toDouble()
        val scaleY = srcHeight.toDouble() / dstHeight.toDouble()

        for (dy in 0 until dstHeight) {
            val sy0 = dy * scaleY
            val sy1 = (dy + 1) * scaleY
            val iyStart = floor(sy0).toInt().coerceIn(0, srcHeight - 1)
            val iyEnd = (ceil(sy1).toInt() - 1).coerceIn(iyStart, srcHeight - 1)

            for (dx in 0 until dstWidth) {
                val sx0 = dx * scaleX
                val sx1 = (dx + 1) * scaleX
                val ixStart = floor(sx0).toInt().coerceIn(0, srcWidth - 1)
                val ixEnd = (ceil(sx1).toInt() - 1).coerceIn(ixStart, srcWidth - 1)

                var weightedSum = 0.0
                var weightTotal = 0.0
                for (sy in iyStart..iyEnd) {
                    val wy = (minOf(sy1, sy + 1.0) - maxOf(sy0, sy.toDouble())).coerceAtLeast(0.0)
                    if (wy <= 0.0) continue
                    val rowOffset = sy * srcWidth
                    for (sx in ixStart..ixEnd) {
                        val wx = (minOf(sx1, sx + 1.0) - maxOf(sx0, sx.toDouble())).coerceAtLeast(0.0)
                        val w = wx * wy
                        if (w > 0.0) {
                            weightedSum += src[rowOffset + sx] * w
                            weightTotal += w
                        }
                    }
                }
                out[dy * dstWidth + dx] = if (weightTotal > 0.0) weightedSum / weightTotal else 0.0
            }
        }
        return out
    }

    private fun equalizeHistogram32x32(gray32: IntArray): IntArray {
        val total = gray32.size
        if (total == 0) return gray32
        val hist = IntArray(256)
        for (v in gray32) {
            hist[v.coerceIn(0, 255)]++
        }
        val cdf = IntArray(256)
        var running = 0
        var cdfMin = 0
        for (i in 0 until 256) {
            running += hist[i]
            cdf[i] = running
            if (cdfMin == 0 && running > 0) {
                cdfMin = running
            }
        }
        val denom = (total - cdfMin).toDouble()
        if (denom <= 0.0) {
            return IntArray(total) { gray32[it].coerceIn(0, 255) }
        }
        val lut = IntArray(256) { i ->
            if (cdf[i] <= cdfMin) {
                0
            } else {
                (((cdf[i] - cdfMin) / denom) * 255.0).roundToInt().coerceIn(0, 255)
            }
        }
        return IntArray(total) { idx -> lut[gray32[idx].coerceIn(0, 255)] }
    }

    private fun normalizeVector(values: DoubleArray): DoubleArray {
        val n = values.size
        if (n == 0) return values
        var sum = 0.0
        for (v in values) {
            sum += v
        }
        val mean = sum / n
        var sq = 0.0
        for (v in values) {
            val d = v - mean
            sq += d * d
        }
        val stdDev = sqrt(sq / n)
        if (stdDev < 1e-6) {
            return DoubleArray(n) { 0.0 }
        }
        return DoubleArray(n) { i -> (values[i] - mean) / stdDev }
    }

    private fun computeBlockPearsonCorrelation(
        normA: DoubleArray,
        normB: DoubleArray,
    ): Float {
        if (normA.size != normB.size || normA.isEmpty()) return 0f
        var dot = 0.0
        var sqA = 0.0
        var sqB = 0.0
        for (i in normA.indices) {
            val a = normA[i]
            val b = normB[i]
            dot += a * b
            sqA += a * a
            sqB += b * b
        }
        if (sqA < 1e-6 || sqB < 1e-6) return 0f
        return (dot / sqrt(sqA * sqB)).coerceIn(-1.0, 1.0).toFloat()
    }
}
