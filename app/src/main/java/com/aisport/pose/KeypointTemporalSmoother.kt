package com.aisport.pose

import kotlin.math.abs
import kotlin.math.max

/**
 * One Euro filter based temporal smoother for COCO keypoints.
 *
 * Why: single-frame YOLO-Pose keypoints jitter by several pixels, which makes
 * joint angles flicker and produces false rep counts. One Euro adapts its
 * cutoff frequency to motion speed: strong smoothing when the person is still,
 * low latency when moving fast. This is the standard choice for live pose UX.
 *
 * Low confidence keypoints are not treated as measurements: the filter keeps
 * the last filtered position with decaying confidence, so a briefly occluded
 * joint does not teleport the skeleton.
 */
class KeypointTemporalSmoother(
    private val minCutoffHz: Float = 1.7f,
    private val beta: Float = 0.3f,
    private val dCutoffHz: Float = 1.0f
) {

    private class AxisFilter {
        var hasValue = false
        var lastRaw = 0f
        var lastFiltered = 0f
        var lastSlope = 0f

        fun reset() {
            hasValue = false
            lastRaw = 0f
            lastFiltered = 0f
            lastSlope = 0f
        }
    }

    private class PointFilter {
        val x = AxisFilter()
        val y = AxisFilter()
        var confidence = 0f
    }

    private val filters = Array(17) { PointFilter() }
    private var lastTimeMs: Long? = null

    fun reset() {
        filters.forEach {
            it.x.reset()
            it.y.reset()
            it.confidence = 0f
        }
        lastTimeMs = null
    }

    /**
     * Filters one frame of keypoints. [timeMs] must be monotonic.
     * Frames arriving within 4ms of the previous one reuse the last dt to
     * avoid numerical blow-up, but still contribute as measurements.
     */
    fun smooth(timeMs: Long, points: List<PosePoint>): List<PosePoint> {
        val prev = lastTimeMs
        if (prev != null && timeMs - prev > MAX_GAP_MS) {
            // Large gap (person left frame / scene cut): restart filters to
            // avoid snapping to stale positions.
            reset()
            lastTimeMs = timeMs
        }
        lastTimeMs = timeMs
        val dtSeconds = if (prev == null) {
            1f / 30f
        } else {
            max(4L, timeMs - prev) / 1000f
        }

        return points.mapIndexed { index, raw ->
            val filter = filters.getOrNull(index) ?: return@mapIndexed raw
            if (raw.confidence < MIN_KEYPOINT_CONFIDENCE) {
                // Occluded / unreliable joint: hold last position, decay confidence.
                filter.confidence *= LOW_CONF_DECAY
                if (filter.x.hasValue) {
                    PosePoint(filter.x.lastFiltered, filter.y.lastFiltered, filter.confidence)
                } else {
                    raw
                }
            } else {
                filter.confidence = raw.confidence
                val fx = oneEuro(filter.x, raw.x, dtSeconds)
                val fy = oneEuro(filter.y, raw.y, dtSeconds)
                PosePoint(fx, fy, raw.confidence)
            }
        }
    }

    private fun oneEuro(axis: AxisFilter, raw: Float, dt: Float): Float {
        if (!axis.hasValue) {
            axis.hasValue = true
            axis.lastRaw = raw
            axis.lastFiltered = raw
            axis.lastSlope = 0f
            return raw
        }

        val slope = (raw - axis.lastRaw) / dt
        val slopeAlpha = lowPassAlpha(dt, dCutoffHz)
        axis.lastSlope += slopeAlpha * (slope - axis.lastSlope)

        val cutoff = minCutoffHz + beta * abs(axis.lastSlope)
        val alpha = lowPassAlpha(dt, cutoff)
        axis.lastRaw = raw
        axis.lastFiltered += alpha * (raw - axis.lastFiltered)
        return axis.lastFiltered
    }

    private fun lowPassAlpha(dt: Float, cutoffHz: Float): Float {
        val tau = 1f / (2f * PI_F * cutoffHz)
        return 1f / (1f + tau / dt)
    }

    private companion object {
        const val MIN_KEYPOINT_CONFIDENCE = 0.25f
        const val LOW_CONF_DECAY = 0.85f
        const val MAX_GAP_MS = 800L
        const val PI_F = 3.1415927f
    }
}
