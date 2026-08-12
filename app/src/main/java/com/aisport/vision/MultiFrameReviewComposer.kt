package com.aisport.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.aisport.video.SampledPoseFrame

object MultiFrameReviewComposer {
    private const val COLUMNS = 2
    private const val CELL_WIDTH = 600
    private const val CELL_HEIGHT = 420
    private const val LABEL_HEIGHT = 54

    fun create(frames: List<SampledPoseFrame>): Bitmap? {
        val selected = frames.distinctBy { it.timeMs }.take(6)
        if (selected.isEmpty()) return null
        val rows = (selected.size + COLUMNS - 1) / COLUMNS
        val output = Bitmap.createBitmap(CELL_WIDTH * COLUMNS, rows * (CELL_HEIGHT + LABEL_HEIGHT), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(10, 17, 30))
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
        }
        selected.forEachIndexed { index, frame ->
            val column = index % COLUMNS
            val row = index / COLUMNS
            val left = column * CELL_WIDTH
            val top = row * (CELL_HEIGHT + LABEL_HEIGHT)
            drawCenterCrop(canvas, frame.bitmap, RectF(left.toFloat(), top.toFloat(), (left + CELL_WIDTH).toFloat(), (top + CELL_HEIGHT).toFloat()))
            canvas.drawText(
                "Frame ${index + 1}  ${frame.timeMs / 1000f}s  pose=${"%.2f".format(frame.poseEstimate.score)}",
                left + 18f,
                top + CELL_HEIGHT + 37f,
                labelPaint
            )
        }
        return output
    }

    private fun drawCenterCrop(canvas: Canvas, bitmap: Bitmap, dst: RectF) {
        val srcRatio = bitmap.width.toFloat() / bitmap.height
        val dstRatio = dst.width() / dst.height()
        val src = if (srcRatio > dstRatio) {
            val width = (bitmap.height * dstRatio).toInt()
            val left = (bitmap.width - width) / 2
            Rect(left, 0, left + width, bitmap.height)
        } else {
            val height = (bitmap.width / dstRatio).toInt()
            val top = (bitmap.height - height) / 2
            Rect(0, top, bitmap.width, top + height)
        }
        canvas.drawBitmap(bitmap, src, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
}
