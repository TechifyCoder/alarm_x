package com.riseup.alarm.diag

import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogTest {

    @Test
    fun log_formatsTimestampLevelTagMessage() {
        val tempDir = Files.createTempDirectory("riseup_applog_fmt").toFile()
        try {
            val fixedInstant = Instant.parse("2026-11-16T07:49:00.123Z").toEpochMilli()
            AppLog.init(
                filesDir = tempDir,
                clockMillis = { fixedInstant },
                zoneIdProvider = { ZoneId.of("Asia/Kolkata") },
                mirrorToLogcat = false,
            )
            AppLog.log("I", "Tag", "message")

            val lines = AppLog.lastLines(10)
            assertEquals(listOf("2026-11-16T13:19:00.123+05:30 I/Tag message"), lines)
            assertEquals(lines, File(tempDir, AppLog.LOG_FILE_NAME).readLines())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun ringBuffer_capsAt500LinesAfter1000Writes() {
        val tempDir = Files.createTempDirectory("riseup_applog_cap").toFile()
        try {
            var tick = Instant.parse("2026-11-16T00:00:00.000Z").toEpochMilli()
            AppLog.init(
                filesDir = tempDir,
                clockMillis = { tick++ },
                zoneIdProvider = { ZoneId.of("UTC") },
                mirrorToLogcat = false,
            )
            for (i in 1..1000) {
                AppLog.log("I", "Load", "entry-$i")
            }

            val retained = AppLog.lastLines(600)
            assertEquals(500, retained.size)
            assertTrue(retained.first().endsWith("I/Load entry-501"))
            assertTrue(retained.last().endsWith("I/Load entry-1000"))

            val fileLines = File(tempDir, AppLog.LOG_FILE_NAME).readLines()
            assertEquals(500, fileLines.size)
            assertEquals(retained, fileLines)

            // Re-initialize from disk and confirm cap holds.
            AppLog.init(
                filesDir = tempDir,
                clockMillis = { tick },
                zoneIdProvider = { ZoneId.of("UTC") },
                mirrorToLogcat = false,
            )
            assertEquals(500, AppLog.lastLines(600).size)

            AppLog.clear()
            assertTrue(AppLog.lastLines(10).isEmpty())
            assertTrue(File(tempDir, AppLog.LOG_FILE_NAME).readText().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
