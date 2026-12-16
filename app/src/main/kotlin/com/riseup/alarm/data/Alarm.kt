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
)
