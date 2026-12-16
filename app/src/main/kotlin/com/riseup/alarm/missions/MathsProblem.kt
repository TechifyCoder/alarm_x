package com.riseup.alarm.missions

import com.riseup.alarm.data.MathsDifficulty
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class MathsProblem(
    val expression: String,
    val answer: Int,
)

fun generateProblem(
    difficulty: MathsDifficulty,
    random: Random = Random.Default,
): MathsProblem = when (difficulty) {
    MathsDifficulty.EASY -> {
        var a = random.nextInt(10, 100)
        var b = random.nextInt(10, 100)
        val usePlus = random.nextBoolean()
        if (usePlus) {
            MathsProblem(expression = "$a + $b", answer = a + b)
        } else {
            if (a < b) {
                val tmp = a
                a = b
                b = tmp
            }
            MathsProblem(expression = "$a - $b", answer = a - b)
        }
    }
    MathsDifficulty.MEDIUM -> {
        val a = random.nextInt(12, 100)
        val b = random.nextInt(2, 10)
        MathsProblem(expression = "$a × $b", answer = a * b)
    }
    MathsDifficulty.HARD -> {
        val a = random.nextInt(12, 100)
        val b = random.nextInt(3, 10)
        val c = random.nextInt(10, 100)
        MathsProblem(expression = "$a × $b + $c", answer = a * b + c)
    }
    MathsDifficulty.EXTREME -> {
        var a: Int
        var b: Int
        var c: Int
        var result: Int
        do {
            a = random.nextInt(100, 1000)
            b = random.nextInt(11, 100)
            c = random.nextInt(100, 1000)
            result = a * b - c
        } while (result < 0)
        MathsProblem(expression = "$a × $b - $c", answer = result)
    }
}

@Serializable
data class MathsProgress(
    val solved: Int = 0,
    val expression: String = "",
    val answer: Int = 0,
)

private val mathsProgressJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeMathsProgress(progress: MathsProgress): String =
    mathsProgressJson.encodeToString(progress)

fun decodeMathsProgress(json: String): MathsProgress? {
    if (json.isBlank()) return null
    return runCatching {
        mathsProgressJson.decodeFromString<MathsProgress>(json)
    }.getOrNull()
}
