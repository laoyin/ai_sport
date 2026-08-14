package com.aisport.exercise

import com.aisport.pose.PoseEstimate
import com.aisport.pose.PosePoint
import kotlin.math.acos
import kotlin.math.sqrt

data class BoxingCountResult(
    val leftCount: Int,
    val rightCount: Int,
    val confidence: Float,
    val signal: Float,
    val hint: String,
    val bodyVisible: Boolean
) {
    val totalCount: Int get() = leftCount + rightCount
}

/** Rule-based straight-punch counter used while boxing data is collected for a temporal model. */
class BoxingCounter {
    private val left = ArmState()
    private val right = ArmState()

    fun update(estimate: PoseEstimate): BoxingCountResult {
        val leftSignal = left.update(estimate, 5, 7, 9)
        val rightSignal = right.update(estimate, 6, 8, 10)
        val visible = leftSignal.visible || rightSignal.visible
        val confidence = listOf(leftSignal.confidence, rightSignal.confidence).average().toFloat()
        val hint = when {
            !visible -> "Keep both shoulders, elbows and wrists visible"
            leftSignal.extended || rightSignal.extended -> "Punch extended. Return to guard for the next count"
            left.isArmed || right.isArmed -> "Guard detected. Throw a straight punch"
            else -> "Bring both fists to guard position"
        }
        return BoxingCountResult(
            leftCount = left.count,
            rightCount = right.count,
            confidence = confidence,
            signal = maxOf(leftSignal.extension, rightSignal.extension),
            hint = hint,
            bodyVisible = visible
        )
    }

    companion object {
        private const val MIN_CONFIDENCE = 0.35f
        private const val RETRACT_ANGLE = 130f
        private const val EXTEND_ANGLE = 155f
        private const val RETRACT_REACH = 1.25f
        private const val EXTEND_REACH = 1.55f
        private const val EXTEND_STREAK = 2

        /** 高光帧入选门槛：手臂伸展度达到该值才算“真正出拳”。 */
        const val HERO_MIN_EXTENSION = 0.6f

        /**
         * Scores a frame for the workout report hero image. Extension is the
         * primary signal, while pose confidence only breaks ties between two
         * similarly extended punches.
         */
        fun bestShotPriority(estimate: PoseEstimate): Float {
            val left = armExtension(estimate, 5, 7, 9)
            val right = armExtension(estimate, 6, 8, 10)
            val strongest = maxOf(left.extension, right.extension)
            val confidence = maxOf(left.confidence, right.confidence)
            if (confidence <= 0f) return Float.NEGATIVE_INFINITY
            return strongest * 1_000f + confidence * 250f
        }

        /**
         * 最强手臂伸展度（0~1）；两侧肩-肘-腕关键点都不可信时返回 -1，
         * 供战报高光帧做“必须出拳”的硬性筛选。
         */
        fun strongestExtension(estimate: PoseEstimate): Float {
            val left = armExtension(estimate, 5, 7, 9)
            val right = armExtension(estimate, 6, 8, 10)
            if (left.confidence <= 0f && right.confidence <= 0f) return -1f
            return maxOf(left.extension, right.extension)
        }

        private fun armExtension(
            estimate: PoseEstimate,
            shoulderIndex: Int,
            elbowIndex: Int,
            wristIndex: Int
        ): ArmShot {
            val shoulder = estimate.keypoints.getOrNull(shoulderIndex)
            val elbow = estimate.keypoints.getOrNull(elbowIndex)
            val wrist = estimate.keypoints.getOrNull(wristIndex)
            if (
                shoulder == null || elbow == null || wrist == null ||
                shoulder.confidence < MIN_CONFIDENCE ||
                elbow.confidence < MIN_CONFIDENCE ||
                wrist.confidence < MIN_CONFIDENCE
            ) {
                return ArmShot()
            }
            val upperArm = distance(shoulder, elbow).coerceAtLeast(1f)
            val reach = distance(shoulder, wrist) / upperArm
            val extension = ((reach - RETRACT_REACH) / (EXTEND_REACH - RETRACT_REACH))
                .coerceIn(0f, 1f)
            return ArmShot(
                extension = extension,
                confidence = (shoulder.confidence + elbow.confidence + wrist.confidence) / 3f
            )
        }

        private fun distance(a: PosePoint, b: PosePoint): Float =
            sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

        private data class ArmShot(
            val extension: Float = 0f,
            val confidence: Float = 0f
        )
    }

    private class ArmState {
        var count = 0
        var isArmed = false
        private var extendedFrames = 0

        fun update(estimate: PoseEstimate, shoulderIndex: Int, elbowIndex: Int, wristIndex: Int): ArmSignal {
            val shoulder = estimate.keypoints.getOrNull(shoulderIndex)
            val elbow = estimate.keypoints.getOrNull(elbowIndex)
            val wrist = estimate.keypoints.getOrNull(wristIndex)
            if (shoulder == null || elbow == null || wrist == null ||
                shoulder.confidence < MIN_CONFIDENCE || elbow.confidence < MIN_CONFIDENCE || wrist.confidence < MIN_CONFIDENCE
            ) {
                extendedFrames = 0
                return ArmSignal()
            }
            val upperArm = distance(shoulder, elbow).coerceAtLeast(1f)
            val reach = distance(shoulder, wrist) / upperArm
            val angle = angle(shoulder, elbow, wrist)
            val retracted = angle < RETRACT_ANGLE || reach < RETRACT_REACH
            val extended = angle > EXTEND_ANGLE && reach > EXTEND_REACH
            if (retracted) {
                isArmed = true
                extendedFrames = 0
            } else if (extended && isArmed) {
                extendedFrames++
                if (extendedFrames >= EXTEND_STREAK) {
                    count++
                    isArmed = false
                    extendedFrames = 0
                }
            } else {
                extendedFrames = 0
            }
            return ArmSignal(
                visible = true,
                confidence = (shoulder.confidence + elbow.confidence + wrist.confidence) / 3f,
                extension = reach.coerceIn(0f, 2.2f) / 2.2f,
                extended = extended
            )
        }

        private fun distance(a: PosePoint, b: PosePoint): Float =
            sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

        private fun angle(a: PosePoint, b: PosePoint, c: PosePoint): Float {
            val abX = a.x - b.x
            val abY = a.y - b.y
            val cbX = c.x - b.x
            val cbY = c.y - b.y
            val denominator = sqrt(abX * abX + abY * abY) * sqrt(cbX * cbX + cbY * cbY)
            if (denominator < 1f) return 0f
            val cosine = ((abX * cbX + abY * cbY) / denominator).coerceIn(-1f, 1f)
            return Math.toDegrees(acos(cosine).toDouble()).toFloat()
        }
    }

    private data class ArmSignal(
        val visible: Boolean = false,
        val confidence: Float = 0f,
        val extension: Float = 0f,
        val extended: Boolean = false
    )

}
