package com.riseup.alarm.ui.edit

import com.riseup.alarm.AppConfig
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import com.riseup.alarm.data.decodeMissions
import com.riseup.alarm.data.encodeMissions
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val WEEKDAYS_MASK = 0b0011111
const val EVERY_DAY_MASK = 0b1111111
const val ONCE_MASK = 0

@Serializable
data class AlarmDraft(
    val id: Long = 0L,
    val hour: Int,
    val minute: Int,
    val repeatDaysMask: Int = ONCE_MASK,
    val label: String = "",
    val enabled: Boolean = true,
    val missions: List<MissionConfig>,
    val prepMinutes: Int = AppConfig.PREP_DEFAULT_MINUTES,
    val awakeMonitorEnabled: Boolean = true,
    val ringtoneUri: String? = null,
    val rampVolume: Boolean = true,
    val vibrate: Boolean = true,
    val createdAt: Long = 0L,
    val extraLoudEnabled: Boolean = true,
    val extraLoudAfterSec: Int = 40,
    val labelVoiceEnabled: Boolean = false,
    val autoDismissMin: Int = 0,
    val rampSeconds: Int = 30,
    val missionTimeoutSec: Int = 40,
    val muteDuringMission: Boolean = false,
    val maxMuteCount: Int = 0,
    val snoozeEnabled: Boolean = false,
    val snoozeMinutes: Int = 5,
    val snoozeLimit: Int = 3,
    val preRingLockMin: Int = 0,
    val wakeUpCheckEnabled: Boolean = false,
    val wakeUpCheckWaitMin: Int = 5,
    val timelapseEnabled: Boolean = false,
    val timelapseMinutes: Int = AppConfig.TL_MIN_DEFAULT,
) {
    fun toAlarm(createdAtFallback: Long): Alarm = Alarm(
        id = id,
        hour = hour,
        minute = minute,
        repeatDaysMask = repeatDaysMask,
        label = label,
        enabled = enabled,
        missionsJson = encodeMissions(missions),
        prepMinutes = prepMinutes,
        awakeMonitorEnabled = awakeMonitorEnabled,
        ringtoneUri = ringtoneUri,
        rampVolume = rampVolume,
        vibrate = vibrate,
        createdAt = if (id > 0L) createdAt else createdAtFallback,
        extraLoudEnabled = extraLoudEnabled,
        extraLoudAfterSec = extraLoudAfterSec,
        labelVoiceEnabled = labelVoiceEnabled,
        autoDismissMin = autoDismissMin,
        rampSeconds = rampSeconds,
        missionTimeoutSec = missionTimeoutSec,
        muteDuringMission = muteDuringMission,
        maxMuteCount = maxMuteCount,
        snoozeEnabled = snoozeEnabled,
        snoozeMinutes = snoozeMinutes,
        snoozeLimit = snoozeLimit,
        preRingLockMin = preRingLockMin,
        wakeUpCheckEnabled = wakeUpCheckEnabled,
        wakeUpCheckWaitMin = wakeUpCheckWaitMin,
        timelapseEnabled = timelapseEnabled,
        timelapseMinutes = timelapseMinutes,
    )
}

fun createDefaultDraft(nowMillis: Long, zoneId: ZoneId): AlarmDraft {
    val nextHour = (Instant.ofEpochMilli(nowMillis).atZone(zoneId).hour + 1) % 24
    return AlarmDraft(
        id = 0L,
        hour = nextHour,
        minute = 0,
        repeatDaysMask = ONCE_MASK,
        label = "",
        enabled = true,
        missions = listOf(MissionConfig.Maths(difficulty = MathsDifficulty.MEDIUM, count = 3)),
        prepMinutes = AppConfig.PREP_DEFAULT_MINUTES,
        awakeMonitorEnabled = true,
        ringtoneUri = null,
        rampVolume = true,
        vibrate = true,
        createdAt = 0L,
    )
}

fun Alarm.toDraft(): AlarmDraft = AlarmDraft(
    id = id,
    hour = hour,
    minute = minute,
    repeatDaysMask = repeatDaysMask,
    label = label,
    enabled = enabled,
    missions = decodeMissions(missionsJson),
    prepMinutes = prepMinutes,
    awakeMonitorEnabled = awakeMonitorEnabled,
    ringtoneUri = ringtoneUri,
    rampVolume = rampVolume,
    vibrate = vibrate,
    createdAt = createdAt,
    extraLoudEnabled = extraLoudEnabled,
    extraLoudAfterSec = extraLoudAfterSec,
    labelVoiceEnabled = labelVoiceEnabled,
    autoDismissMin = autoDismissMin,
    rampSeconds = rampSeconds,
    missionTimeoutSec = missionTimeoutSec,
    muteDuringMission = muteDuringMission,
    maxMuteCount = maxMuteCount,
    snoozeEnabled = snoozeEnabled,
    snoozeMinutes = snoozeMinutes,
    snoozeLimit = snoozeLimit,
    preRingLockMin = preRingLockMin,
    wakeUpCheckEnabled = wakeUpCheckEnabled,
    wakeUpCheckWaitMin = wakeUpCheckWaitMin,
    timelapseEnabled = timelapseEnabled,
    timelapseMinutes = timelapseMinutes,
)

private val draftJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeDraft(draft: AlarmDraft): String = draftJsonCodec.encodeToString(draft)

fun decodeDraft(json: String): AlarmDraft? = runCatching {
    draftJsonCodec.decodeFromString<AlarmDraft>(json)
}.getOrNull()

fun formatMissionSummary(mission: MissionConfig): String = when (mission) {
    is MissionConfig.Maths -> {
        val diff = when (mission.difficulty) {
            MathsDifficulty.EASY -> "Easy"
            MathsDifficulty.MEDIUM -> "Medium"
            MathsDifficulty.HARD -> "Hard"
            MathsDifficulty.EXTREME -> "Extreme"
        }
        val noun = if (mission.count == 1) "problem" else "problems"
        "Maths, $diff, ${mission.count} $noun"
    }
    is MissionConfig.Squats -> "Squats, ${mission.reps} reps"
    is MissionConfig.Running -> when (mission.mode) {
        RunningMode.STRAIGHT -> "Running, ${mission.targetMeters} m straight"
        RunningMode.SPOT -> "Running, ${mission.targetSteps} steps on the spot"
    }
    is MissionConfig.Qr -> "QR code, ${mission.label}"
    is MissionConfig.Photo -> "Photo, ${mission.label}"
}
