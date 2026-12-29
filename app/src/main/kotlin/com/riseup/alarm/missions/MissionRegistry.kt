package com.riseup.alarm.missions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.PHOTO_DEFAULT_LABEL
import com.riseup.alarm.data.QR_DEFAULT_LABEL
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.diag.AppLog

const val ERROR_MISSION_FALLBACK = "E_MISSION_FALLBACK"
private const val REGISTRY_LOG_TAG = "MissionRegistry"

val RELAPSE_MISSIONS: List<MissionConfig> = listOf(
    MissionConfig.Maths(difficulty = MathsDifficulty.EASY, count = 3),
)

val SELF_TEST_MISSIONS: List<MissionConfig> = listOf(
    MissionConfig.Maths(difficulty = MathsDifficulty.EASY, count = 1),
)

typealias MissionRunner = @Composable (
    config: MissionConfig,
    startProgressJson: String,
    onProgress: (String) -> Unit,
    onComplete: () -> Unit,
) -> Unit

fun resolveMissionConfigOrFallback(
    config: MissionConfig,
    logError: (String) -> Unit = { code -> AppLog.log("E", REGISTRY_LOG_TAG, code) },
): MissionConfig.Maths = when (config) {
    is MissionConfig.Maths -> config
    is MissionConfig.Squats,
    is MissionConfig.Running,
    -> {
        logError(ERROR_MISSION_FALLBACK)
        MissionConfig.Maths(difficulty = MathsDifficulty.EASY, count = 3)
    }
    is MissionConfig.Qr -> {
        logError(ERROR_MISSION_FALLBACK)
        QR_FALLBACK_MATHS_CONFIG
    }
    is MissionConfig.Photo -> {
        logError(ERROR_MISSION_FALLBACK)
        PHOTO_FALLBACK_MATHS_CONFIG
    }
}

object MissionRegistry {
    private val mathsRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val isFallback = config !is MissionConfig.Maths
        val resolved = if (config is MissionConfig.Maths) {
            config
        } else {
            MissionConfig.Maths(difficulty = MathsDifficulty.EASY, count = 3)
        }
        LaunchedEffect(config) {
            if (isFallback) {
                AppLog.log("E", REGISTRY_LOG_TAG, ERROR_MISSION_FALLBACK)
            }
        }
        MathsMissionRunner(
            config = resolved,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    private val squatsRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val squatsConfig = config as? MissionConfig.Squats
            ?: MissionConfig.Squats(reps = 5)
        SquatsMissionRunner(
            config = squatsConfig,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    private val spotRunningRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val runningConfig = config as? MissionConfig.Running
            ?: MissionConfig.Running(mode = RunningMode.SPOT, targetMeters = 50, targetSteps = 80)
        SpotRunningMissionRunner(
            config = runningConfig,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    private val straightRunningRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val runningConfig = config as? MissionConfig.Running
            ?: MissionConfig.Running(mode = RunningMode.STRAIGHT, targetMeters = 50, targetSteps = 80)
        StraightRunningMissionRunner(
            config = runningConfig,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    private val qrRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val qrConfig = config as? MissionConfig.Qr
            ?: MissionConfig.Qr(label = QR_DEFAULT_LABEL, codeHash = "")
        QrMissionRunner(
            config = qrConfig,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    private val photoRunner: MissionRunner = { config, startProgressJson, onProgress, onComplete ->
        val photoConfig = config as? MissionConfig.Photo
            ?: MissionConfig.Photo(label = PHOTO_DEFAULT_LABEL, photoId = "")
        PhotoMissionRunner(
            config = photoConfig,
            startProgressJson = startProgressJson,
            onProgress = onProgress,
            onComplete = onComplete,
        )
    }

    fun runnerFor(config: MissionConfig): MissionRunner = when (config) {
        is MissionConfig.Maths -> mathsRunner
        is MissionConfig.Squats -> squatsRunner
        is MissionConfig.Running -> when (config.mode) {
            RunningMode.SPOT -> spotRunningRunner
            RunningMode.STRAIGHT -> straightRunningRunner
        }
        is MissionConfig.Qr -> qrRunner
        is MissionConfig.Photo -> photoRunner
    }
}
