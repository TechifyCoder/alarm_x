package com.riseup.alarm.data

import com.riseup.alarm.AppConfig

const val MAX_ALARM_LABEL_LENGTH = 40
const val NON_TIMELAPSE_PREP_MAX_MINUTES = 20

val EXTRA_LOUD_AFTER_SEC_RANGE = 20..120
val RAMP_SECONDS_RANGE = 15..600
val MISSION_TIMEOUT_SEC_RANGE = 20..120
val AUTO_DISMISS_MIN_RANGE = 0..30
val MAX_MUTE_COUNT_RANGE = 0..5
val SNOOZE_MINUTES_RANGE = 1..30
val SNOOZE_LIMIT_RANGE = 0..10
val PRE_RING_LOCK_OPTIONS: List<Int> = listOf(0, 5, 10, 30, 60, 120, 300, 600)
val WAKE_UP_CHECK_WAIT_OPTIONS: List<Int> = listOf(3, 5, 10)
val TIMELAPSE_MINUTES_RANGE = AppConfig.TL_MIN_MINUTES..AppConfig.TL_MAX_MINUTES

enum class AlarmValidationError(val code: String, val message: String) {
    E_TIME_RANGE("E_TIME_RANGE", "Time is not valid."),
    E_LABEL_TOO_LONG("E_LABEL_TOO_LONG", "Label must be 40 characters or fewer."),
    E_NO_MISSION("E_NO_MISSION", "Add at least one mission."),
    E_TOO_MANY_MISSIONS("E_TOO_MANY_MISSIONS", "You can add up to 3 missions."),
    E_PREP_RANGE("E_PREP_RANGE", "Prep time must be 0 to 20 minutes."),
    E_PREP_RANGE_TL("E_PREP_RANGE_TL", "Prep time must be 10 to 30 minutes."),
    E_MISSION_PARAM("E_MISSION_PARAM", "A mission setting is out of range."),
    E_EXTRA_LOUD_RANGE("E_EXTRA_LOUD_RANGE", "Extra loud time must be 20 to 120 seconds."),
    E_RAMP_RANGE("E_RAMP_RANGE", "Volume ramp must be 15 to 600 seconds."),
    E_MISSION_TIMEOUT_RANGE("E_MISSION_TIMEOUT_RANGE", "Mission time limit must be 20 to 120 seconds."),
    E_AUTO_DISMISS_RANGE("E_AUTO_DISMISS_RANGE", "Auto stop must be 0 to 30 minutes."),
    E_MUTE_LIMIT_RANGE("E_MUTE_LIMIT_RANGE", "Mute limit must be 0 to 5."),
    E_SNOOZE_RANGE("E_SNOOZE_RANGE", "Snooze must be 1 to 30 minutes."),
    E_SNOOZE_LIMIT_RANGE("E_SNOOZE_LIMIT_RANGE", "Snooze limit must be 0 to 10."),
    E_LOCK_VALUE("E_LOCK_VALUE", "Lock time is not valid."),
    E_WAKE_WAIT("E_WAKE_WAIT", "Wake Up Check wait must be 3, 5 or 10 minutes."),
    E_TL_RANGE("E_TL_RANGE", "Timelapse must be 30 to 240 minutes."),
    E_QR_MISSING("E_QR_MISSING", "Scan your code first."),
    E_QR_LABEL("E_QR_LABEL", "Label must be 30 characters or fewer."),
    E_PHOTO_MISSING("E_PHOTO_MISSING", "Take your place photos first."),
    E_PHOTO_LABEL("E_PHOTO_LABEL", "Label must be 30 characters or fewer."),
}

fun validateAlarm(alarm: Alarm): AlarmValidationError? {
    if (alarm.hour !in 0..23 || alarm.minute !in 0..59) {
        return AlarmValidationError.E_TIME_RANGE
    }
    if (alarm.label.length > MAX_ALARM_LABEL_LENGTH) {
        return AlarmValidationError.E_LABEL_TOO_LONG
    }

    val missions = decodeMissions(alarm.missionsJson)
    if (missions.isEmpty()) {
        return AlarmValidationError.E_NO_MISSION
    }
    if (missions.size > AppConfig.MAX_MISSIONS) {
        return AlarmValidationError.E_TOO_MANY_MISSIONS
    }
    if (alarm.timelapseEnabled) {
        if (alarm.prepMinutes !in AppConfig.TL_PREP_MIN..AppConfig.PREP_MAX_MINUTES) {
            return AlarmValidationError.E_PREP_RANGE_TL
        }
    } else if (alarm.prepMinutes !in 0..NON_TIMELAPSE_PREP_MAX_MINUTES) {
        return AlarmValidationError.E_PREP_RANGE
    }

    for (mission in missions) {
        when (mission) {
            is MissionConfig.Maths -> if (mission.count !in MATHS_COUNT_RANGE) {
                return AlarmValidationError.E_MISSION_PARAM
            }
            is MissionConfig.Squats -> if (mission.reps !in SQUATS_REPS_RANGE) {
                return AlarmValidationError.E_MISSION_PARAM
            }
            is MissionConfig.Running -> if (
                mission.targetMeters !in RUNNING_TARGET_METERS ||
                mission.targetSteps !in RUNNING_TARGET_STEPS
            ) {
                return AlarmValidationError.E_MISSION_PARAM
            }
            is MissionConfig.Qr -> {
                if (mission.codeHash.isBlank()) {
                    return AlarmValidationError.E_QR_MISSING
                }
                if (mission.label.length > QR_LABEL_MAX_LENGTH) {
                    return AlarmValidationError.E_QR_LABEL
                }
            }
            is MissionConfig.Photo -> {
                if (mission.photoId.isBlank()) {
                    return AlarmValidationError.E_PHOTO_MISSING
                }
                if (mission.label.length > PHOTO_LABEL_MAX_LENGTH) {
                    return AlarmValidationError.E_PHOTO_LABEL
                }
            }
        }
    }

    if (alarm.extraLoudAfterSec !in EXTRA_LOUD_AFTER_SEC_RANGE) {
        return AlarmValidationError.E_EXTRA_LOUD_RANGE
    }
    if (alarm.rampSeconds !in RAMP_SECONDS_RANGE) {
        return AlarmValidationError.E_RAMP_RANGE
    }
    if (alarm.missionTimeoutSec !in MISSION_TIMEOUT_SEC_RANGE) {
        return AlarmValidationError.E_MISSION_TIMEOUT_RANGE
    }
    if (alarm.autoDismissMin !in AUTO_DISMISS_MIN_RANGE) {
        return AlarmValidationError.E_AUTO_DISMISS_RANGE
    }
    if (alarm.maxMuteCount !in MAX_MUTE_COUNT_RANGE) {
        return AlarmValidationError.E_MUTE_LIMIT_RANGE
    }
    if (alarm.snoozeMinutes !in SNOOZE_MINUTES_RANGE) {
        return AlarmValidationError.E_SNOOZE_RANGE
    }
    if (alarm.snoozeLimit !in SNOOZE_LIMIT_RANGE) {
        return AlarmValidationError.E_SNOOZE_LIMIT_RANGE
    }
    if (alarm.preRingLockMin !in PRE_RING_LOCK_OPTIONS) {
        return AlarmValidationError.E_LOCK_VALUE
    }
    if (alarm.wakeUpCheckWaitMin !in WAKE_UP_CHECK_WAIT_OPTIONS) {
        return AlarmValidationError.E_WAKE_WAIT
    }
    if (alarm.timelapseMinutes !in TIMELAPSE_MINUTES_RANGE) {
        return AlarmValidationError.E_TL_RANGE
    }

    return null
}
