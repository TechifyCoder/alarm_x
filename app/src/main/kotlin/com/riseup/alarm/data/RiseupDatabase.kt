package com.riseup.alarm.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Alarm::class],
    version = 4,
    exportSchema = true,
)
abstract class RiseupDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        const val DATABASE_NAME = "riseup.db"

        /**
         * Schema v2 was never exported in this repository (only v1 existed in app/schemas/1.json).
         * This no-op bridge keeps upgrades from v1 -> v3 safe without editing older schema files.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No schema changes between v1 and v2.
            }
        }

        val MIGRATION_2_3_STATEMENTS: List<String> = listOf(
            "ALTER TABLE `alarms` ADD COLUMN `extraLoudEnabled` INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE `alarms` ADD COLUMN `extraLoudAfterSec` INTEGER NOT NULL DEFAULT 40",
            "ALTER TABLE `alarms` ADD COLUMN `labelVoiceEnabled` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `autoDismissMin` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `rampSeconds` INTEGER NOT NULL DEFAULT 30",
            "ALTER TABLE `alarms` ADD COLUMN `missionTimeoutSec` INTEGER NOT NULL DEFAULT 40",
            "ALTER TABLE `alarms` ADD COLUMN `muteDuringMission` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `maxMuteCount` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `snoozeEnabled` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `snoozeMinutes` INTEGER NOT NULL DEFAULT 5",
            "ALTER TABLE `alarms` ADD COLUMN `snoozeLimit` INTEGER NOT NULL DEFAULT 3",
            "ALTER TABLE `alarms` ADD COLUMN `preRingLockMin` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `wakeUpCheckEnabled` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `alarms` ADD COLUMN `wakeUpCheckWaitMin` INTEGER NOT NULL DEFAULT 5",
            "ALTER TABLE `alarms` ADD COLUMN `timelapseEnabled` INTEGER NOT NULL DEFAULT 0",
        )

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3_STATEMENTS.forEach { sql -> db.execSQL(sql) }
            }
        }

        val MIGRATION_3_4_STATEMENTS: List<String> = listOf(
            "ALTER TABLE `alarms` ADD COLUMN `timelapseMinutes` INTEGER NOT NULL DEFAULT 30",
        )

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_STATEMENTS.forEach { sql -> db.execSQL(sql) }
            }
        }
    }
}
