package com.riseup.alarm.missions

import com.riseup.alarm.data.MissionConfig
import com.riseup.alarm.engine.DEFAULT_MISSION_TIMEOUT_SEC
import com.riseup.alarm.engine.MissionActivityClock
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val MATHS_IDLE_TIMEOUT_MS = DEFAULT_MISSION_TIMEOUT_SEC * 1_000L
const val MATHS_SUBMIT_DEBOUNCE_MS = 300L
const val MATHS_MAX_INPUT_LENGTH = 9
const val MATHS_IDLE_VIBRATE_MS = 400L

enum class MathsFeedback {
    WRONG,
    RESTARTED,
}

data class MathsUiState(
    val problem: MathsProblem,
    val answerInput: String = "",
    val solved: Int = 0,
    val targetCount: Int,
    val feedback: MathsFeedback? = null,
    val shakeCount: Int = 0,
    val submitDisabled: Boolean = false,
    val completed: Boolean = false,
)

class MathsMissionController(
    private val config: MissionConfig.Maths,
    startProgressJson: String,
    private val onProgress: (String) -> Unit,
    private val onComplete: () -> Unit,
    private val onVibrateRestart: () -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
) {
    private val safeTargetCount = config.count.coerceAtLeast(1)
    private var lastActivityMs: Long = clockMillis()
    private var lastSubmitMs: Long = Long.MIN_VALUE

    private val _state: MutableStateFlow<MathsUiState>
    val state: StateFlow<MathsUiState>

    init {
        val restored = decodeMathsProgress(startProgressJson)
        val initialSolved = restored?.solved?.coerceIn(0, safeTargetCount - 1) ?: 0
        val initialProblem = if (restored != null && restored.expression.isNotBlank() && restored.answer >= 0) {
            MathsProblem(expression = restored.expression, answer = restored.answer)
        } else {
            val fresh = generateProblem(config.difficulty, random)
            onProgress(
                encodeMathsProgress(
                    MathsProgress(
                        solved = initialSolved,
                        expression = fresh.expression,
                        answer = fresh.answer,
                    ),
                ),
            )
            fresh
        }
        _state = MutableStateFlow(
            MathsUiState(
                problem = initialProblem,
                solved = initialSolved,
                targetCount = safeTargetCount,
            ),
        )
        state = _state.asStateFlow()
    }

    fun onDigit(digit: Char) {
        if (!digit.isDigit()) return
        val current = _state.value
        if (current.completed) return
        val now = clockMillis()
        lastActivityMs = now
        MissionActivityClock.touch(now)
        if (current.answerInput.length >= MATHS_MAX_INPUT_LENGTH) return
        _state.value = current.copy(
            answerInput = current.answerInput + digit,
            feedback = null,
        )
    }

    fun onDelete() {
        val current = _state.value
        if (current.completed) return
        val now = clockMillis()
        lastActivityMs = now
        MissionActivityClock.touch(now)
        if (current.answerInput.isEmpty()) return
        _state.value = current.copy(
            answerInput = current.answerInput.dropLast(1),
            feedback = null,
        )
    }

    fun onSubmit(): Boolean {
        val now = clockMillis()
        val current = _state.value
        if (current.completed) return false
        if (lastSubmitMs != Long.MIN_VALUE && (now - lastSubmitMs) < MATHS_SUBMIT_DEBOUNCE_MS) {
            return false
        }
        lastSubmitMs = now
        lastActivityMs = now
        MissionActivityClock.touch(now)

        val parsed = current.answerInput.toIntOrNull()
        if (parsed != null && parsed == current.problem.answer) {
            val newSolved = current.solved + 1
            if (newSolved >= safeTargetCount) {
                _state.value = current.copy(
                    solved = newSolved,
                    answerInput = "",
                    feedback = null,
                    submitDisabled = true,
                    completed = true,
                )
                onProgress(
                    encodeMathsProgress(
                        MathsProgress(
                            solved = newSolved,
                            expression = current.problem.expression,
                            answer = current.problem.answer,
                        ),
                    ),
                )
                onComplete()
                return true
            }
            val nextProblem = generateProblem(config.difficulty, random)
            _state.value = current.copy(
                problem = nextProblem,
                answerInput = "",
                solved = newSolved,
                feedback = null,
                submitDisabled = true,
            )
            onProgress(
                encodeMathsProgress(
                    MathsProgress(
                        solved = newSolved,
                        expression = nextProblem.expression,
                        answer = nextProblem.answer,
                    ),
                ),
            )
            return true
        }

        val nextProblem = generateProblem(config.difficulty, random)
        _state.value = current.copy(
            problem = nextProblem,
            answerInput = "",
            feedback = MathsFeedback.WRONG,
            shakeCount = current.shakeCount + 1,
            submitDisabled = true,
        )
        onProgress(
            encodeMathsProgress(
                MathsProgress(
                    solved = current.solved,
                    expression = nextProblem.expression,
                    answer = nextProblem.answer,
                ),
            ),
        )
        return false
    }

    fun onSubmitCooldownElapsed() {
        val current = _state.value
        if (!current.completed && current.submitDisabled) {
            _state.value = current.copy(submitDisabled = false)
        }
    }

    fun checkIdle(nowMs: Long = clockMillis()): Boolean {
        val current = _state.value
        if (current.completed) return false
        if ((nowMs - lastActivityMs) < MATHS_IDLE_TIMEOUT_MS) return false

        lastActivityMs = nowMs
        val freshProblem = generateProblem(config.difficulty, random)
        _state.value = current.copy(
            problem = freshProblem,
            answerInput = "",
            solved = 0,
            feedback = MathsFeedback.RESTARTED,
            submitDisabled = false,
        )
        onProgress(
            encodeMathsProgress(
                MathsProgress(
                    solved = 0,
                    expression = freshProblem.expression,
                    answer = freshProblem.answer,
                ),
            ),
        )
        onVibrateRestart()
        return true
    }
}
