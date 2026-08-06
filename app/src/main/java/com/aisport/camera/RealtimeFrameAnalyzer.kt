package com.aisport.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.aisport.video.PoseSamplingConfig
import java.nio.ByteBuffer
import java.io.ByteArrayOutputStream
import kotlin.math.max

class RealtimeFrameAnalyzer(
    private val onFrame: (Bitmap, Long) -> Unit,
    private val minIntervalMs: Long = PoseSamplingConfig.SAMPLE_INTERVAL_MS
) : ImageAnalysis.Analyzer {

    private var lastAcceptedMs = 0L
    private var lastAnalyzeMs = 0L
    private var lastPerfLogMs = 0L

    override fun analyze(image: ImageProxy) {
        val nowMs = SystemClock.elapsedRealtime()
        val analyzeGapMs = if (lastAnalyzeMs == 0L) 0L else nowMs - lastAnalyzeMs
        lastAnalyzeMs = nowMs
        try {
            val tsMs = image.imageInfo.timestamp / 1_000_000L
            // 节流前置: 被跳过的帧不做 RGBA→Bitmap 转换。相机分析器跑在单线程
            // 管线上，若先转换再节流，每秒约 20+ 帧的 1.2MB 位图会被立刻丢弃，
            // 既浪费 ~200ms 单线程时间又制造 GC 卡顿。
            if (lastAcceptedMs != 0L && tsMs - lastAcceptedMs < minIntervalMs) {
                return
            }
            lastAcceptedMs = tsMs
            val convertStartMs = SystemClock.elapsedRealtime()
            val bitmap = imageToBitmap(image) ?: return
            val convertMs = SystemClock.elapsedRealtime() - convertStartMs
            val processStartMs = SystemClock.elapsedRealtime()
            onFrame(bitmap, tsMs)
            val onFrameMs = SystemClock.elapsedRealtime() - processStartMs
            if (nowMs - lastPerfLogMs >= 2000L) {
                lastPerfLogMs = nowMs
                Log.i(
                    "RealtimeFrameAnalyzer",
                    "analyze_gap_ms=$analyzeGapMs convert_ms=$convertMs onframe_ms=$onFrameMs " +
                        "src=${image.width}x${image.height} rot=${image.imageInfo.rotationDegrees} " +
                        "out=${bitmap.width}x${bitmap.height}"
                )
            }
        } finally {
            image.close()
        }
    }

    /**
     * 不能把转换函数命名为 ImageProxy.toBitmap() 扩展: CameraX 1.3+ 自带同名成员
     * 方法，Kotlin 解析时成员方法永远优先，导致旋转/缩放逻辑全部失效
     * （姿态模型会收到未旋转的横置帧，关键点全错）。
     */
    private fun imageToBitmap(image: ImageProxy): Bitmap? {
        val decoded: Bitmap? = try {
            image.toBitmap()
        } catch (t: Throwable) {
            Log.w("RealtimeFrameAnalyzer", "built-in toBitmap failed, use YUV fallback", t)
            yuvToBitmapFallback(image)
        }
        if (decoded == null) return null
        val rotated = if (image.imageInfo.rotationDegrees != 0) {
            // CameraX rotationDegrees is the clockwise correction required to
            // make the sensor buffer match the portrait target rotation.
            val matrix = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
            val result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (result !== decoded) decoded.recycle()
            result
        } else {
            decoded
        }
        val scaled = downscale(rotated, PoseSamplingConfig.ANALYSIS_MAX_EDGE)
        if (scaled !== rotated) rotated.recycle()
        return scaled
    }

    private fun yuvToBitmapFallback(image: ImageProxy): Bitmap? {
        val nv21 = yuv420888ToNv21(image)
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
        val stream = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 80, stream)
        val bytes = stream.toByteArray()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun downscale(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longEdge = max(bitmap.width, bitmap.height)
        if (longEdge <= maxEdge) {
            return bitmap
        }
        val scale = maxEdge.toFloat() / longEdge.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true
        )
    }

    private fun yuv420888ToNv21(image: ImageProxy): ByteArray {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val ySize = yPlane.buffer.remaining()
        val uSize = uPlane.buffer.remaining()
        val vSize = vPlane.buffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yPlane.buffer.get(nv21, 0, ySize)

        val rowStride = vPlane.rowStride
        val pixelStride = vPlane.pixelStride
        val width = image.width
        val height = image.height
        var offset = ySize

        val vBuffer = vPlane.buffer
        val uBuffer = uPlane.buffer
        val chromaHeight = height / 2
        val chromaWidth = width / 2

        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                val vuPos = row * rowStride + col * pixelStride
                nv21[offset++] = vBuffer.get(vuPos)
                nv21[offset++] = uBuffer.get(vuPos)
            }
        }
        return nv21
    }
}
