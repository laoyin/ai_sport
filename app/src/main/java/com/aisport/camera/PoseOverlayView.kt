package com.aisport.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.aisport.pose.PoseEstimate
import kotlin.math.max

/** Draws pose coordinates over the CameraX preview without replacing the preview bitmap. */
class PoseOverlayView(context: Context) : View(context) {

    private var poseEstimate: PoseEstimate? = null
    private var sourceWidth = 1
    private var sourceHeight = 1
    private var mirrorX = false
    private var rotateCcw90 = false

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(34, 197, 94)
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(249, 115, 22)
        style = Paint.Style.FILL
    }

    fun setPose(
        pose: PoseEstimate?,
        width: Int,
        height: Int,
        mirrorX: Boolean = false,
        rotateCcw90: Boolean = false
    ) {
        poseEstimate = pose
        sourceWidth = width.coerceAtLeast(1)
        sourceHeight = height.coerceAtLeast(1)
        this.mirrorX = mirrorX
        this.rotateCcw90 = rotateCcw90
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pose = poseEstimate ?: return
        if (width <= 0 || height <= 0) return

        val mappedSourceWidth = if (rotateCcw90) sourceHeight else sourceWidth
        val mappedSourceHeight = if (rotateCcw90) sourceWidth else sourceHeight
        val scale = max(
            width.toFloat() / mappedSourceWidth.toFloat(),
            height.toFloat() / mappedSourceHeight.toFloat()
        )
        val renderedWidth = mappedSourceWidth * scale
        val renderedHeight = mappedSourceHeight * scale
        val offsetX = (width - renderedWidth) / 2f
        val offsetY = (height - renderedHeight) / 2f

        fun mapPoint(x: Float, y: Float): Pair<Float, Float> {
            var normalizedX = (x / sourceWidth.toFloat()).coerceIn(0f, 1f)
            var normalizedY = (y / sourceHeight.toFloat()).coerceIn(0f, 1f)
            if (rotateCcw90) {
                val rotatedX = normalizedY
                normalizedY = 1f - normalizedX
                normalizedX = rotatedX
            }
            if (mirrorX) {
                normalizedX = 1f - normalizedX
            }
            return Pair(
                offsetX + normalizedX * renderedWidth,
                offsetY + normalizedY * renderedHeight
            )
        }

        pose.skeletonEdges.forEach { (start, end) ->
            val first = pose.keypoints.getOrNull(start) ?: return@forEach
            val second = pose.keypoints.getOrNull(end) ?: return@forEach
            if (first.confidence < 0.12f || second.confidence < 0.12f) return@forEach
            val firstPoint = mapPoint(first.x, first.y)
            val secondPoint = mapPoint(second.x, second.y)
            canvas.drawLine(firstPoint.first, firstPoint.second, secondPoint.first, secondPoint.second, linePaint)
        }

        pose.keypoints.forEach { point ->
            if (point.confidence < 0.12f) return@forEach
            val mapped = mapPoint(point.x, point.y)
            canvas.drawCircle(mapped.first, mapped.second, 9f, pointPaint)
        }
    }
}
