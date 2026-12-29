package com.riseup.alarm.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.riseup.alarm.AppConfig

@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val hour: Int,
    val minute: Int,
    val repeatDaysMask: Int = 0,
    val label: String = "",
    val enabled: Boolean = true,
    val missionsJson: String,
    @ColumnInfo(defaultValue = "10")
    val prepMinutes: Int = AppConfig.PREP_DEFAULT_MINUTES,
    @ColumnInfo(defaultValue = "1")
    val awakeMonitorEnabled: Boolean = true,
    val ringtoneUri: String? = null,
    @ColumnInfo(defaultValue = "1")
    val rampVolume: Boolean = true,
    @ColumnInfo(defaultValue = "1")
    val vibrate: Boolean = true,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "1")
    val extraLoudEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "40")
    val extraLoudAfterSec: Int = 40,
    @ColumnInfo(defaultValue = "0")
    val labelVoiceEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val autoDismissMin: Int = 0,
    @ColumnInfo(defaultValue = "30")
    val rampSeconds: Int = 30,
    @ColumnInfo(defaultValue = "40")
    val missionTimeoutSec: Int = 40,
    @ColumnInfo(defaultValue = "0")
    val muteDuringMission: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val maxMuteCount: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val snoozeEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "5")
    val snoozeMinutes: Int = 5,
    @ColumnInfo(defaultValue = "3")
    val snoozeLimit: Int = 3,
    @ColumnInfo(defaultValue = "0")
    val preRingLockMin: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val wakeUpCheckEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "5")
    val wakeUpCheckWaitMin: Int = 5,
    @ColumnInfo(defaultValue = "0")
    val timelapseEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "30")
    val timelapseMinutes: Int = AppConfig.TL_MIN_DEFAULT,
)
