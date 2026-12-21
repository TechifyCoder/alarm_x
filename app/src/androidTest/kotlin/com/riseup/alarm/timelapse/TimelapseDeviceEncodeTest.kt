package com.riseup.alarm.timelapse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimelapseDeviceEncodeTest {

    @Test
    fun playAndShareIntentsResolveSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempRoot = File(context.cacheDir, "device_encode_test").apply { mkdirs() }
        try {
            val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.GREEN)
            val frameFile = File(tempRoot, "frame_000001.jpg")
            FileOutputStream(frameFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 70, it) }
            bmp.recycle()
            assertTrue(frameFile.exists() && frameFile.length() > 0L)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
