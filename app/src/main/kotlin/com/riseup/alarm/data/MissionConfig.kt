package com.riseup.alarm.data

import android.util.Log
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

const val ERROR_MISSIONS_DECODE = "E_MISSIONS_DECODE"
private const val MISSIONS_LOG_TAG = "RiseupMissions"

val MATHS_COUNT_RANGE: IntRange = 1..10
val SQUATS_REPS_RANGE: IntRange = 5..30
val RUNNING_TARGET_METERS: Set<Int> = setOf(25, 50, 100, 200)
val RUNNING_TARGET_STEPS: Set<Int> = setOf(80, 150, 300)
const val QR_LABEL_MAX_LENGTH: Int = 30
const val QR_DEFAULT_LABEL: String = "QR code"
const val PHOTO_LABEL_MAX_LENGTH: Int = 30
const val PHOTO_DEFAULT_LABEL: String = "Place"

@Serializable
enum class MathsDifficulty {
    EASY,
    MEDIUM,
    HARD,
    EXTREME,
}

@Serializable
enum class RunningMode {
    STRAIGHT,
    SPOT,
}

@Serializable
sealed class MissionConfig {
    @Serializable
    @SerialName("maths")
    data class Maths(
        val difficulty: MathsDifficulty,
        val count: Int,
    ) : MissionConfig()

    @Serializable
    @SerialName("squats")
    data class Squats(
        val reps: Int,
    ) : MissionConfig()

    @Serializable
    @SerialName("running")
    data class Running(
        val mode: RunningMode,
        val targetMeters: Int,
        val targetSteps: Int,
    ) : MissionConfig()

    @Serializable
    @SerialName("qr")
    data class Qr(
        val label: String,
        val codeHash: String,
    ) : MissionConfig()

    @Serializable
    @SerialName("photo")
    data class Photo(
        val label: String,
        val photoId: String,
    ) : MissionConfig()
}

private val missionsJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}

private fun defaultMissionDecodeLogger(code: String) {
    try {
        Log.e(MISSIONS_LOG_TAG, code)
    } catch (_: Throwable) {
        System.err.println("$MISSIONS_LOG_TAG: $code")
    }
}

fun encodeMissions(missions: List<MissionConfig>): String =
    missionsJsonCodec.encodeToString(missions)

fun decodeMissions(
    json: String,
    logError: (String) -> Unit = ::defaultMissionDecodeLogger,
): List<MissionConfig> {
    if (json.isBlank()) {
        logError(ERROR_MISSIONS_DECODE)
        return emptyList()
    }
    return try {
        missionsJsonCodec.decodeFromString<List<MissionConfig>>(json)
    } catch (_: SerializationException) {
        logError(ERROR_MISSIONS_DECODE)
        emptyList()
    } catch (_: IllegalArgumentException) {
        logError(ERROR_MISSIONS_DECODE)
        emptyList()
    }
}
