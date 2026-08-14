package com.aisport.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.aisport.exercise.BoxingCounter
import com.aisport.exercise.ExerciseAnalyzer
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.pose.PoseEstimate
import com.aisport.pose.PoseEstimator
import com.aisport.rep.NativeRepCounter
import com.aisport.rep.RepCounterInference
import kotlin.math.max

data class VideoKeyFrameResult(
    val bestFrame: Bitmap,
    val poseEstimate: PoseEstimate,
    val sampledFrames: Int,
    val bestFrameTimeMs: Long,
    val durationMs: Long,
    val motionSummary: VideoMotionSummary,
    val sampledPoseFrames: List<SampledPoseFrame>,
    val frameSamples: List<ExerciseFrameSample>
)

data class SampledPoseFrame(
    val timeMs: Long,
    val bitmap: Bitmap,
    val poseEstimate: PoseEstimate
)

data class VideoMotionSummary(
    val inferredSportType: String = "unknown",
    val repetitionCount: Int = 0,
    val stageHint: String = "",
    val confidence: Float = 0f,
    val debug: String = "",
    val sampleTimesMs: List<Long> = emptyList(),
    val squatAngles: List<Float> = emptyList(),
    val pushupAngles: List<Float> = emptyList(),
    val activeSignal: List<Float> = emptyList(),
    val representativeAngle: Float = 0f
)

object VideoFrameSampler {

    private const val TAG = "VideoFrameSampler"

    fun extractBestFrame(
        context: Context,
        uri: Uri,
        poseEstimator: PoseEstimator,
        repCounter: NativeRepCounter? = null,
        forcedSportType: String = "auto",
        maxFrames: Int = PoseSamplingConfig.DEFAULT_MAX_VIDEO_SAMPLES
    ): VideoKeyFrameResult? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
            val sampleCount = when {
                durationMs > 0L -> {
                    val byInterval = (durationMs / PoseSamplingConfig.SAMPLE_INTERVAL_MS).toInt() + 1
                    minOf(maxFrames, byInterval.coerceAtLeast(8))
                }
                else -> 20
            }

            val samples = mutableListOf<ExerciseFrameSample>()
            val sampledPoseFrames = mutableListOf<SampledPoseFrame>()
            var bestQuality = CandidateFrame()
            var bestSquat = CandidateFrame()
            var bestPushup = CandidateFrame()
            var bestBoxing = CandidateFrame()
            // 硬门槛打擂候选：只接受动作到位的帧，战报图优先从这里选。
            var heroSquat = CandidateFrame()
            var heroPushup = CandidateFrame()
            var heroBoxing = CandidateFrame()

            for (index in 0 until sampleCount) {
                val timeMs = if (durationMs <= 0L) {
                    index * 250L
                } else {
                    (durationMs * index) / max(1, sampleCount - 1)
                }
                val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: continue
                val normalized = normalizeFrame(frame)
                val estimate = poseEstimator.estimateTemporal(normalized, timeMs)
                sampledPoseFrames += SampledPoseFrame(
                    timeMs = timeMs,
                    bitmap = createPreviewBitmap(normalized),
                    poseEstimate = estimate
                )
                val sample = ExerciseAnalyzer.buildFrameSample(timeMs, estimate)
                samples += sample

                val qualityPriority = estimate.score * 1000f - timeMs / 1000f
                bestQuality = bestQuality.promoteIfBetter(qualityPriority, normalized, estimate, timeMs)

                // Select the report image at the movement peak, with pose
                // confidence used only to choose the clearest peak frame.
                val squatPriority = squatHeroPriority(sample)
                bestSquat = bestSquat.promoteIfBetter(squatPriority, normalized, estimate, timeMs)

                val pushupPriority = pushUpHeroPriority(sample)
                bestPushup = bestPushup.promoteIfBetter(pushupPriority, normalized, estimate, timeMs)

                val boxingPriority = BoxingCounter.bestShotPriority(estimate)
                bestBoxing = bestBoxing.promoteIfBetter(boxingPriority, normalized, estimate, timeMs)

                // 战报图硬性姿态门槛：深蹲必须蹲到底、俯卧撑必须是躯干水平的
                // 最低点、拳击必须手臂伸展，不满足的帧不得入选。
                if (sample.squatAngle.isFinite() && sample.squatAngle <= 135f && sample.score >= 0.30f) {
                    heroSquat = heroSquat.promoteIfBetter(squatPriority, normalized, estimate, timeMs)
                }
                if (
                    sample.pushupAngle.isFinite() && sample.pushupAngle <= 130f &&
                    sample.score >= 0.30f && sample.torsoHorizontal >= 0.5f &&
                    shoulderWristHipVisible(estimate)
                ) {
                    heroPushup = heroPushup.promoteIfBetter(pushupPriority, normalized, estimate, timeMs)
                }
                if (
                    boxingPriority.isFinite() &&
                    BoxingCounter.strongestExtension(estimate) >= BoxingCounter.HERO_MIN_EXTENSION
                ) {
                    heroBoxing = heroBoxing.promoteIfBetter(boxingPriority, normalized, estimate, timeMs)
                }

                if (
                    bestQuality.bitmap !== normalized &&
                    bestSquat.bitmap !== normalized &&
                    bestPushup.bitmap !== normalized &&
                    bestBoxing.bitmap !== normalized &&
                    heroSquat.bitmap !== normalized &&
                    heroPushup.bitmap !== normalized &&
                    heroBoxing.bitmap !== normalized
                ) {
                    normalized.recycle()
                }
            }

            if (samples.isEmpty()) {
                return null
            }

            val motionSummary = RepCounterInference.inferMotionSummary(samples, repCounter, forcedSportType)
            val selectedSport = motionSummary.inferredSportType
                .takeUnless { it == "unknown" }
                ?: forcedSportType
            // 战报图必须是动作到位的帧：优先取硬门槛候选，扫描无结果时
            // 才退回逐帧打擂候选，避免无效帧靠检测分胜出。
            val representative = when (selectedSport) {
                "squat" -> heroSquat.takeIf { it.bitmap != null }
                    ?: bestSquat.takeIf { it.bitmap != null }
                    ?: bestQuality
                "push_up" -> heroPushup.takeIf { it.bitmap != null }
                    ?: bestPushup.takeIf { it.bitmap != null }
                    ?: bestQuality
                "boxing" -> heroBoxing.takeIf { it.bitmap != null }
                    ?: bestBoxing.takeIf { it.bitmap != null }
                    ?: bestQuality
                else -> bestQuality
            }

            val bestFrame = representative.bitmap ?: return null
            val bestEstimate = representative.estimate ?: return null
            VideoKeyFrameResult(
                bestFrame = bestFrame,
                poseEstimate = bestEstimate,
                sampledFrames = samples.size,
                bestFrameTimeMs = representative.timeMs,
                durationMs = durationMs,
                motionSummary = motionSummary,
                sampledPoseFrames = sampledPoseFrames,
                frameSamples = samples.toList()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "extractBestFrame failed", t)
            null
        } finally {
            retriever.release()
        }
    }

    private data class CandidateFrame(
        val bitmap: Bitmap? = null,
        val estimate: PoseEstimate? = null,
        val timeMs: Long = 0L,
        val priority: Float = Float.NEGATIVE_INFINITY
    ) {
        fun promoteIfBetter(newPriority: Float, newBitmap: Bitmap, newEstimate: PoseEstimate, newTimeMs: Long): CandidateFrame {
            if (newPriority <= priority) return this
            return CandidateFrame(newBitmap, newEstimate, newTimeMs, newPriority)
        }
    }

    private fun normalizeFrame(frame: Bitmap): Bitmap {
        val maxEdge = PoseSamplingConfig.ANALYSIS_MAX_EDGE
        val longEdge = max(frame.width, frame.height)
        if (longEdge <= maxEdge) {
            return frame
        }
        val scale = maxEdge.toFloat() / longEdge.toFloat()
        return Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).toInt(),
            (frame.height * scale).toInt(),
            true
        )
    }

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

    /**
     * 俯卧撑高光帧的入镜门槛：肩、腕、髋三组关键点至少各有一个可信点，
     * 排除只拍到腿部等无效帧。
     */
    private fun shoulderWristHipVisible(estimate: PoseEstimate): Boolean {
        val shoulderVisible = (5..6).any { hasConfidentPoint(estimate, it, 0.30f) }
        val wristVisible = (9..10).any { hasConfidentPoint(estimate, it, 0.30f) }
        val hipVisible = (11..12).any { hasConfidentPoint(estimate, it, 0.30f) }
        return shoulderVisible && wristVisible && hipVisible
    }

    private fun hasConfidentPoint(
        estimate: PoseEstimate,
        index: Int,
        threshold: Float
    ): Boolean = estimate.keypoints.getOrNull(index)?.confidence?.let { it >= threshold } == true

    private fun createPreviewBitmap(frame: Bitmap): Bitmap {
        val maxEdge = PoseSamplingConfig.EXPORT_PREVIEW_MAX_EDGE
        val longEdge = max(frame.width, frame.height)
        if (longEdge <= maxEdge) {
            return frame.copy(Bitmap.Config.ARGB_8888, false)
        }
        val scale = maxEdge.toFloat() / longEdge.toFloat()
        return Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).toInt(),
            (frame.height * scale).toInt(),
            true
        )
    }

    private fun Float.safeAngle(): Float = if (isFinite()) coerceIn(0f, 180f) else 180f
}
