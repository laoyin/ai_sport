package com.aisport.vision

import android.graphics.Bitmap
import android.util.Log
import com.aisport.coach.CoachCue
import com.aisport.engine.MnnEngine
import com.aisport.pose.PoseEstimate
import com.aisport.video.VideoMotionSummary
import com.aisport.workout.WorkoutInsights
import org.json.JSONObject
import java.io.File

data class SportAnalysis(
    val sportType: String = "",
    val summaryTitle: String = "",
    val repetitionCount: Int = 0,
    val stage: String = "",
    val poseQuality: String = "unknown",
    val highlight: String = "",
    val riskTip: String = "",
    val slogan: String = "",
    val confidence: Double = 0.0,
    val durationMs: Long = 0L,
    val avgRepSeconds: Float = 0f,
    val calories: Float = 0f,
    val bestShotLabel: String = "",
    val postureAdvice: String = "",
    val rawJson: String = ""
)

class SportAnalyzer(private val cacheDir: File, private val mnnEngine: MnnEngine) {

    companion object {
        private const val TAG = "SportAnalyzer"

        // 端侧 token 精简版：模型只输出视觉判断类字段（~75 tokens），
        // reps/stage/title/slogan 由本地流水线实测值拼装，避免无效 decode 等待。
        private const val SPORT_PROMPT = """
You are an AI sports coach.
Analyze the movement in the image together with the measured context below. Return JSON only:
{"sport_type":"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown","pose_quality":"excellent|good|fair|needs_attention|unknown","highlight":"one short Chinese sentence","risk_tip":"one short Chinese sentence","confidence":0.0}
Rules: return JSON only; ground every claim in visible evidence or measured context; never invent medical diagnosis; keep Chinese text short.
"""
    }

    fun analyze(
        bitmap: Bitmap,
        poseEstimate: PoseEstimate? = null,
        motionSummary: VideoMotionSummary? = null,
        coachEvents: List<CoachCue> = emptyList()
    ): SportAnalysis? {
        if (!mnnEngine.isReady()) {
            Log.w(TAG, "analyze skipped because MNN engine is not ready")
            return null
        }
        val imageFile = File(cacheDir, "sport_input_${System.currentTimeMillis()}.png")
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, imageFile.outputStream())
        val poseHint = poseEstimate?.let {
            """
            Additional pose context from local pipeline:
            - pose_engine: ${it.engineName}
            - keyframe_score: ${"%.3f".format(it.score)}
            - pose_quality_hint: ${it.qualityHint}
            - stage_hint: ${it.stageHint}
            - placeholder_pose: ${it.placeholder}
            """.trimIndent()
        }.orEmpty()
        val motionHint = motionSummary?.let {
            """
            Additional video motion summary from local multi-frame pipeline:
            - inferred_sport_type: ${it.inferredSportType}
            - inferred_repetition_count: ${it.repetitionCount}
            - inferred_stage_hint: ${it.stageHint}
            - inferred_confidence: ${"%.3f".format(it.confidence)}
            - inferred_debug: ${it.debug}

            Important rules for this request:
            - If local multi-frame pipeline says squat or push_up with confidence >= 0.50, do not output running.
            """.trimIndent()
        }.orEmpty()
        val coachingHint = if (coachEvents.isEmpty()) "" else {
            coachEvents.takeLast(12).joinToString(
                prefix = "Realtime coaching events detected from pose measurements:\n",
                separator = "\n"
            ) { event ->
                "- ${(event.timeMs / 1000f)}s: ${event.id}, severity=${"%.2f".format(event.severity)}, ${event.evidence}"
            } + "\nUse these measured events as evidence. Mention the most important issue and when it happened."
        }
        val raw = mnnEngine.runInference(
            imageFile.absolutePath,
            (SPORT_PROMPT.trimIndent() + "\n\n" + poseHint + "\n\n" + motionHint + "\n\n" + coachingHint).trim()
        ) ?: return null
        return mergeWithHints(parse(raw), poseEstimate, motionSummary)
    }

    fun answerCoachQuestion(bitmap: Bitmap, question: String, motionSummary: VideoMotionSummary?): String? {
        if (!mnnEngine.isReady()) return null
        val imageFile = File(cacheDir, "coach_question_${System.currentTimeMillis()}.jpg")
        imageFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        val context = motionSummary?.let {
            val sportLabel = when (it.inferredSportType) {
                "push_up" -> "俯卧撑 (push_up)"
                "squat" -> "深蹲 (squat)"
                "boxing" -> "拳击 (boxing)"
                else -> it.inferredSportType
            }
            "sport=$sportLabel, reps=${it.repetitionCount}, stage=${it.stageHint}, confidence=${"%.2f".format(it.confidence)}"
        }.orEmpty()
        val prompt = """
            You are a concise professional AI sports coach. The image is a contact sheet of the user's most recent movement frames.
            User question: $question
            Local measured context: $context
            The user is currently exercising with the sport listed in the measured context; evaluate that sport, not any other movement.
            Answer in Chinese using at most two short sentences. Base the answer only on visible frames and measured context.
            Give one concrete correction. If the body or a complete action is not visible, ask the user to complete one action in frame.
            Do not diagnose medical conditions and do not invent repetition counts.
        """.trimIndent()
        return mnnEngine.runInference(imageFile.absolutePath, prompt)
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.startsWith("{") }
    }

    /** Produces an optional social caption from a measured workout result. */
    fun generateHighlightCaption(bitmap: Bitmap, motionSummary: VideoMotionSummary, languageCode: String): String? {
        if (!mnnEngine.isReady()) return null
        val imageFile = File(cacheDir, "highlight_caption_${System.currentTimeMillis()}.jpg")
        imageFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        // 文案语言跟随 App 当前语言设置。
        val languageLine = if (languageCode == "zh") {
            "Write one energetic Chinese social-media caption for an AI fitness motion highlight.\n" +
                "Return plain text only, at most 55 Chinese characters, followed by at most 3 hashtags."
        } else {
            "Write one energetic English social-media caption for an AI fitness motion highlight.\n" +
                "Return plain text only, at most 110 English characters, followed by at most 3 hashtags."
        }
        val prompt = """
            $languageLine
            Measured workout facts: sport=${motionSummary.inferredSportType}, reps=${motionSummary.repetitionCount},
            duration_ms=${motionSummary.sampleTimesMs.lastOrNull() ?: 0}, confidence=${"%.2f".format(motionSummary.confidence)}.
            Use those measured facts exactly. Do not invent a score, calories, body condition, or extra repetitions.
            Mention on-device AI once if natural.
        """.trimIndent()
        return mnnEngine.runInference(imageFile.absolutePath, prompt)
            ?.trim()
            ?.replace(Regex("[\\r\\n]+"), " ")
            ?.take(120)
            ?.takeIf { it.isNotBlank() && !it.startsWith("{") }
    }

    private fun parse(raw: String): SportAnalysis {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return SportAnalysis(rawJson = raw)
        }
        return try {
            val json = raw.substring(start, end + 1)
            val obj = JSONObject(json)
            SportAnalysis(
                sportType = obj.optString("sport_type"),
                poseQuality = obj.optString("pose_quality", "unknown"),
                highlight = obj.optString("highlight"),
                riskTip = obj.optString("risk_tip"),
                confidence = obj.optDouble("confidence", 0.0),
                rawJson = json
            )
        } catch (t: Throwable) {
            Log.e(TAG, "parse failed", t)
            SportAnalysis(rawJson = raw)
        }
    }

    // 精简版拼装：模型只负责视觉判断（sport/quality/highlight/risk），
    // 计数/阶段/标题/口号全部来自本地实测或模板，不消耗 decode token。
    private fun mergeWithHints(
        analysis: SportAnalysis,
        poseEstimate: PoseEstimate?,
        motionSummary: VideoMotionSummary?
    ): SportAnalysis {
        val localSport = motionSummary?.inferredSportType
        // The local motion pipeline owns the final action type. Vision-language
        // copy is useful for feedback, but must not relabel a counted workout.
        val localResolved = localSport in setOf("squat", "push_up", "boxing", "sit_up") &&
            (motionSummary?.confidence ?: 0f) >= 0.5f
        val sportType = when {
            localResolved -> localSport!!
            analysis.sportType.isNotBlank() -> analysis.sportType
            else -> "unknown"
        }
        val reps = motionSummary?.repetitionCount
            ?: if (poseEstimate != null && !poseEstimate.placeholder) 1 else 0
        val titleBase = when (sportType) {
            "push_up" -> "俯卧撑"
            "squat" -> "深蹲"
            "boxing" -> "拳击"
            "sit_up" -> "仰卧起坐"
            else -> "运动动作"
        }
        val title = if (reps > 1) "${titleBase}${reps}次" else "${titleBase}分析"
        val slogan = when (sportType) {
            "push_up" -> "稳住节奏，撑出力量。"
            "squat" -> "稳住核心，蹲出力量。"
            "boxing" -> "拳法凌厉，守住防线。"
            "sit_up" -> "掌控节奏，练出核心。"
            else -> "每一次运动，都值得记录。"
        }
        val fallbackHighlight = when (sportType) {
            "push_up" -> "连续的俯卧撑动作，节奏稳定。"
            "squat" -> "连续的深蹲动作，核心收紧。"
            "boxing" -> "连续的直拳动作，出拳与回收控制稳定。"
            "sit_up" -> "连续的仰卧起坐动作，核心发力连贯。"
            else -> "连续动作节奏稳定，保持专注。"
        }
        val metrics = motionSummary?.let {
            WorkoutInsights.buildSummary(it, emptyList(), poseEstimate?.qualityHint, sportType)
        }
        return analysis.copy(
            sportType = sportType,
            repetitionCount = reps,
            stage = motionSummary?.stageHint.orEmpty(),
            poseQuality = if (analysis.poseQuality != "unknown") analysis.poseQuality
                else poseEstimate?.qualityHint ?: "unknown",
            summaryTitle = title,
            highlight = analysis.highlight
                .takeIf { it.isNotBlank() && matchesSportCopy(it, sportType) }
                ?: fallbackHighlight,
            riskTip = analysis.riskTip.ifBlank { metrics?.advice.orEmpty() },
            slogan = slogan,
            confidence = maxOf(analysis.confidence, motionSummary?.confidence?.toDouble() ?: 0.0),
            durationMs = metrics?.durationMs ?: 0L,
            avgRepSeconds = metrics?.averageRepSeconds ?: 0f,
            calories = metrics?.calories ?: 0f,
            bestShotLabel = metrics?.bestShotLabel.orEmpty(),
            postureAdvice = metrics?.advice.orEmpty()
        )
    }

    /** Avoid a visual-language summary for one exercise leaking into another report. */
    private fun matchesSportCopy(text: String, sportType: String): Boolean {
        val normalized = text.lowercase()
        val mentionsSquat = "squat" in normalized || "深蹲" in text || "蹲" in text
        val mentionsPushUp = "push" in normalized || "俯卧" in text || "俯臥" in text
        val mentionsBoxing = "box" in normalized || "拳" in text
        val mentionsSitUp = "sit-up" in normalized || "sit up" in normalized || "仰卧" in text || "仰臥" in text
        return when (sportType) {
            "boxing" -> !mentionsSquat && !mentionsPushUp && !mentionsSitUp
            "squat" -> !mentionsPushUp && !mentionsBoxing && !mentionsSitUp
            "push_up" -> !mentionsSquat && !mentionsBoxing && !mentionsSitUp
            "sit_up" -> !mentionsSquat && !mentionsPushUp && !mentionsBoxing
            else -> true
        }
    }
}
