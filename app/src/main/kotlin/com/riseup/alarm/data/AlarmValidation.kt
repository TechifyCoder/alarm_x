package com.riseup.alarm.data

import com.riseup.alarm.AppConfig

const val MAX_ALARM_LABEL_LENGTH = 40

enum class AlarmValidationError(val code: String, val message: String) {
    E_TIME_RANGE("E_TIME_RANGE", "Time is not valid."),
    E_LABEL_TOO_LONG("E_LABEL_TOO_LONG", "Label must be 40 characters or fewer."),
    E_NO_MISSION("E_NO_MISSION", "Add at least one mission."),
    E_TOO_MANY_MISSIONS("E_TOO_MANY_MISSIONS", "You can add up to 3 missions."),
    E_PREP_RANGE("E_PREP_RANGE", "Prep time must be 0 to 20 minutes."),
    E_MISSION_PARAM("E_MISSION_PARAM", "A mission setting is out of range."),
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
    if (alarm.prepMinutes !in 0..AppConfig.PREP_MAX_MINUTES) {
        return AlarmValidationError.E_PREP_RANGE
    }

    for (mission in missions) {
        val valid = when (mission) {
            is MissionConfig.Maths -> mission.count in MATHS_COUNT_RANGE
            is MissionConfig.Squats -> mission.reps in SQUATS_REPS_RANGE
            is MissionConfig.Running ->
                mission.targetMeters in RUNNING_TARGET_METERS &&
                    mission.targetSteps in RUNNING_TARGET_STEPS
        }
        if (!valid) {
            return AlarmValidationError.E_MISSION_PARAM
        }
    }

    return null
}
