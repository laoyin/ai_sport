package com.aisport.ui

import androidx.compose.ui.graphics.Color
import com.aisport.ui.theme.SportColors
import java.util.Locale

/** Copy lookup signature shared across screens: (key, fallback) -> localized text. */
typealias CopyProvider = (key: String, fallback: String) -> String

data class MovementQuality(
    val score: Int,
    val label: String,
    val color: Color,
    val coaching: String
)

fun sportTypeLabel(text: CopyProvider, type: String): String = when (type) {
    "boxing" -> text("sport_boxing", "Boxing")
    "squat" -> text("sport_squat", "Squat")
    "push_up" -> text("sport_pushup", "Push-up")
    "sit_up" -> text("sport_situp", "Sit-up")
    else -> text("sport_unknown", "Unknown")
}

fun analysisModeLabel(text: CopyProvider, mode: String): String = when (mode) {
    "boxing" -> text("sport_boxing", "Boxing")
    "squat" -> text("sport_squat", "Squat")
    "push_up" -> text("sport_pushup", "Push-up")
    else -> text("workout_auto", "Auto")
}

fun livePromptFor(text: CopyProvider, gateState: String, reason: String, reps: Int): String {
    return when {
        gateState == "boxing" -> reason.ifBlank { text("live_prompt_guard", "Return to guard, then throw a straight punch") }
        gateState == "invalid" -> reason.ifBlank { text("live_prompt_show_body", "Show more of your body to start counting") }
        reps > 0 -> text("live_prompt_rhythm", "Great rhythm. Keep your body straight")
        reason.contains("ready", ignoreCase = true) -> text("live_prompt_ready", "Ready. Start your first repetition")
        reason.contains("down", ignoreCase = true) -> text("live_prompt_down", "Lower with control")
        else -> text("live_prompt_steady", "Keep your body straight and move steadily")
    }
}

fun liveStatusLabel(text: CopyProvider, state: SportUiState): String {
    return when {
        state.liveRunning && state.liveRepCount >= state.targetReps -> text("live_status_target", "TARGET REACHED")
        state.livePrompt.contains("more of your body", ignoreCase = true) -> text("live_status_adjust", "ADJUST POSITION")
        state.livePrompt.contains("position", ignoreCase = true) -> text("live_status_adjust", "ADJUST POSITION")
        state.liveRepCount > 0 -> text("live_status_tracking", "TRACKING")
        state.liveConfidence >= 0.55f -> text("live_status_ready", "READY")
        else -> text("live_status_analyzing", "ANALYZING")
    }
}

fun liveStatusColor(text: CopyProvider, state: SportUiState): Color {
    return when (liveStatusLabel(text, state)) {
        text("live_status_tracking", "TRACKING") -> Color(0xFF4ADE80)
        text("live_status_target", "TARGET REACHED") -> Color(0xFF34D399)
        text("live_status_ready", "READY") -> Color(0xFFFACC15)
        text("live_status_adjust", "ADJUST POSITION") -> Color(0xFFF97316)
        else -> Color(0xFF60A5FA)
    }
}

fun reportHeadline(text: CopyProvider, reps: Int, paceSeconds: Float): String {
    return when {
        reps <= 0 -> text("report_hl_none", "Ready for your next set")
        paceSeconds in 0.1f..1.3f -> text("report_hl_fast", "Powerful set. Slow down for cleaner reps")
        reps >= 10 -> text("report_hl_strong", "Strong set. You kept the momentum")
        else -> text("report_hl_done", "Great work. Your movement was captured")
    }
}

fun movementQuality(
    text: CopyProvider,
    confidence: Float,
    poseQuality: String?,
    averageRepSeconds: Float,
    repetitions: Int
): MovementQuality {
    val poseBonus = when (poseQuality?.lowercase(Locale.ROOT)) {
        "excellent" -> 28
        "good" -> 20
        "fair" -> 12
        "needs_attention" -> 4
        else -> 7
    }
    val rhythmBonus = when {
        repetitions <= 0 -> 0
        averageRepSeconds in 1.5f..6.5f -> 15
        averageRepSeconds in 0.8f..9f -> 7
        else -> 2
    }
    var score = 35 + poseBonus + rhythmBonus + (confidence.coerceIn(0f, 1f) * 18f).toInt()
    if (repetitions <= 0) score = minOf(score, 59)
    score = score.coerceIn(0, 100)
    return when {
        score >= 85 -> MovementQuality(
            score,
            text("quality_excellent", "Excellent"),
            Color(0xFF15803D),
            text("quality_coaching_excellent", "Excellent form. Keep your current rhythm.")
        )
        score >= 70 -> MovementQuality(
            score,
            text("quality_good", "Good"),
            SportColors.BrandDark,
            text("quality_coaching_good", "Good control. Slow down slightly for cleaner reps.")
        )
        repetitions > 0 -> MovementQuality(
            score,
            text("quality_adjust", "Needs adjustment"),
            SportColors.Warning,
            text("quality_coaching_adjust", "Keep your body straight and make each rep more deliberate.")
        )
        else -> MovementQuality(
            score,
            text("quality_position", "Get positioned"),
            SportColors.Warning,
            text("quality_coaching_position", "Show your full body before AI starts evaluating form.")
        )
    }
}
