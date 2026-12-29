package com.riseup.alarm.diag

import java.io.File
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test

@Serializable
data class TestVersionEntry(
    val versionName: String,
    val versionCode: Int,
    val date: String? = null,
    val summary: String,
    val added: List<String>,
    val changed: List<String>,
    val fixed: List<String>,
    val knownLimits: List<String>,
)

class VersionHistorySyncTest {

    private val strictJson = Json { ignoreUnknownKeys = false }
    private val validTags = listOf("[verified]", "[partial]", "[not found]")

    @Test
    fun versionHistoryAndChangelog_areStrictlySyncedAndValid() {
        val repoRoot = resolveRepoRoot()
        val jsonText = File(repoRoot, "app/src/main/assets/version_history.json").readText()
        val changelogText = File(repoRoot, "CHANGELOG.md").readText()
        val gradleText = File(repoRoot, "app/build.gradle.kts").readText()

        val gradleVersionCode = Regex("""versionCode\s*=\s*(\d+)""")
            .find(gradleText)?.groupValues?.get(1)?.toInt()
            ?: error("Could not read versionCode from app/build.gradle.kts")
        val gradleVersionName = Regex("""versionName\s*=\s*"([^"]+)"""")
            .find(gradleText)?.groupValues?.get(1)
            ?: error("Could not read versionName from app/build.gradle.kts")

        val errors = validateVersionHistory(
            jsonText = jsonText,
            changelogText = changelogText,
            buildVersionName = gradleVersionName,
            buildVersionCode = gradleVersionCode,
            today = LocalDate.now(),
        )
        assertTrue("Version history sync errors:\n${errors.joinToString("\n")}", errors.isEmpty())
    }

    @Test
    fun validateVersionHistory_rejectsBrokenCopies() {
        val validChangelog = "## [0.2.1] - 2026-12-21\n"
        val today = LocalDate.of(2026, 12, 21)

        val missingFieldJson = """[{"versionName":"0.2.1","versionCode":23,"summary":"Test."}]"""
        val missingFieldErrors = validateVersionHistory(missingFieldJson, validChangelog, "0.2.1", 23, today)
        assertTrue(missingFieldErrors.any { it.contains("JSON parse failed") })
        println("Broken missing-field failure: ${missingFieldErrors.first()}")

        val wrongOrderJson = """
            [
              {"versionName":"0.2.0","versionCode":22,"date":"2026-12-16","summary":"A.","added":["[verified] a"],"changed":[],"fixed":[],"knownLimits":[]},
              {"versionName":"0.2.1","versionCode":23,"date":"2026-12-21","summary":"B.","added":["[verified] b"],"changed":[],"fixed":[],"knownLimits":[]}
            ]
        """.trimIndent()
        val wrongOrderErrors = validateVersionHistory(
            wrongOrderJson,
            "## [0.2.0] - 2026-12-16\n## [0.2.1] - 2026-12-21\n",
            "0.2.1",
            23,
            today,
        )
        assertTrue(wrongOrderErrors.any { it.contains("strictly decreasing") })
        println("Broken wrong-order failure: ${wrongOrderErrors.first { it.contains("strictly decreasing") }}")

        val badTagJson = """
            [
              {"versionName":"0.2.1","versionCode":23,"date":"2026-12-21","summary":"A.","added":["[guess] nope"],"changed":[],"fixed":[],"knownLimits":[]}
            ]
        """.trimIndent()
        val badTagErrors = validateVersionHistory(badTagJson, validChangelog, "0.2.1", 23, today)
        assertTrue(badTagErrors.any { it.contains("invalid tag") })
        println("Broken bad-tag failure: ${badTagErrors.first { it.contains("invalid tag") }}")
    }

    private fun validateVersionHistory(
        jsonText: String,
        changelogText: String,
        buildVersionName: String,
        buildVersionCode: Int,
        today: LocalDate,
    ): List<String> {
        val errors = mutableListOf<String>()
        val entries = try {
            strictJson.decodeFromString<List<TestVersionEntry>>(jsonText)
        } catch (e: Exception) {
            return listOf("JSON parse failed: ${e.message}")
        }
        if (entries.isEmpty()) {
            return listOf("version_history.json is empty")
        }

        // (b) unique and strictly decreasing versionCode
        val seenCodes = mutableSetOf<Int>()
        for (i in entries.indices) {
            val entry = entries[i]
            if (!seenCodes.add(entry.versionCode)) {
                errors.add("Duplicate versionCode ${entry.versionCode}")
            }
            if (i > 0 && entry.versionCode >= entries[i - 1].versionCode) {
                errors.add(
                    "versionCode not strictly decreasing: ${entries[i - 1].versionCode} -> ${entry.versionCode}",
                )
            }
            // (c) versionName mapping
            val expectedName = expectedVersionName(entry.versionCode)
            if (entry.versionName != expectedName) {
                errors.add(
                    "versionCode ${entry.versionCode} expected versionName $expectedName, got ${entry.versionName}",
                )
            }
            // (g) summary <= 120 chars
            if (entry.summary.length > 120) {
                errors.add("Summary too long (${entry.summary.length} > 120) for ${entry.versionName}")
            }
            // (f) every bullet starts with one of the three tags
            val allBullets = entry.added + entry.changed + entry.fixed + entry.knownLimits
            for (bullet in allBullets) {
                if (validTags.none { tag -> bullet.startsWith(tag) }) {
                    errors.add("Bullet has invalid tag in ${entry.versionName}: $bullet")
                }
            }
            // (h) no future date
            val dateText = entry.date
            if (dateText != null) {
                val parsed = runCatching { LocalDate.parse(dateText) }.getOrNull()
                if (parsed == null) {
                    errors.add("Invalid date format '$dateText' in ${entry.versionName}")
                } else if (parsed.isAfter(today)) {
                    errors.add("Future date '$dateText' in ${entry.versionName}")
                }
            }
        }

        // (d) first entry matches app/build.gradle.kts
        val head = entries.first()
        if (head.versionName != buildVersionName || head.versionCode != buildVersionCode) {
            errors.add(
                "Top entry (${head.versionName} / ${head.versionCode}) != build ($buildVersionName / $buildVersionCode)",
            )
        }

        // (e) CHANGELOG.md heading parity
        val changelogVersions = Regex("""^## \[([^\]]+)\] - """, RegexOption.MULTILINE)
            .findAll(changelogText)
            .map { it.groupValues[1] }
            .toList()
        val jsonVersions = entries.map { it.versionName }
        for (v in changelogVersions) {
            if (v !in jsonVersions) errors.add("CHANGELOG heading $v missing from version_history.json")
        }
        for (v in jsonVersions) {
            if (v !in changelogVersions) errors.add("JSON entry $v missing from CHANGELOG.md")
        }
        return errors
    }

    private fun expectedVersionName(code: Int): String = when (code) {
        in 1..21 -> "0.1.$code"
        22 -> "0.2.0"
        in 23..34 -> "0.2.${code - 22}"
        35 -> "0.3.0"
        36 -> "0.3.1"
        37 -> "0.3.2"
        38 -> "0.3.3"
        39 -> "0.3.4"
        40 -> "0.3.5"
        41 -> "0.3.6"
        else -> error("Unmapped versionCode: $code")
    }

    private fun resolveRepoRoot(): File {
        val cwd = File(".").canonicalFile
        return when {
            File(cwd, "app/src/main/assets/version_history.json").exists() -> cwd
            File(cwd.parentFile, "app/src/main/assets/version_history.json").exists() -> cwd.parentFile
            else -> error("Could not locate repo root from $cwd")
        }
    }
}
