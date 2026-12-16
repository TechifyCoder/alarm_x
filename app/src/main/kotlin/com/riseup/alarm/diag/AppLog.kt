package com.riseup.alarm.diag

import android.util.Log
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Thread-safe local ring-buffer logger storing the last [MAX_LINES] entries in filesDir/applog.txt.
 * Never log personal data.
 */
object AppLog {
    const val LOG_FILE_NAME = "applog.txt"
    const val MAX_LINES = 500
    const val DIAGNOSTICS_LINE_LIMIT = 200

    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")

    private val lock = Any()
    private val buffer = ArrayDeque<String>(MAX_LINES)
    private var logFile: File? = null
    private var clockMillis: () -> Long = System::currentTimeMillis
    private var zoneIdProvider: () -> ZoneId = ZoneId::systemDefault
    private var mirrorToLogcat: Boolean = true

    fun init(
        filesDir: File,
        clockMillis: () -> Long = System::currentTimeMillis,
        zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
        mirrorToLogcat: Boolean = true,
    ) {
        synchronized(lock) {
            filesDir.mkdirs()
            val file = File(filesDir, LOG_FILE_NAME)
            this.logFile = file
            this.clockMillis = clockMillis
            this.zoneIdProvider = zoneIdProvider
            this.mirrorToLogcat = mirrorToLogcat
            buffer.clear()
            if (file.exists()) {
                val existing = runCatching { file.readLines() }.getOrDefault(emptyList())
                val trimmed = if (existing.size > MAX_LINES) {
                    existing.takeLast(MAX_LINES)
                } else {
                    existing
                }
                buffer.addAll(trimmed)
                if (existing.size > MAX_LINES) {
                    writeBufferLocked(file)
                }
            }
        }
    }

    fun log(level: String, tag: String, msg: String) {
        val cleanLevel = level.trim().ifEmpty { "I" }.uppercase()
        val cleanTag = tag.replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { "Riseup" }
        val cleanMsg = msg.replace('\n', ' ').replace('\r', ' ')

        val formattedLine: String
        synchronized(lock) {
            val timestamp = Instant.ofEpochMilli(clockMillis())
                .atZone(zoneIdProvider())
                .format(timestampFormatter)
            formattedLine = "$timestamp $cleanLevel/$cleanTag $cleanMsg"
            buffer.addLast(formattedLine)
            while (buffer.size > MAX_LINES) {
                buffer.removeFirst()
            }
            logFile?.let(::writeBufferLocked)
        }

        if (mirrorToLogcat) {
            try {
                val priority = when (cleanLevel) {
                    "E" -> Log.ERROR
                    "W" -> Log.WARN
                    "D" -> Log.DEBUG
                    "V" -> Log.VERBOSE
                    else -> Log.INFO
                }
                Log.println(priority, cleanTag, cleanMsg)
            } catch (_: Throwable) {
                // Ignore when android.util.Log is unmocked in pure JVM unit tests.
            }
        }
    }

    fun lastLines(n: Int): List<String> {
        if (n <= 0) return emptyList()
        synchronized(lock) {
            val count = minOf(n, buffer.size)
            return if (count == 0) emptyList() else buffer.toList().takeLast(count)
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            logFile?.let { file ->
                runCatching { file.writeText("") }
            }
        }
    }

    private fun writeBufferLocked(file: File) {
        val content = if (buffer.isEmpty()) "" else buffer.joinToString(separator = "\n", postfix = "\n")
        val tempFile = File(file.parentFile, "$LOG_FILE_NAME.tmp")
        val wroteAtomically = runCatching {
            tempFile.writeText(content)
            if (tempFile.renameTo(file)) {
                true
            } else {
                file.delete()
                tempFile.renameTo(file)
            }
        }.getOrDefault(false)
        if (!wroteAtomically) {
            runCatching { file.writeText(content) }
            runCatching { tempFile.delete() }
        }
    }
}
