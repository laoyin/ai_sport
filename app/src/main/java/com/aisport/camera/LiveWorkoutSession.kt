package com.aisport.camera

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.aisport.exercise.BoxingCounter
import com.aisport.coach.CoachCue
import com.aisport.coach.RealtimeCoach
import com.aisport.exercise.ExerciseAnalyzer
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.poster.PoseDebugRenderer
import com.aisport.pose.PoseEstimate
import com.aisport.rep.NativeRepCounter
import com.aisport.rep.RepCounterInference
import com.aisport.video.PoseSamplingConfig
import com.aisport.video.SampledPoseFrame
import com.aisport.video.VideoMotionSummary
import com.aisport.workout.WorkoutInsights
import kotlin.math.max

data class LiveWorkoutMetrics(
    val repetitionCount: Int,
    val confidence: Float,
    val inferredSportType: String,
    val waveform: List<Float>,
    val elapsedMs: Long,
    val poseEstimate: PoseEstimate,
    val gateState: String,
    val gateReason: String,
    val bodyValid: Boolean,
    val debug: String,
    val calories: Float,
    val averageRepSeconds: Float,
    val overlayBitmap: Bitmap,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val leftPunchCount: Int = 0,
    val rightPunchCount: Int = 0,
    val coachCue: CoachCue? = null,
    val perSportReps: Map<String, Int> = emptyMap()
)

data class LiveWorkoutSnapshot(
    val bestFrame: Bitmap,
    val bestPoseEstimate: PoseEstimate,
    val motionSummary: VideoMotionSummary,
    val frameSamples: List<ExerciseFrameSample>,
    val sampledPoseFrames: List<SampledPoseFrame>,
    val candidateFrames: List<SampledPoseFrame>,
    val sourceLabel: String,
    val runtimeLog: String = "",
    val coachEvents: List<CoachCue> = emptyList(),
    val perSportReps: Map<String, Int> = emptyMap()
)

class LiveWorkoutSession(
    private val poseEstimator: (Bitmap, Long) -> PoseEstimate,
    private val repCounter: NativeRepCounter?,
    private val forcedSportType: String = "auto"
) {

    // 多运动切换：当前生效的计数模式，语音/手动切换会在运行时改变它；
    // 单运动会话中它全程等于构造参数，行为与旧版完全一致。
    @Volatile
    private var activeSportType: String = forcedSportType

    companion object {
        private const val TAG = "LiveWorkoutSession"
        private const val MIN_AUTO_VALID_SAMPLES = NativeRepCounter.SEQ_LEN
        private const val PUSHUP_READY_STREAK = 5
        private const val PUSHUP_INVALID_STREAK = 2
        private const val PUSHUP_DRIFT_STREAK = 8
    }

    private enum class PushUpGateState {
        INVALID,
        READY,
        COUNTING
    }

    private data class PushUpGateDecision(
        val valid: Boolean,
        val ready: Boolean,
        val reason: String
    )

    private data class BodyVisibilityDecision(
        val valid: Boolean,
        val reason: String
    )

    private val samples = mutableListOf<ExerciseFrameSample>()
    private val motionSamples = mutableListOf<ExerciseFrameSample>()
    private val sampledPoseFrames = mutableListOf<SampledPoseFrame>()
    private var startTimestampMs = 0L
    private var lastSampleTimestampMs = 0L
    private var bestQuality = CandidateFrame()
    private var bestPushup = CandidateFrame()
    private var bestSquat = CandidateFrame()
    private var bestBoxing = CandidateFrame()
    private var latestSummary = VideoMotionSummary()
    private var pushUpGateState = PushUpGateState.INVALID
    private var pushUpReadyStreak = 0
    private var pushUpInvalidStreak = 0
    private var pushUpDriftStreak = 0
    private var pushUpCountOffset = 0
    private var pushUpCountingActivated = false
    private var livePushUpCount = 0
    private var livePushUpDownStreak = 0
    private var livePushUpUpStreak = 0
    private var livePushUpIsDown = false
    private var liveModelCount = 0
    private var liveModelDownStreak = 0
    private var liveModelUpStreak = 0
    private var liveModelIsDown = false
    private var liveModelAction = "warming_up"
    private var liveModelStage = "warming_up"
    private var lastValidSummary: VideoMotionSummary? = null
    private var processedFrameCount = 0
    private var skippedFrameCount = 0
    private var lastPerfLogMs = 0L
    private var lastProcessedIntervalMs = 0L
    private val runtimeLog = StringBuilder()
    private var boxingCounter = BoxingCounter()
    private val boxingSignals = mutableListOf<Float>()
    // 分运动计数账本与段起点：切换时把当前段展示累计值入账，
    // finish() 只对当前段做聚合推理，再与账本合并输出各运动最终次数。
    private val repsBySport = linkedMapOf<String, Int>()
    private var segmentStartSampleIndex = 0
    private var segmentStartMotionIndex = 0
    private val realtimeCoach = RealtimeCoach()
    private var liveSquatCount = 0
    private var liveSquatDownStreak = 0
    private var liveSquatUpStreak = 0
    private var liveSquatIsDown = false
    private val squatSignals = mutableListOf<Float>()
    // 俯卧撑展示值下限：无效帧时尾部窗口摘要可能塌到 0，
    // 展示/入账不得低于身体有效时已达到的累计值（否则 UI 大数字会闪 0）。
    private var liveShownFloor = 0

    // finish() 在主线程执行聚合时，CameraX 分析回调是异步 unbind 的，
    // 迟到帧仍会往 samples 列表写入，与主线程遍历互撞（CME 崩溃）。
    // 置位后 processFrame 直接丢帧，finish() 内一律使用冻结快照。
    @Volatile
    private var finished = false

    @Synchronized
    fun recentFrames(maxCount: Int = 6): List<SampledPoseFrame> = sampledPoseFrames.takeLast(maxCount)

    /**
     * 教练问答规则兜底用：暴露最近的帧样本（髋/膝角度、检测分），
     * 大模型推理退化重试仍失败时据此给出规则化纠正建议。
     */
    @Synchronized
    fun recentSamples(maxCount: Int = 90): List<ExerciseFrameSample> = samples.takeLast(maxCount)

    /**
     * 当前段的实时摘要，供教练问答等取运动/次数上下文。
     * uiState.motionSummary 在实时训练中始终为 null（只在结束后才赋值），
     * 问答必须从这里拿当前运动的摘要，否则 prompt 缺失运动上下文。
     */
    @Synchronized
    fun currentSummary(): VideoMotionSummary {
        val summary = latestSummary
        // 推理尚未收敛时（如语音切换运动后的瞬间）退回用户当前选定的
        // 运动模式，避免问答上下文缺失或停留在上一个运动。
        return if (summary.inferredSportType == "unknown" && activeSportType != "auto") {
            summary.copy(inferredSportType = activeSportType)
        } else {
            summary
        }
    }

    /**
     * 运行中切换计数模式（语音“切换深蹲”）。顺序：先把当前段展示累计值入账，
     * 再重置目标运动状态机，最后翻转 activeSportType——“先入账再重置”
     * 保证在途计数不丢不重。未实际切换（同模式/已结束）返回 false，
     * 调用方据此决定语音话术。
     */
    @Synchronized
    fun switchSport(newSport: String): Boolean {
        if (finished || newSport == activeSportType) return false
        val previous = activeSportType
        val shownCount = latestSummary.repetitionCount
        if (shownCount > 0) {
            repsBySport[previous] = (repsBySport[previous] ?: 0) + shownCount
        }
        resetLiveStateFor(newSport)
        segmentStartSampleIndex = samples.size
        segmentStartMotionIndex = motionSamples.size
        activeSportType = newSport
        recordLog("sport_switch from=$previous to=$newSport banked_reps=$shownCount")
        return true
    }

    /** 各运动累计次数（账本 + 当前段展示值），供 UI 实时显示“深蹲10 · 俯卧撑8”。 */
    @Synchronized
    fun liveRepsBySport(): Map<String, Int> {
        val merged = linkedMapOf<String, Int>()
        merged.putAll(repsBySport)
        val shown = latestSummary.repetitionCount
        if (shown > 0) {
            merged[activeSportType] = (merged[activeSportType] ?: 0) + shown
        }
        return merged
    }

    private fun livePerSportReps(): Map<String, Int> =
        if (repsBySport.isEmpty()) emptyMap() else liveRepsBySport()

    private fun resetLiveStateFor(sport: String) {
        when (sport) {
            "squat" -> {
                liveSquatCount = 0
                liveSquatDownStreak = 0
                liveSquatUpStreak = 0
                liveSquatIsDown = false
                squatSignals.clear()
            }
            "push_up" -> {
                livePushUpCount = 0
                livePushUpDownStreak = 0
                livePushUpUpStreak = 0
                livePushUpIsDown = false
                liveModelCount = 0
                liveModelDownStreak = 0
                liveModelUpStreak = 0
                liveModelIsDown = false
                liveModelAction = "warming_up"
                liveModelStage = "warming_up"
                pushUpGateState = PushUpGateState.INVALID
                pushUpReadyStreak = 0
                pushUpInvalidStreak = 0
                pushUpDriftStreak = 0
                pushUpCountOffset = 0
                pushUpCountingActivated = false
            }
            "boxing" -> {
                boxingCounter = BoxingCounter()
                boxingSignals.clear()
            }
        }
        liveShownFloor = 0
        lastValidSummary = null
        latestSummary = VideoMotionSummary()
    }

    fun processFrame(frame: Bitmap, timestampMs: Long): LiveWorkoutMetrics? {
        if (finished) return null
        if (startTimestampMs == 0L) {
            startTimestampMs = timestampMs
            recordLog("session_start timestamp_ms=$timestampMs forced_sport=$activeSportType")
        }
        if (lastSampleTimestampMs != 0L && timestampMs - lastSampleTimestampMs < PoseSamplingConfig.SAMPLE_INTERVAL_MS) {
            skippedFrameCount += 1
            return null
        }
        lastProcessedIntervalMs = if (lastSampleTimestampMs == 0L) {
            0L
        } else {
            timestampMs - lastSampleTimestampMs
        }
        lastSampleTimestampMs = timestampMs
        processedFrameCount += 1
        val processStartMs = SystemClock.elapsedRealtime()

        val elapsedMs = max(0L, timestampMs - startTimestampMs)
        val estimate = poseEstimator(frame, elapsedMs)
        val sample = ExerciseAnalyzer.buildFrameSample(elapsedMs, estimate)
        samples += sample
        val coachCue = realtimeCoach.evaluate(sample, activeSportType)
        // 直接接管分析器新建的位图 (回调后不再被使用)，避免每帧 1.2MB 的冗余 copy。
        sampledPoseFrames += SampledPoseFrame(
            timeMs = elapsedMs,
            bitmap = frame,
            poseEstimate = estimate
        )

        val qualityPriority = estimate.score * 1000f - elapsedMs / 1000f
        bestQuality = bestQuality.promoteIfBetter(qualityPriority, frame, estimate, elapsedMs)

        // Hero images should capture the deepest stable action, not simply the
        // frame with the largest detector score. Detector quality breaks ties.
        val squatPriority = squatHeroPriority(sample)
        bestSquat = bestSquat.promoteIfBetter(squatPriority, frame, estimate, elapsedMs)

        val pushupPriority = pushUpHeroPriority(sample)
        bestPushup = bestPushup.promoteIfBetter(pushupPriority, frame, estimate, elapsedMs)

        val boxingPriority = BoxingCounter.bestShotPriority(estimate)
        bestBoxing = bestBoxing.promoteIfBetter(boxingPriority, frame, estimate, elapsedMs)

        if (activeSportType == "boxing") {
            val boxing = boxingCounter.update(estimate)
            boxingSignals += boxing.signal
            latestSummary = VideoMotionSummary(
                inferredSportType = "boxing",
                repetitionCount = boxing.totalCount,
                stageHint = boxing.hint,
                confidence = boxing.confidence,
                debug = "boxing_left=${boxing.leftCount} boxing_right=${boxing.rightCount}",
                sampleTimesMs = samples.map { it.timeMs },
                activeSignal = boxingSignals.toList()
            )
            val metrics = WorkoutInsights.buildSummary(latestSummary, samples, estimate.qualityHint, "boxing")
            return LiveWorkoutMetrics(
                repetitionCount = boxing.totalCount,
                confidence = boxing.confidence,
                inferredSportType = "boxing",
                waveform = boxingSignals.takeLast(64),
                elapsedMs = elapsedMs,
                poseEstimate = estimate,
                gateState = "boxing",
                gateReason = boxing.hint,
                bodyValid = boxing.bodyVisible,
                debug = latestSummary.debug,
                calories = metrics.calories,
                averageRepSeconds = metrics.averageRepSeconds,
                overlayBitmap = PoseDebugRenderer.renderThumbnail(frame, estimate, "${boxing.totalCount} punches", 540, false),
                sourceWidth = frame.width,
                sourceHeight = frame.height,
                leftPunchCount = boxing.leftCount,
                rightPunchCount = boxing.rightCount,
                perSportReps = livePerSportReps()
            )
        }

        if (activeSportType == "squat") {
            // 深蹲专属实时路径：膝盖角累计状态机。尾部窗口规则计数只适合
            // finish() 的完整序列，实时界面必须用只增不减的累计计数，
            // 否则停止前数字会随窗口滑动而缩水（与俯卧撑同理）。
            updateLiveSquatCounter(sample)
            val squatBend = (180f - sample.squatAngle.safeAngle()).coerceAtLeast(0f)
            squatSignals += squatBend
            val stageHint = when {
                sample.score < 0.25f -> "退后一点，让整条腿进入画面"
                sample.squatAngle.safeAngle() <= 110f -> "已蹲到底部，起身完成一次"
                liveSquatIsDown -> "保持膝盖方向与脚尖一致，起身"
                else -> "站姿已锁定，开始下蹲"
            }
            latestSummary = VideoMotionSummary(
                inferredSportType = "squat",
                repetitionCount = liveSquatCount,
                stageHint = stageHint,
                confidence = estimate.score,
                debug = "squat_live count=$liveSquatCount angle=${"%.1f".format(sample.squatAngle)} down=$liveSquatIsDown",
                sampleTimesMs = samples.map { it.timeMs },
                activeSignal = squatSignals.toList(),
                representativeAngle = sample.squatAngle
            )
            val metrics = WorkoutInsights.buildSummary(latestSummary, samples, estimate.qualityHint, "squat")
            return LiveWorkoutMetrics(
                repetitionCount = liveSquatCount,
                confidence = estimate.score,
                inferredSportType = "squat",
                waveform = squatSignals.takeLast(64),
                elapsedMs = elapsedMs,
                poseEstimate = estimate,
                gateState = if (liveSquatIsDown) "down" else "up",
                gateReason = stageHint,
                bodyValid = sample.score >= 0.25f,
                debug = latestSummary.debug,
                calories = metrics.calories,
                averageRepSeconds = metrics.averageRepSeconds,
                overlayBitmap = PoseDebugRenderer.renderThumbnail(frame, estimate, "${liveSquatCount} reps", 540, false),
                sourceWidth = frame.width,
                sourceHeight = frame.height,
                coachCue = coachCue,
                perSportReps = livePerSportReps()
            )
        }

        val bodyVisibilityDecision = if (shouldValidateFullBody()) {
            evaluateBodyVisibility(frame, estimate)
        } else {
            null
        }
        val bodyIsUsable = bodyVisibilityDecision?.valid != false
        if (activeSportType != "squat" && bodyIsUsable) {
            updateLivePushUpCounter(sample)
        }
        if (activeSportType == "auto" && bodyIsUsable) {
            motionSamples += sample
        }
        val gateDecision = when {
            shouldGatePushUp() && bodyVisibilityDecision?.valid == false -> PushUpGateDecision(
                valid = false,
                ready = false,
                reason = bodyVisibilityDecision.reason
            )
            shouldGatePushUp() -> evaluatePushUpGate(frame, estimate, sample)
            else -> null
        }
        val summaryInput = when {
            shouldGatePushUp() && bodyVisibilityDecision?.valid == false -> motionSamples
            !shouldGatePushUp() -> samples
            gateDecision?.valid == true -> {
                motionSamples += sample
                motionSamples
            }
            activeSportType == "auto" -> motionSamples
            else -> motionSamples
        }

        // Do not rerun the complete historical sliding-window inference on
        // every camera frame. That is suitable for finish(), but it grows as
        // O(n^2) during a live session and causes CameraX frame drops. The
        // live path uses the rule summary for the recent tail and the single
        // newest MNN window below; finish() still runs the full sequence.
        val recentSummaryInput = summaryInput.takeLast(NativeRepCounter.SEQ_LEN * 2)
        val tailRuleSummary = ExerciseAnalyzer.analyze(recentSummaryInput, activeSportType)
        val rawSummary = tailRuleSummary.copy(
            debug = "live_tail=${recentSummaryInput.size} | ${tailRuleSummary.debug}"
        )
        if (bodyIsUsable && rawSummary.inferredSportType == "push_up") {
            lastValidSummary = rawSummary
        }
        // Invalid/head-only frames must not advance the model state machine.
        val modelCount = if (bodyIsUsable) updateLiveModelCounter() else liveModelCount
        latestSummary = when {
            gateDecision != null -> applyPushUpGate(rawSummary, gateDecision)
            bodyVisibilityDecision?.valid == false && shouldBlockByBodyVisibility(rawSummary) -> rawSummary.copy(
                inferredSportType = lastValidSummary?.inferredSportType ?: "unknown",
                repetitionCount = lastValidSummary?.repetitionCount ?: 0,
                confidence = 0f,
                stageHint = bodyVisibilityDecision.reason,
                debug = "${rawSummary.debug} | body_gate=invalid | frozen_count=${lastValidSummary?.repetitionCount ?: 0} | ${bodyVisibilityDecision.reason}"
            )
            else -> rawSummary
        }
        if (repCounter == null && activeSportType == "auto" && livePushUpCount > 0) {
            latestSummary = latestSummary.copy(
                inferredSportType = "push_up",
                repetitionCount = max(latestSummary.repetitionCount, livePushUpCount),
                stageHint = "Live push-up count is active",
                debug = "${latestSummary.debug} | live_push_count=$livePushUpCount"
            )
        }
        // A model prediction is not allowed to bypass the body-visibility gate.
        // This is especially important in auto mode: a close-up face/torso can
        // look like a push-up to the temporal model, but it is not valid input.
        if (bodyIsUsable && latestSummary.repetitionCount == 0 && modelCount > 0 && activeSportType != "squat") {
            latestSummary = latestSummary.copy(
                inferredSportType = "push_up",
                repetitionCount = max(latestSummary.repetitionCount, modelCount),
                stageHint = "MNN sliding-window count is active",
                debug = "${latestSummary.debug} | mnn_live_count=$modelCount"
            )
        }

        // The live display is cumulative. The tail rule summary is only a
        // short diagnostic signal and must not replace the count accumulated
        // by the live state machines.
        if (bodyIsUsable && activeSportType != "squat") {
            val cumulativeCount = max(livePushUpCount, liveModelCount)
            if (activeSportType == "auto") {
                // A short tail rule summary can count a noisy head movement.
                // Auto live display must use only cumulative state machines.
                latestSummary = latestSummary.copy(
                    inferredSportType = if (cumulativeCount > 0) "push_up" else "unknown",
                    repetitionCount = cumulativeCount,
                    stageHint = if (cumulativeCount > 0) "Live counting is active" else latestSummary.stageHint,
                    debug = "${latestSummary.debug} | auto_live_cumulative=$cumulativeCount"
                )
            } else if (cumulativeCount > latestSummary.repetitionCount) {
                latestSummary = latestSummary.copy(
                    inferredSportType = "push_up",
                    repetitionCount = cumulativeCount,
                    stageHint = "Live MNN window is active",
                    debug = "${latestSummary.debug} | cumulative_live_count=$cumulativeCount"
                )
            }
        }
        // 无效帧（人离开/起身对手机说话）不允许把展示计数拉回 0：
        // 记住身体有效时的峰值作为下限，切换运动时随状态机一起重置。
        if (bodyIsUsable) {
            if (latestSummary.repetitionCount > liveShownFloor) {
                liveShownFloor = latestSummary.repetitionCount
            }
        } else if (latestSummary.repetitionCount < liveShownFloor) {
            latestSummary = latestSummary.copy(
                repetitionCount = liveShownFloor,
                debug = "${latestSummary.debug} | shown_floor=$liveShownFloor"
            )
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastPerfLogMs >= 2000L) {
            lastPerfLogMs = now
            recordLog(
                "frames=$processedFrameCount skipped=$skippedFrameCount " +
                    "sample_interval_ms=$lastProcessedIntervalMs " +
                    "samples=${samples.size} motion=${motionSamples.size} " +
                    "mnn_action=$liveModelAction mnn_stage=$liveModelStage " +
                    "mnn_count=$liveModelCount rule_count=$livePushUpCount " +
                    "shown=${latestSummary.repetitionCount} " +
                    "process_ms=${SystemClock.elapsedRealtime() - processStartMs}"
            )
        }

        val summaryForMetrics = WorkoutInsights.buildSummary(latestSummary, samples, estimate.qualityHint)
        val overlayLabel = when {
            latestSummary.repetitionCount > 0 -> "${latestSummary.repetitionCount} reps"
            gateDecision != null -> pushUpGateState.name.lowercase()
            bodyVisibilityDecision?.valid == false -> "invalid"
            else -> "tracking"
        }

        return LiveWorkoutMetrics(
            repetitionCount = latestSummary.repetitionCount,
            confidence = latestSummary.confidence,
            inferredSportType = latestSummary.inferredSportType,
            waveform = latestSummary.activeSignal.takeLast(64),
            elapsedMs = elapsedMs,
            poseEstimate = estimate,
            gateState = pushUpGateState.name.lowercase(),
            gateReason = latestSummary.stageHint,
            bodyValid = bodyIsUsable,
            debug = "${latestSummary.debug} | mnn_action=$liveModelAction mnn_stage=$liveModelStage mnn_live_count=$liveModelCount window=${samples.size}/${NativeRepCounter.SEQ_LEN}",
            calories = summaryForMetrics.calories,
            averageRepSeconds = summaryForMetrics.averageRepSeconds,
            overlayBitmap = PoseDebugRenderer.renderThumbnail(
                source = frame,
                poseEstimate = estimate,
                sourceLabel = overlayLabel,
                maxWidth = 540,
                withHeader = false
            ),
            sourceWidth = frame.width,
            sourceHeight = frame.height,
            coachCue = coachCue,
            perSportReps = livePerSportReps()
        )
    }

    fun finish(): LiveWorkoutSnapshot? {
        finished = true
        // 冻结快照：方法体内以下名字全部指向不可变副本，
        // 与相机线程的迟到写入彻底隔离。
        val allSamples = this.samples.toList()
        val allMotionSamples = this.motionSamples.toList()
        val sampledPoseFrames = this.sampledPoseFrames.toList()
        if (allSamples.isEmpty()) {
            recordLog("session_finish empty_samples=true")
            return null
        }
        // 多运动：聚合推理只用当前段样本，避免跨段串计数；
        // 单运动会话段起点为 0，与全序列等价。
        val samples = allSamples.subList(minOf(segmentStartSampleIndex, allSamples.size), allSamples.size)
        val motionSamples = allMotionSamples.subList(minOf(segmentStartMotionIndex, allMotionSamples.size), allMotionSamples.size)
        val summaryInput = if (shouldGatePushUp() || activeSportType == "auto") motionSamples else samples
        val rawSummary = if (activeSportType == "boxing") {
            latestSummary
        } else if (
            activeSportType == "auto" && motionSamples.size < MIN_AUTO_VALID_SAMPLES
        ) {
            VideoMotionSummary(
                inferredSportType = "unknown",
                repetitionCount = 0,
                stageHint = "Keep your shoulders, wrists, hips and legs visible before counting",
                confidence = 0f,
                debug = "auto_body_evidence_insufficient motion=${motionSamples.size}/$MIN_AUTO_VALID_SAMPLES"
            )
        } else if (summaryInput.isEmpty()) {
            VideoMotionSummary(
                inferredSportType = activeSportType,
                repetitionCount = 0,
                debug = "segment_empty_after_switch=true"
            )
        } else {
            RepCounterInference.inferMotionSummary(summaryInput, repCounter, activeSportType)
        }
        latestSummary = if (shouldGatePushUp()) finalizePushUpSummary(rawSummary) else rawSummary
        if (activeSportType == "auto") {
            // Keep the report consistent with the number shown during this
            // session. The full-sequence vote is retained in debug, but it is
            // a different aggregation path and must not replace live count.
            val liveCount = max(liveModelCount, livePushUpCount)
            if (liveCount > 0) {
                latestSummary = latestSummary.copy(
                    inferredSportType = "push_up",
                    repetitionCount = liveCount,
                    debug = "${latestSummary.debug} | unified_live_count=$liveCount"
                )
            }
        }
        if (activeSportType == "squat") {
            // 同俯卧撑：战报不得低于实时界面展示过的累计数。
            if (liveSquatCount > latestSummary.repetitionCount) {
                latestSummary = latestSummary.copy(
                    inferredSportType = "squat",
                    repetitionCount = liveSquatCount,
                    debug = "${latestSummary.debug} | squat_live_floor=$liveSquatCount"
                )
            }
        }
        if (activeSportType == "push_up") {
            // 战报不得低于实时界面展示过的累计数：全屏滑窗投票与实时状态机
            // 是两套聚合路径，采样稀疏时投票结果可能反而更低，用户会看到
            // "停止后数字缩水"。以实时累计值为下限保证两处一致。
            val liveCount = max(liveModelCount, livePushUpCount)
            if (liveCount > latestSummary.repetitionCount) {
                latestSummary = latestSummary.copy(
                    inferredSportType = "push_up",
                    repetitionCount = liveCount,
                    debug = "${latestSummary.debug} | live_floor=$liveCount"
                )
            }
        }
        // 多运动账本合并：账本 + 当前段 = 各运动最终次数；
        // 单运动会话账本为空，activeTotal == 当前段次数，行为不变。
        val perSportReps = linkedMapOf<String, Int>()
        perSportReps.putAll(repsBySport)
        val segmentReps = latestSummary.repetitionCount
        val activeTotal = (repsBySport[activeSportType] ?: 0) + segmentReps
        if (activeTotal > 0) {
            perSportReps[activeSportType] = activeTotal
        }
        if (activeTotal != segmentReps) {
            latestSummary = latestSummary.copy(
                repetitionCount = activeTotal,
                debug = "${latestSummary.debug} | multi_sport_total=$activeTotal segment=$segmentReps"
            )
        }
        recordLog(
            "session_finish samples=${allSamples.size} segment=${samples.size} motion=${motionSamples.size} " +
                "final_count=${latestSummary.repetitionCount} per_sport=$perSportReps " +
                "final_action=${latestSummary.inferredSportType} " +
                "live_mnn_count=$liveModelCount live_rule_count=$livePushUpCount " +
                "debug=${latestSummary.debug}"
        )

        val representative = when (latestSummary.inferredSportType) {
            // 深蹲高光必须是“蹲到底”的帧：直接扫全序列找膝盖角最小且
            // 姿态可信的帧，而不是依赖逐帧打擂（站直帧可能因检测分高胜出）。
            "squat" -> deepestSquatHeroFrame(allSamples, sampledPoseFrames)
                ?: bestSquat.takeIf { it.bitmap != null }
                ?: bestQuality
            "push_up" -> deepestPushupHeroFrame(allSamples, sampledPoseFrames)
                ?: bestPushup.takeIf { it.bitmap != null }
                ?: bestQuality
            "boxing" -> deepestBoxingHeroFrame(allSamples, sampledPoseFrames)
                ?: bestBoxing.takeIf { it.bitmap != null }
                ?: bestQuality
            else -> bestQuality
        }
        val frame = representative.bitmap ?: return null
        val estimate = representative.estimate ?: return null
        val candidateFrames = buildCandidateFrames(representative)
        return LiveWorkoutSnapshot(
            bestFrame = frame,
            bestPoseEstimate = estimate,
            motionSummary = latestSummary,
            frameSamples = allSamples,
            sampledPoseFrames = sampledPoseFrames,
            candidateFrames = candidateFrames,
            sourceLabel = "Live workout ${latestSummary.inferredSportType} ${latestSummary.repetitionCount} reps",
            runtimeLog = runtimeLog.toString(),
            coachEvents = realtimeCoach.snapshot(),
            perSportReps = perSportReps
        )
    }

    private fun recordLog(message: String) {
        Log.i(TAG, message)
        runtimeLog.append(message).append('\n')
    }

    private fun shouldValidateFullBody(): Boolean = activeSportType == "push_up" || activeSportType == "auto"

    private fun shouldGatePushUp(): Boolean = activeSportType == "push_up"

    private fun shouldBlockByBodyVisibility(summary: VideoMotionSummary): Boolean {
        return when (activeSportType) {
            "push_up" -> true
            "auto" -> summary.inferredSportType == "push_up"
            else -> false
        }
    }

    private fun applyPushUpGate(
        rawSummary: VideoMotionSummary,
        decision: PushUpGateDecision
    ): VideoMotionSummary {
        when {
            !decision.valid -> {
                pushUpInvalidStreak += 1
                pushUpReadyStreak = 0
                pushUpDriftStreak = 0
                if (pushUpInvalidStreak >= PUSHUP_INVALID_STREAK) {
                    pushUpGateState = PushUpGateState.INVALID
                }
            }

            decision.ready -> {
                pushUpInvalidStreak = 0
                pushUpDriftStreak = 0
                pushUpReadyStreak += 1
                if (!pushUpCountingActivated) {
                    if (pushUpReadyStreak >= PUSHUP_READY_STREAK) {
                        pushUpCountingActivated = true
                        pushUpCountOffset = rawSummary.repetitionCount
                        pushUpGateState = PushUpGateState.COUNTING
                    } else {
                        pushUpGateState = PushUpGateState.READY
                    }
                } else {
                    pushUpGateState = PushUpGateState.COUNTING
                }
            }

            else -> {
                pushUpInvalidStreak = 0
                pushUpReadyStreak = 0
                pushUpDriftStreak += 1
                if (!pushUpCountingActivated || pushUpDriftStreak >= PUSHUP_DRIFT_STREAK) {
                    pushUpGateState = PushUpGateState.READY
                }
            }
        }

        val adjustedReps = if (pushUpCountingActivated) {
            max(0, rawSummary.repetitionCount - pushUpCountOffset)
        } else {
            0
        }
        val gateReason = when (pushUpGateState) {
            PushUpGateState.INVALID -> decision.reason
            PushUpGateState.READY -> {
                if (pushUpCountingActivated) {
                    "Pose drift detected, return to a stable plank to continue counting"
                } else if (decision.ready) {
                    "Ready pose locked, hold steady for a moment"
                } else {
                    decision.reason
                }
            }
            PushUpGateState.COUNTING -> "Push-up counting is active"
        }

        return rawSummary.copy(
            inferredSportType = if (pushUpCountingActivated || decision.ready) "push_up" else "unknown",
            repetitionCount = adjustedReps,
            stageHint = gateReason,
            debug = "${rawSummary.debug} | gate=${pushUpGateState.name.lowercase()} | $gateReason"
        )
    }

    private fun finalizePushUpSummary(rawSummary: VideoMotionSummary): VideoMotionSummary {
        if (!pushUpCountingActivated) {
            return rawSummary.copy(
                inferredSportType = "unknown",
                repetitionCount = 0,
                stageHint = "Push-up counting never activated because ready pose was not stable",
                debug = "${rawSummary.debug} | gate=inactive"
            )
        }
        return rawSummary.copy(
            inferredSportType = "push_up",
            repetitionCount = max(0, rawSummary.repetitionCount - pushUpCountOffset),
            stageHint = rawSummary.stageHint.ifBlank { "Push-up session completed" },
            debug = "${rawSummary.debug} | gate=final"
        )
    }

    private fun evaluatePushUpGate(
        frame: Bitmap,
        estimate: PoseEstimate,
        sample: ExerciseFrameSample
    ): PushUpGateDecision {
        val bodyVisibility = evaluateBodyVisibility(frame, estimate)
        if (!bodyVisibility.valid) {
            return PushUpGateDecision(
                valid = false,
                ready = false,
                reason = bodyVisibility.reason
            )
        }
        if (sample.torsoHorizontal < 0.55f) {
            return PushUpGateDecision(
                valid = true,
                ready = false,
                reason = "Rotate into a clearer side view and keep your torso horizontal"
            )
        }
        if (sample.torsoLinearity < 0.45f) {
            return PushUpGateDecision(
                valid = true,
                ready = false,
                reason = "Straighten shoulder, hip and ankle into one line"
            )
        }
        if (sample.pushupAngle.safeAngle() < 125f) {
            return PushUpGateDecision(
                valid = true,
                ready = false,
                reason = "Extend your arms into the start plank before counting"
            )
        }
        return PushUpGateDecision(
            valid = true,
            ready = true,
            reason = "Push-up ready pose detected"
        )
    }

    /**
     * Cumulative squat counter on the knee angle stream. Mirrors the push-up
     * live counter: only counts on a confirmed down→up transition, and never
     * decreases, so the on-screen number stays stable while frames stream in.
     */
    private fun updateLiveSquatCounter(sample: ExerciseFrameSample) {
        if (sample.score < 0.25f) {
            liveSquatDownStreak = 0
            liveSquatUpStreak = 0
            return
        }

        val angle = sample.squatAngle.safeAngle()
        if (angle <= 110f) {
            liveSquatDownStreak += 1
            liveSquatUpStreak = 0
            if (liveSquatDownStreak >= 2) {
                liveSquatIsDown = true
            }
            return
        }

        if (angle >= 152f) {
            liveSquatUpStreak += 1
            liveSquatDownStreak = 0
            if (liveSquatIsDown && liveSquatUpStreak >= 2) {
                liveSquatCount += 1
                liveSquatIsDown = false
                liveSquatUpStreak = 0
            }
            return
        }

        liveSquatDownStreak = 0
        liveSquatUpStreak = 0
    }

    private fun updateLivePushUpCounter(sample: ExerciseFrameSample) {
        if (sample.torsoHorizontal < 0.55f || sample.torsoLinearity < 0.40f) {
            livePushUpDownStreak = 0
            livePushUpUpStreak = 0
            return
        }

        val angle = sample.pushupAngle.safeAngle()
        if (angle <= 112f) {
            livePushUpDownStreak += 1
            livePushUpUpStreak = 0
            if (livePushUpDownStreak >= 2) {
                livePushUpIsDown = true
            }
            return
        }

        if (angle >= 148f) {
            livePushUpUpStreak += 1
            livePushUpDownStreak = 0
            if (livePushUpIsDown && livePushUpUpStreak >= 2) {
                livePushUpCount += 1
                livePushUpIsDown = false
                livePushUpUpStreak = 0
            }
            return
        }

        livePushUpDownStreak = 0
        livePushUpUpStreak = 0
    }

    /**
     * Runs rep_counter.mnn on the newest 32-frame window. The historical
     * batch vote is still used for the final report, while this state machine
     * exposes the MNN result immediately during a live session.
     */
    private fun updateLiveModelCounter(): Int {
        if (repCounter == null || samples.size < NativeRepCounter.SEQ_LEN) {
            liveModelAction = if (repCounter == null) "unavailable" else "warming_up"
            liveModelStage = if (repCounter == null) "unavailable" else "warming_up"
            return liveModelCount
        }
        val start = samples.size - NativeRepCounter.SEQ_LEN
        val flat = FloatArray(NativeRepCounter.SEQ_LEN * NativeRepCounter.FEATURE_DIM)
        var cursor = 0
        for (index in start until samples.size) {
            val feature = RepCounterInference.buildFrameFeature(
                samples[index],
                samples.getOrNull(index - 1)
            )
            feature.forEach { flat[cursor++] = it }
        }
        val result = repCounter.inferWindow(flat) ?: run {
            liveModelAction = "infer_failed"
            liveModelStage = "unknown"
            return liveModelCount
        }
        liveModelAction = when (result.actionId()) {
            1 -> "push_up"
            2 -> "sit_up"
            else -> "background"
        }
        if (result.actionId() != 1) {
            liveModelStage = "background"
            return liveModelCount
        }

        val stage = result.stageIds().lastOrNull() ?: return liveModelCount
        liveModelStage = when (stage) {
            1 -> "up"
            2 -> "down"
            3 -> "transition"
            else -> "background"
        }
        when (stage) {
            2 -> {
                liveModelDownStreak += 1
                liveModelUpStreak = 0
                if (liveModelDownStreak >= 2) {
                    liveModelIsDown = true
                }
            }

            1 -> {
                liveModelUpStreak += 1
                liveModelDownStreak = 0
                if (liveModelIsDown && liveModelUpStreak >= 2) {
                    liveModelCount += 1
                    liveModelIsDown = false
                    liveModelUpStreak = 0
                }
            }

            else -> {
                liveModelDownStreak = 0
                liveModelUpStreak = 0
            }
        }
        return liveModelCount
    }

    private fun evaluateBodyVisibility(
        frame: Bitmap,
        estimate: PoseEstimate
    ): BodyVisibilityDecision {
        if (estimate.score < 0.30f) {
            return BodyVisibilityDecision(
                valid = false,
                reason = "Pose confidence is too low, move fully into frame"
            )
        }

        // A point-count-only gate can accept hallucinated shoulder/elbow points
        // on a close-up face. Require a visible shoulder-wrist-hip chain.
        val bodyKeypoints = (5..16).toList()
        val bodyVisible = bodyKeypoints.count { hasConfidentPoint(estimate, it, 0.20f) }
        val nonHeadVisible = (7..16).count { hasConfidentPoint(estimate, it, 0.20f) }
        val shoulderVisible = (5..6).any { hasConfidentPoint(estimate, it, 0.30f) }
        val wristVisible = (9..10).any { hasConfidentPoint(estimate, it, 0.30f) }
        val hipVisible = (11..12).any { hasConfidentPoint(estimate, it, 0.30f) }
        val visibleSpan = visibleHeightRatio(frame, estimate)

        if (
            bodyVisible < 4 ||
            nonHeadVisible < 3 ||
            !shoulderVisible ||
            !wristVisible ||
            !hipVisible ||
            visibleSpan < 0.18f
        ) {
            return BodyVisibilityDecision(
                valid = false,
                reason = "Show more than your head so the AI can read your body motion"
            )
        }
        return BodyVisibilityDecision(
            valid = true,
            reason = "Body motion is visible"
        )
    }

    private fun hasConfidentPoint(
        estimate: PoseEstimate,
        index: Int,
        threshold: Float
    ): Boolean = estimate.keypoints.getOrNull(index)?.confidence?.let { it >= threshold } == true

    private fun visibleHeightRatio(frame: Bitmap, estimate: PoseEstimate): Float {
        val visible = estimate.keypoints.filter { it.confidence >= 0.20f }
        if (visible.size < 6) return 0f
        val minY = visible.minOf { it.y }
        val maxY = visible.maxOf { it.y }
        return ((maxY - minY) / frame.height.toFloat()).coerceIn(0f, 1f)
    }

    private fun isBodyClippedNearEdge(frame: Bitmap, estimate: PoseEstimate): Boolean {
        val visible = estimate.keypoints.filter { it.confidence >= 0.20f }
        if (visible.size < 6) return true
        val marginX = frame.width * 0.05f
        val marginY = frame.height * 0.05f
        val minX = visible.minOf { it.x }
        val maxX = visible.maxOf { it.x }
        val minY = visible.minOf { it.y }
        val maxY = visible.maxOf { it.y }
        return minX <= marginX || maxX >= frame.width - marginX || minY <= marginY || maxY >= frame.height - marginY
    }

    /**
     * 全序列扫描选深蹲高光帧：只接受膝盖角有限且真正蹲下（<=135°）的帧，
     * 深度主导、检测分决胜。samples 与 sampledPoseFrames 逐帧同序写入。
     */
    private fun deepestSquatHeroFrame(
        allSamples: List<ExerciseFrameSample>,
        frames: List<SampledPoseFrame>
    ): CandidateFrame? {
        var best: CandidateFrame? = null
        allSamples.forEachIndexed { index, sample ->
            val angle = sample.squatAngle
            if (!angle.isFinite() || angle > 135f) return@forEachIndexed
            if (sample.score < 0.30f) return@forEachIndexed
            val frame = frames.getOrNull(index) ?: return@forEachIndexed
            val priority = squatHeroPriority(sample)
            val current = best
            if (current == null || priority > current.priority) {
                best = CandidateFrame(frame.bitmap, frame.poseEstimate, frame.timeMs, priority)
            }
        }
        return best
    }

    /**
     * 全序列扫描选俯卧撑高光帧：必须是“肘部弯曲、躯干水平趴着”的最低点帧，
     * 且肩/腕/髓都在画面内——只拍到腿的帧关键点错位，不得入选。
     */
    private fun deepestPushupHeroFrame(
        allSamples: List<ExerciseFrameSample>,
        frames: List<SampledPoseFrame>
    ): CandidateFrame? {
        var best: CandidateFrame? = null
        allSamples.forEachIndexed { index, sample ->
            val angle = sample.pushupAngle
            if (!angle.isFinite() || angle > 130f) return@forEachIndexed
            if (sample.score < 0.30f) return@forEachIndexed
            if (sample.torsoHorizontal < 0.5f) return@forEachIndexed
            val frame = frames.getOrNull(index) ?: return@forEachIndexed
            val estimate = frame.poseEstimate
            val shoulderVisible = (5..6).any { hasConfidentPoint(estimate, it, 0.30f) }
            val wristVisible = (9..10).any { hasConfidentPoint(estimate, it, 0.30f) }
            val hipVisible = (11..12).any { hasConfidentPoint(estimate, it, 0.30f) }
            if (!shoulderVisible || !wristVisible || !hipVisible) return@forEachIndexed
            val priority = pushUpHeroPriority(sample)
            val current = best
            if (current == null || priority > current.priority) {
                best = CandidateFrame(frame.bitmap, estimate, frame.timeMs, priority)
            }
        }
        return best
    }

    /**
     * 全序列扫描选拳击高光帧：只接受手臂真正伸展（伸展度 >= 门槛）的出拳帧，
     * 防守/垂手帧不得入选；伸展度主导、手臂关键点置信决胜。
     */
    private fun deepestBoxingHeroFrame(
        allSamples: List<ExerciseFrameSample>,
        frames: List<SampledPoseFrame>
    ): CandidateFrame? {
        var best: CandidateFrame? = null
        allSamples.forEachIndexed { index, sample ->
            val frame = frames.getOrNull(index) ?: return@forEachIndexed
            val estimate = frame.poseEstimate
            if (BoxingCounter.strongestExtension(estimate) < BoxingCounter.HERO_MIN_EXTENSION) return@forEachIndexed
            val priority = BoxingCounter.bestShotPriority(estimate)
            if (!priority.isFinite()) return@forEachIndexed
            val current = best
            if (current == null || priority > current.priority) {
                best = CandidateFrame(frame.bitmap, estimate, frame.timeMs, priority)
            }
        }
        return best
    }

    private fun buildCandidateFrames(representative: CandidateFrame): List<SampledPoseFrame> {
        val ordered = buildList {
            add(representative)
            add(bestQuality)
            add(bestPushup)
            add(bestSquat)
            add(bestBoxing)
        }
        val seen = linkedSetOf<String>()
        return ordered.mapNotNull { candidate ->
            val bitmap = candidate.bitmap ?: return@mapNotNull null
            val estimate = candidate.estimate ?: return@mapNotNull null
            val key = "${candidate.timeMs}_${estimate.score}"
            if (!seen.add(key)) return@mapNotNull null
            SampledPoseFrame(
                timeMs = candidate.timeMs,
                bitmap = bitmap,
                poseEstimate = estimate
            )
        }
    }

    private data class CandidateFrame(
        val bitmap: Bitmap? = null,
        val estimate: PoseEstimate? = null,
        val timeMs: Long = 0L,
        val priority: Float = Float.NEGATIVE_INFINITY
    ) {
        fun promoteIfBetter(
            newPriority: Float,
            newBitmap: Bitmap,
            newEstimate: PoseEstimate,
            newTimeMs: Long
        ): CandidateFrame {
            if (newPriority <= priority) return this
            return CandidateFrame(
                newBitmap.copy(newBitmap.config ?: Bitmap.Config.ARGB_8888, false),
                newEstimate,
                newTimeMs,
                newPriority
            )
        }
    }

    private fun Float.safeAngle(): Float = if (isFinite()) coerceIn(0f, 180f) else 180f

    private fun pushUpHeroPriority(sample: ExerciseFrameSample): Float {
        val depth = ((180f - sample.pushupAngle.safeAngle()) / 110f).coerceIn(0f, 1f)
        val poseQuality = sample.score *
            (0.55f + sample.torsoHorizontal * 0.25f + sample.torsoLinearity * 0.20f)
        return depth * 1_000f + poseQuality * 250f
    }

    private fun squatHeroPriority(sample: ExerciseFrameSample): Float {
        val depth = ((180f - sample.squatAngle.safeAngle()) / 100f).coerceIn(0f, 1f)
        return depth * 1_000f + sample.score * 250f
    }
}
