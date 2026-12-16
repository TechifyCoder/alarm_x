package com.riseup.alarm.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import kotlinx.coroutines.flow.first

private const val SELF_TEST_TAG = "RiseupSelfTest"

data class SelfTestResult(
    val passed: Int,
    val failed: Int,
    val lines: List<String>,
)

/**
 * Debug-only Room self-test using an in-memory database (never touches user data).
 * Prints PASS/FAIL per case to Logcat under tag "RiseupSelfTest".
 */
suspend fun runDataLayerSelfTest(context: Context): SelfTestResult {
    val lines = mutableListOf<String>()
    var passed = 0
    var failed = 0

    fun record(name: String, condition: Boolean, detail: String = "") {
        val line = if (condition) {
            passed++
            "PASS: $name"
        } else {
            failed++
            "FAIL: $name ($detail)"
        }
        lines.add(line)
        Log.i(SELF_TEST_TAG, line)
    }

    val db = Room.inMemoryDatabaseBuilder(
        context.applicationContext,
        RiseupDatabase::class.java,
    ).build()

    try {
        val repo = AlarmRepository(db.alarmDao())
        val missionsJson = encodeMissions(listOf(MissionConfig.Maths(MathsDifficulty.MEDIUM, 3)))

        val insertedId = repo.insert(
            Alarm(
                hour = 6,
                minute = 45,
                repeatDaysMask = 0b0011111,
                label = "Wakeup",
                enabled = true,
                missionsJson = missionsJson,
                createdAt = 1797413400000L,
            ),
        )
        record("room_insert_returns_id", insertedId > 0L, "id=$insertedId")

        val read = repo.getById(insertedId)
        record(
            "room_read_matches_insert",
            read != null &&
                read.hour == 6 &&
                read.minute == 45 &&
                read.prepMinutes == 10 &&
                read.awakeMonitorEnabled &&
                read.rampVolume &&
                read.vibrate,
            "read=$read",
        )

        if (read != null) {
            repo.update(read.copy(hour = 7, minute = 15, label = "Updated"))
            val updated = repo.getById(insertedId)
            record(
                "room_update_persists",
                updated != null && updated.hour == 7 && updated.minute == 15 && updated.label == "Updated",
                "updated=$updated",
            )
        }

        val secondId = repo.insert(
            Alarm(
                hour = 5,
                minute = 30,
                label = "Earlier",
                missionsJson = missionsJson,
                createdAt = 1797413500000L,
            ),
        )
        val orderedIds = repo.observeAll().first().map { it.id }
        record(
            "room_observeAll_sorted",
            orderedIds == listOf(secondId, insertedId),
            "orderedIds=$orderedIds",
        )

        repo.setEnabled(insertedId, false)
        repo.setEnabled(insertedId, false)
        val disabled = repo.getById(insertedId)
        record("room_setEnabled_false_idempotent", disabled?.enabled == false, "enabled=${disabled?.enabled}")

        repo.setEnabled(insertedId, true)
        repo.setEnabled(insertedId, true)
        val enabled = repo.getById(insertedId)
        record("room_setEnabled_true_idempotent", enabled?.enabled == true, "enabled=${enabled?.enabled}")

        repo.deleteById(insertedId)
        record("room_deleteById_removes_row", repo.getById(insertedId) == null, "row still exists")
    } finally {
        db.close()
    }

    return SelfTestResult(passed = passed, failed = failed, lines = lines)
}
