package com.riseup.alarm.missions

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.decodeMissions
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

const val PHOTO_STORAGE_ROOT_DIR = "missions"
const val PHOTO_FOLDER_PREFIX = "photo_"
const val PHOTO_REF1_FILENAME = "ref1.jpg"
const val PHOTO_REF2_FILENAME = "ref2.jpg"
const val PHOTO_MAX_LONG_SIDE_PX = 320
const val PHOTO_JPEG_QUALITY = 80

object PhotoStorage {

    fun newPhotoId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

    fun sanitizePhotoId(photoId: String): String =
        photoId.replace(Regex("[^A-Za-z0-9_-]"), "")

    fun photoFolder(filesDir: File, photoId: String): File {
        val safeId = sanitizePhotoId(photoId)
        return File(File(filesDir, PHOTO_STORAGE_ROOT_DIR), "$PHOTO_FOLDER_PREFIX$safeId")
    }

    fun ref1File(filesDir: File, photoId: String): File =
        File(photoFolder(filesDir, photoId), PHOTO_REF1_FILENAME)

    fun ref2File(filesDir: File, photoId: String): File =
        File(photoFolder(filesDir, photoId), PHOTO_REF2_FILENAME)

    fun scaleLongSide(bitmap: Bitmap, targetLongSide: Int = PHOTO_MAX_LONG_SIDE_PX): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val longSide = maxOf(width, height)
        if (longSide <= 0 || longSide == targetLongSide) return bitmap
        val ratio = targetLongSide.toFloat() / longSide.toFloat()
        val dstW = (width * ratio).roundToInt().coerceAtLeast(1)
        val dstH = (height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, dstW, dstH, true)
    }

    fun saveReferencePhotos(
        filesDir: File,
        photoId: String,
        ref1: Bitmap,
        ref2: Bitmap,
    ): Boolean {
        val safeId = sanitizePhotoId(photoId)
        if (safeId.isBlank()) return false
        val dir = photoFolder(filesDir, safeId)
        if (!dir.exists() && !dir.mkdirs()) return false

        val ok1 = writeScaledJpeg(ref1, File(dir, PHOTO_REF1_FILENAME))
        val ok2 = writeScaledJpeg(ref2, File(dir, PHOTO_REF2_FILENAME))
        if (!ok1 || !ok2) {
            dir.deleteRecursively()
            return false
        }
        return true
    }

    fun loadReferencePhotos(filesDir: File, photoId: String): List<Bitmap> {
        val safeId = sanitizePhotoId(photoId)
        if (safeId.isBlank()) return emptyList()
        val dir = photoFolder(filesDir, safeId)
        return listOfNotNull(
            decodeBitmapSafe(File(dir, PHOTO_REF1_FILENAME)),
            decodeBitmapSafe(File(dir, PHOTO_REF2_FILENAME)),
        )
    }

    fun deletePhotoFolder(filesDir: File, photoId: String): Boolean {
        val safeId = sanitizePhotoId(photoId)
        if (safeId.isBlank()) return false
        val dir = photoFolder(filesDir, safeId)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    fun collectReferencedPhotoIds(alarms: List<Alarm>): Set<String> = buildSet {
        for (alarm in alarms) {
            decodeMissions(alarm.missionsJson)
                .filterIsInstance<MissionConfig.Photo>()
                .forEach { photo ->
                    val safeId = sanitizePhotoId(photo.photoId)
                    if (safeId.isNotBlank()) add(safeId)
                }
        }
    }

    fun pruneUnreferencedPhotoFolders(
        filesDir: File,
        referencedPhotoIds: Set<String>,
    ): Int {
        val root = File(filesDir, PHOTO_STORAGE_ROOT_DIR)
        if (!root.exists() || !root.isDirectory) return 0
        val children = root.listFiles() ?: return 0
        var deletedCount = 0
        for (child in children) {
            if (!child.isDirectory || !child.name.startsWith(PHOTO_FOLDER_PREFIX)) continue
            val id = child.name.removePrefix(PHOTO_FOLDER_PREFIX)
            if (id !in referencedPhotoIds) {
                if (child.deleteRecursively()) {
                    deletedCount++
                }
            }
        }
        return deletedCount
    }

    private fun writeScaledJpeg(source: Bitmap, outFile: File): Boolean = runCatching {
        val scaled = scaleLongSide(source, PHOTO_MAX_LONG_SIDE_PX)
        try {
            FileOutputStream(outFile).use { stream ->
                check(scaled.compress(Bitmap.CompressFormat.JPEG, PHOTO_JPEG_QUALITY, stream))
            }
        } finally {
            if (scaled !== source && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
        true
    }.getOrDefault(false)

    private fun decodeBitmapSafe(file: File): Bitmap? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            BitmapFactory.decodeFile(file.absolutePath)
        }.getOrNull()
    }
}
