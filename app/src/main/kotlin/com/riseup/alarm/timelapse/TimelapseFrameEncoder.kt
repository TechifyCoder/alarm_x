package com.riseup.alarm.timelapse

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object TimelapseFrameEncoder {
    /**
     * Converts a CameraX `YUV_420_888` [ImageProxy] to NV21, rotates it by
     * `imageInfo.rotationDegrees`, scales to the fixed even size, and writes JPEG.
     */
    fun encodeAndSave(
        imageProxy: ImageProxy,
        outputFile: File,
        targetLongSide: Int,
        lockedSize: Pair<Int, Int>?,
        jpegQuality: Int = JPEG_QUALITY,
    ): Pair<Int, Int>? {
        val nv21 = yuv420888ToNv21(imageProxy)
        val width = imageProxy.width
        val height = imageProxy.height
        val rotation = imageProxy.imageInfo.rotationDegrees

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val rawJpegOut = ByteArrayOutputStream()
        if (!yuvImage.compressToJpeg(Rect(0, 0, width, height), 90, rawJpegOut)) {
            return null
        }
        val rawBytes = rawJpegOut.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null

        val rotated = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val finalSize = lockedSize ?: computeEvenScaledSize(rotated.width, rotated.height, targetLongSide)
        val scaled = if (rotated.width != finalSize.first || rotated.height != finalSize.second) {
            Bitmap.createScaledBitmap(rotated, finalSize.first, finalSize.second, true).also {
                if (it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }

        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(10, 100), fos)
        }
        scaled.recycle()
        return finalSize
    }

    private fun yuv420888ToNv21(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 2
        val nv21 = ByteArray(ySize + uvSize)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        var pos = 0
        for (row in 0 until height) {
            val rowOffset = row * yRowStride
            if (yPixelStride == 1) {
                yBuffer.position(rowOffset)
                yBuffer.get(nv21, pos, width)
                pos += width
            } else {
                for (col in 0 until width) {
                    nv21[pos++] = yBuffer.get(rowOffset + col * yPixelStride)
                }
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        val vBuffer = vPlane.buffer
        val uBuffer = uPlane.buffer
        val vRowStride = vPlane.rowStride
        val uRowStride = uPlane.rowStride
        val vPixelStride = vPlane.pixelStride
        val uPixelStride = uPlane.pixelStride

        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                val vIndex = row * vRowStride + col * vPixelStride
                val uIndex = row * uRowStride + col * uPixelStride
                nv21[pos++] = vBuffer.get(vIndex)
                nv21[pos++] = uBuffer.get(uIndex)
            }
        }
        return nv21
    }
}
