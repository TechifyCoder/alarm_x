package com.riseup.alarm.missions

import com.riseup.alarm.data.MathsDifficulty
import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.data.RunningMode
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MathsMissionTest {

    @Test
    fun generateProblem_10000PerDifficulty_withinRangesAndNonNegative() {
        val random = Random(42L)
        for (difficulty in MathsDifficulty.entries) {
            repeat(10_000) {
                val p = generateProblem(difficulty, random)
                assertTrue("Negative answer for $difficulty: ${p.expression}", p.answer >= 0)
                when (difficulty) {
                    MathsDifficulty.EASY -> {
                        val parts = p.expression.split(" ")
                        val a = parts[0].toInt()
                        val op = parts[1]
                        val b = parts[2].toInt()
                        assertTrue(a in 10..99 && b in 10..99)
                        if (op == "+") {
                            assertEquals(a + b, p.answer)
                        } else {
                            assertEquals("-", op)
                            assertTrue(a >= b)
                            assertEquals(a - b, p.answer)
                        }
                    }
                    MathsDifficulty.MEDIUM -> {
                        val parts = p.expression.split(" ")
                        val a = parts[0].toInt()
                        val b = parts[2].toInt()
                        assertTrue(a in 12..99 && b in 2..9)
                        assertEquals("×", parts[1])
                        assertEquals(a * b, p.answer)
                    }
                    MathsDifficulty.HARD -> {
                        val parts = p.expression.split(" ")
                        val a = parts[0].toInt()
                        val b = parts[2].toInt()
                        val c = parts[4].toInt()
                        assertTrue(a in 12..99 && b in 3..9 && c in 10..99)
                        assertEquals("×", parts[1])
                        assertEquals("+", parts[3])
                        assertEquals(a * b + c, p.answer)
                    }
                    MathsDifficulty.EXTREME -> {
                        val parts = p.expression.split(" ")
                        val a = parts[0].toInt()
                        val b = parts[2].toInt()
                        val c = parts[4].toInt()
                        assertTrue(a in 100..999 && b in 11..99 && c in 100..999)
                        assertEquals("×", parts[1])
                        assertEquals("-", parts[3])
                        assertEquals(a * b - c, p.answer)
                    }
                }
            }
        }
    }

    @Test
    fun wrongAnswer_neverAdvancesSolvedAndShakesWithNewProblem() {
        var now = 1_000L
        var lastProgress = ""
        var completed = false
        val controller = MathsMissionController(
            config = MissionConfig.Maths(MathsDifficulty.EASY, 2),
            startProgressJson = "",
            onProgress = { lastProgress = it },
            onComplete = { completed = true },
            clockMillis = { now },
            random = Random(7L),
        )
        val firstProblem = controller.state.value.problem
        val wrongAnswer = (firstProblem.answer + 1).toString()
        wrongAnswer.forEach { controller.onDigit(it) }

        assertFalse(controller.onSubmit())
        assertEquals(0, controller.state.value.solved)
        assertEquals(MathsFeedback.WRONG, controller.state.value.feedback)
        assertEquals(1, controller.state.value.shakeCount)
        assertFalse(completed)
        assertTrue(lastProgress.isNotBlank())
    }

    @Test
    fun doubleTapSubmit_within300Ms_countsOnce() {
        var now = 1_000L
        var completions = 0
        val controller = MathsMissionController(
            config = MissionConfig.Maths(MathsDifficulty.EASY, 2),
            startProgressJson = "",
            onProgress = {},
            onComplete = { completions++ },
            clockMillis = { now },
            random = Random(9L),
        )
        controller.state.value.problem.answer.toString().forEach { controller.onDigit(it) }
        assertTrue(controller.onSubmit())
        assertEquals(1, controller.state.value.solved)
        assertTrue(controller.state.value.submitDisabled)

        // Immediate second submit at +100 ms must be ignored (answer already typed is not re-submitted).
        now += 100L
        assertFalse(controller.onSubmit())
        assertEquals(1, controller.state.value.solved)
        assertEquals(0, completions)

        // After 300 ms cooldown elapsed, valid answer finishes mission.
        now += 200L
        controller.onSubmitCooldownElapsed()
        assertFalse(controller.state.value.submitDisabled)
        controller.state.value.problem.answer.toString().forEach { controller.onDigit(it) }
        assertTrue(controller.onSubmit())
        assertEquals(2, controller.state.value.solved)
        assertEquals(1, completions)
    }

    @Test
    fun idleWatchdog_resetsAt90SecondsAndVibrates() {
        var now = 5_000L
        var vibrated = 0
        val controller = MathsMissionController(
            config = MissionConfig.Maths(MathsDifficulty.EASY, 3),
            startProgressJson = "",
            onProgress = {},
            onComplete = {},
            onVibrateRestart = { vibrated++ },
            clockMillis = { now },
            random = Random(11L),
        )
        controller.state.value.problem.answer.toString().forEach { controller.onDigit(it) }
        assertTrue(controller.onSubmit())
        assertEquals(1, controller.state.value.solved)

        // Updated from 90 s fixed timeout to alarm.missionTimeoutSec (default 40 s)
        val timeoutMs = com.riseup.alarm.data.Alarm(hour = 6, minute = 0, missionsJson = "[]", createdAt = 0L).missionTimeoutSec * 1_000L
        now += timeoutMs - 1L
        assertFalse(controller.checkIdle(now))
        assertEquals(1, controller.state.value.solved)
        assertEquals(0, vibrated)

        now += 1L
        assertTrue(controller.checkIdle(now))
        assertEquals(0, controller.state.value.solved)
        assertEquals(MathsFeedback.RESTARTED, controller.state.value.feedback)
        assertEquals(1, vibrated)
    }

    @Test
    fun progressRestore_restoresSolvedAndProblemExactly() {
        var savedJson = ""
        val first = MathsMissionController(
            config = MissionConfig.Maths(MathsDifficulty.MEDIUM, 3),
            startProgressJson = "",
            onProgress = { savedJson = it },
            onComplete = {},
            random = Random(13L),
        )
        first.state.value.problem.answer.toString().forEach { first.onDigit(it) }
        assertTrue(first.onSubmit())
        val expectedSolved = first.state.value.solved
        val expectedProblem = first.state.value.problem

        val restored = MathsMissionController(
            config = MissionConfig.Maths(MathsDifficulty.MEDIUM, 3),
            startProgressJson = savedJson,
            onProgress = {},
            onComplete = {},
            random = Random(99L),
        )
        assertEquals(expectedSolved, restored.state.value.solved)
        assertEquals(expectedProblem, restored.state.value.problem)
    }

    @Test
    fun missionRegistry_squatsAndRunningFallbackToEasyMathsAndLog() {
        val errors = mutableListOf<String>()
        val squatsResolved = resolveMissionConfigOrFallback(MissionConfig.Squats(15), errors::add)
        val runningResolved = resolveMissionConfigOrFallback(
            MissionConfig.Running(RunningMode.STRAIGHT, 50, 80),
            errors::add,
        )
        val expected = MissionConfig.Maths(MathsDifficulty.EASY, 3)
        assertEquals(expected, squatsResolved)
        assertEquals(expected, runningResolved)
        assertEquals(listOf(ERROR_MISSION_FALLBACK, ERROR_MISSION_FALLBACK), errors)
    }
}
