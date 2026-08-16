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

        // 端侧 token 精简版：prompt 只含输出 schema + 一行实测 ctx（+ events），
        // prefill 约 100 tokens；与 qwen3vl_finetune 训练数据逐字一致。
        // 模型只输出视觉判断类字段，reps/stage/title/slogan 由本地实测值拼装。
        private const val SPORT_PROMPT =
            "分析动作，只输出JSON:{\"sport_type\":\"squat|jumping_jack|push_up|lunge|plank|running|yoga|unknown\"," +
                "\"pose_quality\":\"excellent|good|fair|needs_attention|unknown\"," +
                "\"highlight\":\"简短中文\",\"risk_tip\":\"简短中文\",\"confidence\":0.0}"

        // 运行时 stageHint 是面向 UI 的中英文长句（如 "MNN sliding-window count is active"），
        // 直接进 prompt 会被模型（尤其未微调的基座模型）复述/幻觉，还会泄漏英文。
        // 这里映射为与 qwen3vl_finetune 训练数据一致的短 token；计数进行中统一记为
        // rhythm_steady，未知状态记为 none。
        private fun stageToken(stageHint: String): String = when {
            stageHint.isBlank() -> "none"
            stageHint.contains("有效姿态帧不足") -> "none"
            else -> "rhythm_steady"
        }

        /**
         * 问答输出消毒：native 守卫只拦单字节占比/非法 UTF-8 型乱码，
         * 散布型乱码（前半正常中文 + 后半字母表/全大写英文，实测 2026-08-15）
         * 字节分布正常会漏过。这里按“中文教练回复”的统计特征判废：
         * 汉字占比过低、或出现长串字母序列/大量空格分隔的单字母，视为退化，
         * 返回 null 让调用方走规则兜底。
         */
        fun sanitizeCoachAnswer(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val cjk = trimmed.count { it in '\u4e00'..'\u9fff' }
            val letters = trimmed.count { it.isLetter() }
            val cjkRatio = cjk.toFloat() / trimmed.length
            // 正常回答汉字占绝对主体；字母几乎只出现在动作名引用，占比不该超 35%。
            if (cjkRatio < 0.5f || (letters > 0 && letters.toFloat() / trimmed.length > 0.35f)) return null
            // 长串字母序列（如 RHYTHM STEADY）或 ≥3 个空格分隔的单字母（A B C D）。
            if (Regex("[A-Za-z]{6,}").containsMatchIn(trimmed)) return null
            if (Regex("(?:^|\\s)[A-Za-z](?:\\s[A-Za-z]){2,}").containsMatchIn(trimmed)) return null
            return trimmed
        }

        /**
         * 战报文案字段判废：基座模型会直接复读 schema 占位符（实测 highlight
         * 输出“简短中文”四个字），或吐纯 ASCII 乱码。这类值视为无效，
         * 走本地规则兜底文案。
         */
        private fun isValidCopy(text: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.isBlank()) return false
            if (trimmed.contains("简短中文")) return false
            if (trimmed.none { it in '\u4e00'..'\u9fff' }) return false
            return true
        }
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
        // 只注入纯实测数值：内部 debug 串（mode=/squat=.../mnn_live_count=...）与 UI 长句
        // stage 会诱导模型复述内部实现并夹带英文，一律不进 prompt。
        val ctx = buildString {
            motionSummary?.let {
                append("sport=${it.inferredSportType},reps=${it.repetitionCount},")
                append("stage=${stageToken(it.stageHint)},conf=${"%.2f".format(it.confidence)}")
            }
            poseEstimate?.let {
                append(if (isEmpty()) "quality=${it.qualityHint}" else ",quality=${it.qualityHint}")
            }
        }
        val ctxLine = if (ctx.isEmpty()) "" else "\nctx:$ctx"
        val eventsLine = if (coachEvents.isEmpty()) "" else "\nevents:" +
            coachEvents.takeLast(12).joinToString(";") { event ->
                "${event.timeMs / 1000f}s ${event.id} sev=${"%.2f".format(event.severity)} ${event.evidence}"
            }
        val raw = mnnEngine.runInference(
            imageFile.absolutePath,
            (SPORT_PROMPT + ctxLine + eventsLine).trim()
        ) ?: return null
        return mergeWithHints(parse(raw), poseEstimate, motionSummary)
    }

    fun answerCoachQuestion(bitmap: Bitmap, question: String, motionSummary: VideoMotionSummary?): String? {
        if (!mnnEngine.isReady()) return null
        val imageFile = File(cacheDir, "coach_question_${System.currentTimeMillis()}.jpg")
        imageFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        val context = motionSummary?.let {
            "sport=${it.inferredSportType},reps=${it.repetitionCount},stage=${stageToken(it.stageHint)},conf=${"%.2f".format(it.confidence)}"
        }.orEmpty()
        // 与微调数据 coach_qa 样本格式一致：问题 + 一行 ctx + 简短回答约束。
        val prompt = "用户问:$question\nctx:$context\n两句内中文回答，给一条具体纠正；身体不完整则提示全身入镜。"
        // 退化兜底：native 守卫拦截退化输出后返回 "{" 开头的错误 JSON；
        // 散布型乱码（字母表/全大写英文）再过一道中文消毒，不合格同样
        // 返回 null，调用方立即走规则兜底话术。
        return mnnEngine.runInference(imageFile.absolutePath, prompt)
            ?.takeIf { it.isNotBlank() && !it.trimStart().startsWith("{") }
            ?.let { sanitizeCoachAnswer(it) }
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
            highlight = analysis.highlight.trim()
                .takeIf { isValidCopy(it) && matchesSportCopy(it, sportType) }
                ?: fallbackHighlight,
            riskTip = analysis.riskTip.trim().takeIf { isValidCopy(it) }
                ?: metrics?.advice.orEmpty(),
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
