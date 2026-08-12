package com.aisport.coach

import com.aisport.exercise.ExerciseFrameSample
import kotlin.math.min

data class CoachCue(
    val id: String,
    val message: String,
    val severity: Float,
    val timeMs: Long,
    val evidence: String
)

/** Deterministic, low-latency coaching for errors that must be corrected mid-set. */
class RealtimeCoach {
    companion object {
        private const val CONFIRM_FRAMES = 4
        private const val COOLDOWN_MS = 8_000L
    }

    private val streaks = mutableMapOf<String, Int>()
    private val lastSpokenAt = mutableMapOf<String, Long>()
    private val events = mutableListOf<CoachCue>()
    private var lastAnySpokenAt = Long.MIN_VALUE / 2

    fun evaluate(sample: ExerciseFrameSample, sportType: String): CoachCue? {
        if (sportType !in setOf("push_up", "auto", "squat") || sample.score < 0.35f) return null

        if (sportType == "squat") {
            return evaluateSquat(sample)
        }

        val elbow = min(sample.leftElbowAngle, sample.rightElbowAngle)
        val candidates = listOfNotNull(
            issue(
                id = "body_not_straight",
                active = sample.torsoHorizontal > 0.45f && sample.torsoLinearity < 0.68f,
                message = "收紧核心，让肩、髋和脚踝保持一条直线",
                severity = (0.78f - sample.torsoLinearity).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "torso_linearity=${"%.2f".format(sample.torsoLinearity)}"
            ),
            issue(
                id = "depth_too_shallow",
                active = sample.torsoHorizontal > 0.55f && elbow in 116f..148f,
                message = "再下降一些，让手肘弯曲更充分",
                severity = ((elbow - 110f) / 45f).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "elbow_angle=${"%.1f".format(elbow)}"
            ),
            issue(
                id = "arms_not_extended",
                active = sample.torsoHorizontal > 0.55f && elbow in 145f..158f,
                message = "撑起时把手臂伸直，完成完整动作",
                severity = ((158f - elbow) / 18f).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "elbow_angle=${"%.1f".format(elbow)}"
            )
        )
        val cue = candidates.maxByOrNull { it.severity } ?: return null
        if (sample.timeMs - lastAnySpokenAt < COOLDOWN_MS) return null
        events += cue
        lastSpokenAt[cue.id] = sample.timeMs
        lastAnySpokenAt = sample.timeMs
        return cue
    }

    fun snapshot(): List<CoachCue> = events.toList()

    /** Squat form cues on the knee-angle stream (rule-based, like push-up). */
    private fun evaluateSquat(sample: ExerciseFrameSample): CoachCue? {
        val knee = sample.squatAngle
        val candidates = listOfNotNull(
            issue(
                id = "squat_depth_shallow",
                active = knee in 112f..150f,
                message = "再蹲深一点，让膝盖角度降到 105 度以下",
                severity = ((knee - 105f) / 45f).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "knee_angle=${"%.1f".format(knee)}"
            ),
            issue(
                id = "squat_stand_incomplete",
                active = knee in 148f..164f,
                message = "起身时站直，膝盖充分伸直完成完整动作",
                severity = ((165f - knee) / 17f).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "knee_angle=${"%.1f".format(knee)}"
            ),
            issue(
                id = "squat_torso_lean",
                active = knee < 130f && sample.torsoVertical < 0.55f,
                message = "蹲下时保持挺胸，上身不要过度前倾",
                severity = (0.75f - sample.torsoVertical).coerceIn(0f, 1f),
                timeMs = sample.timeMs,
                evidence = "torso_vertical=${"%.2f".format(sample.torsoVertical)}"
            ),
            issue(
                // 安全规则：腰部过度弯曲（弓背折叠）有腰椎受伤风险，
                // severity 设下限 0.55，保证优先于普通姿态提示被播报。
                id = "squat_back_round",
                active = knee < 125f && sample.hipFlexAngle < 70f,
                message = "腰部弯曲过度了，请挺胸直背，避免腰椎受伤",
                severity = ((75f - sample.hipFlexAngle) / 25f).coerceIn(0.55f, 1f),
                timeMs = sample.timeMs,
                evidence = "hip_flex_angle=${"%.1f".format(sample.hipFlexAngle)},knee_angle=${"%.1f".format(knee)}"
            )
        )
        val cue = candidates.maxByOrNull { it.severity } ?: return null
        if (sample.timeMs - lastAnySpokenAt < COOLDOWN_MS) return null
        events += cue
        lastSpokenAt[cue.id] = sample.timeMs
        lastAnySpokenAt = sample.timeMs
        return cue
    }

    private fun issue(
        id: String,
        active: Boolean,
        message: String,
        severity: Float,
        timeMs: Long,
        evidence: String
    ): CoachCue? {
        val streak = if (active) (streaks[id] ?: 0) + 1 else 0
        streaks[id] = streak
        if (streak < CONFIRM_FRAMES) return null
        if (timeMs - (lastSpokenAt[id] ?: Long.MIN_VALUE / 2) < COOLDOWN_MS) return null
        streaks[id] = 0
        return CoachCue(id, message, severity, timeMs, evidence)
    }
}
