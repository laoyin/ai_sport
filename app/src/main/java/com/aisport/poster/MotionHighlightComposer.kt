package com.aisport.poster

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.aisport.exercise.BoxingCounter
import com.aisport.exercise.ExerciseAnalyzer
import com.aisport.video.SampledPoseFrame
import com.aisport.video.VideoMotionSummary
import java.io.File
import kotlin.math.ceil
import kotlin.math.max

/** Creates a short, silent, on-device MP4 from sampled YOLO pose frames. */
object MotionHighlightComposer {
    private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val FRAME_RATE = 15
    private const val TARGET_FRAME_COUNT = 48
    private const val MAX_OUTPUT_EDGE = 720

    fun create(
        context: Context,
        frames: List<SampledPoseFrame>,
        summary: VideoMotionSummary
    ): File? {
        val sequence = selectPeakSequence(frames, summary)
        if (sequence.size < 3) return null
        val (width, height) = outputSize(sequence.first().bitmap)
        val outputDir = File(context.cacheDir, "shared_highlights").apply { mkdirs() }
        val output = File(outputDir, "ai_motion_${System.currentTimeMillis()}.mp4")
        return try {
            encode(output, sequence, summary, width, height)
            output.takeIf { it.exists() && it.length() > 0L }
        } catch (_: Throwable) {
            output.delete()
            null
        }
    }

    fun createShareUri(context: Context, file: File): Uri? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (t: Throwable) {
            // Some device builds cache FileProvider paths aggressively. A
            // MediaStore URI is a stable fallback for video sharing.
            Log.w("MotionHighlight", "FileProvider URI failed; using MediaStore", t)
            publishForSharing(context, file)
        }
    }

    private fun publishForSharing(context: Context, file: File): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AiSport")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: return null
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }, null, null)
            uri
        } catch (t: Throwable) {
            Log.e("MotionHighlight", "MediaStore URI fallback failed", t)
            resolver.delete(uri, null, null)
            null
        }
    }

    fun saveToGallery(context: Context, file: File): Uri? {
        if (!file.exists() || file.length() <= 0L) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val directory = File(moviesDir, "AiSport").apply { mkdirs() }
            val target = File(directory, "AI_Motion_${System.currentTimeMillis()}.mp4")
            return try {
                file.copyTo(target, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
                Uri.fromFile(target)
            } catch (_: Throwable) {
                null
            }
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "AI_Motion_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AiSport")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
            }
            uri
        } catch (_: Throwable) {
            resolver.delete(uri, null, null)
            null
        }
    }

    private fun selectPeakSequence(
        frames: List<SampledPoseFrame>,
        summary: VideoMotionSummary
    ): List<SampledPoseFrame> {
        val ordered = frames.sortedBy { it.timeMs }
        if (ordered.isEmpty()) return emptyList()
        val sport = summary.inferredSportType
        val peakIndex = ordered.indices.maxByOrNull { index ->
            val sample = ExerciseAnalyzer.buildFrameSample(ordered[index].timeMs, ordered[index].poseEstimate)
            when (sport) {
                "push_up" -> ((180f - sample.pushupAngle).coerceIn(0f, 120f) * 10f) + sample.score * 100f
                "squat" -> ((180f - sample.squatAngle).coerceIn(0f, 120f) * 10f) + sample.score * 100f
                "boxing" -> BoxingCounter.bestShotPriority(ordered[index].poseEstimate)
                else -> sample.score
            }
        } ?: 0
        val start = max(0, peakIndex - 8)
        val end = minOf(ordered.lastIndex, peakIndex + 8)
        return ordered.subList(start, end + 1)
    }

    private fun outputSize(source: Bitmap): Pair<Int, Int> {
        val longEdge = max(source.width, source.height)
        val scale = minOf(1f, MAX_OUTPUT_EDGE.toFloat() / longEdge)
        val width = ((source.width * scale).toInt() / 2) * 2
        val height = ((source.height * scale).toInt() / 2) * 2
        return width.coerceAtLeast(2) to height.coerceAtLeast(2)
    }

    private fun encode(
        output: File,
        sourceFrames: List<SampledPoseFrame>,
        summary: VideoMotionSummary,
        width: Int,
        height: Int
    ) {
        val codec = MediaCodec.createEncoderByType(MIME_TYPE)
        val colorFormat = chooseColorFormat(codec)
        val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 4)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val repeats = ceil(TARGET_FRAME_COUNT / sourceFrames.size.toFloat()).toInt()
            val wristTrail = ArrayDeque<List<Pair<Float, Float>>>()
            var presentationUs = 0L
            sourceFrames.forEach { frame ->
                repeat(repeats) {
                    val rendered = renderHighlightFrame(frame, summary, width, height, wristTrail)
                    val yuv = bitmapToYuv420(rendered, colorFormat)
                    rendered.recycle()
                    queueInput(codec, yuv, presentationUs, false)
                    presentationUs += 1_000_000L / FRAME_RATE
                    val result = drain(codec, muxer, bufferInfo, trackIndex, muxerStarted, false)
                    trackIndex = result.first
                    muxerStarted = result.second
                }
            }
            queueInput(codec, ByteArray(0), presentationUs, true)
            val result = drain(codec, muxer, bufferInfo, trackIndex, muxerStarted, true)
            trackIndex = result.first
            muxerStarted = result.second
        } finally {
            try { codec.stop() } catch (_: Throwable) { }
            codec.release()
            if (muxerStarted) muxer.stop()
            muxer.release()
        }
    }

    private fun queueInput(codec: MediaCodec, bytes: ByteArray, timeUs: Long, end: Boolean) {
        var index = codec.dequeueInputBuffer(10_000)
        while (index < 0) index = codec.dequeueInputBuffer(10_000)
        val buffer = codec.getInputBuffer(index) ?: return
        buffer.clear()
        if (!end) buffer.put(bytes)
        codec.queueInputBuffer(index, 0, if (end) 0 else bytes.size, timeUs,
            if (end) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
    }

    private fun drain(
        codec: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        currentTrackIndex: Int,
        started: Boolean,
        endOfStream: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = started
        while (true) {
            when (val outputIndex = codec.dequeueOutputBuffer(info, if (endOfStream) 20_000 else 0)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return trackIndex to muxerStarted
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                else -> if (outputIndex >= 0) {
                    val output = codec.getOutputBuffer(outputIndex) ?: continue
                    if (info.size > 0 && muxerStarted) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, output, info)
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return trackIndex to muxerStarted
                }
            }
        }
    }

    private fun chooseColorFormat(codec: MediaCodec): Int {
        val formats = codec.codecInfo.getCapabilitiesForType(MIME_TYPE).colorFormats.toSet()
        return when {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in formats ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in formats ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            else -> MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        }
    }

    private fun renderHighlightFrame(
        frame: SampledPoseFrame,
        summary: VideoMotionSummary,
        width: Int,
        height: Int,
        wristTrail: ArrayDeque<List<Pair<Float, Float>>>
    ): Bitmap {
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val tiny = Bitmap.createScaledBitmap(frame.bitmap, 32, 32, true)
        canvas.drawBitmap(tiny, null, Rect(0, 0, width, height), Paint(Paint.ANTI_ALIAS_FLAG))
        tiny.recycle()
        canvas.drawColor(Color.argb(132, 2, 10, 22))

        val sx = width / frame.bitmap.width.toFloat()
        val sy = height / frame.bitmap.height.toFloat()
        val wristPoints = listOfNotNull(9, 10).mapNotNull { index ->
            frame.poseEstimate.keypoints.getOrNull(index)?.takeIf { it.confidence >= 0.25f }
                ?.let { it.x * sx to it.y * sy }
        }
        wristTrail.addLast(wristPoints)
        while (wristTrail.size > 5) wristTrail.removeFirst()
        drawTrail(canvas, wristTrail)
        drawSkeleton(canvas, frame, sx, sy)
        drawCaption(canvas, summary, width, height)
        return output
    }

    private fun drawTrail(canvas: Canvas, trail: ArrayDeque<List<Pair<Float, Float>>>) {
        val history = trail.toList()
        for (index in 1 until history.size) {
            val previous = history[index - 1]
            val current = history[index]
            val alpha = (35 + index * 28).coerceAtMost(180)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(alpha, 110, 231, 255)
                strokeWidth = 7f + index * 2f
                strokeCap = Paint.Cap.ROUND
            }
            minOf(previous.size, current.size).let { count ->
                for (pointIndex in 0 until count) {
                    canvas.drawLine(previous[pointIndex].first, previous[pointIndex].second,
                        current[pointIndex].first, current[pointIndex].second, paint)
                }
            }
        }
    }

    private fun drawSkeleton(canvas: Canvas, frame: SampledPoseFrame, sx: Float, sy: Float) {
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 29, 241, 211)
            strokeWidth = 20f
            strokeCap = Paint.Cap.ROUND
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(45, 229, 194)
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
        }
        frame.poseEstimate.skeletonEdges.forEach { (start, end) ->
            val a = frame.poseEstimate.keypoints.getOrNull(start)
            val b = frame.poseEstimate.keypoints.getOrNull(end)
            if (a == null || b == null || a.confidence < 0.20f || b.confidence < 0.20f) return@forEach
            canvas.drawLine(a.x * sx, a.y * sy, b.x * sx, b.y * sy, glow)
            canvas.drawLine(a.x * sx, a.y * sy, b.x * sx, b.y * sy, line)
        }
        val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 190, 68) }
        frame.poseEstimate.keypoints.filter { it.confidence >= 0.25f }.forEach {
            canvas.drawCircle(it.x * sx, it.y * sy, 9f, point)
        }
    }

    private fun drawCaption(canvas: Canvas, summary: VideoMotionSummary, width: Int, height: Int) {
        val sport = summary.inferredSportType.replace('_', ' ').uppercase().ifBlank { "WORKOUT" }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (width * 0.055f).coerceAtLeast(28f)
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(112, 244, 214)
            textSize = (width * 0.030f).coerceAtLeast(18f)
            isFakeBoldText = true
        }
        canvas.drawText("AI MOTION HIGHLIGHT", 28f, 52f, subPaint)
        canvas.drawText("${summary.repetitionCount}  $sport", 28f, height - 40f, titlePaint)
    }

    private fun bitmapToYuv420(bitmap: Bitmap, colorFormat: Int): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val yuv = ByteArray(width * height * 3 / 2)
        var yIndex = 0
        var uIndex = width * height
        var vIndex = uIndex + width * height / 4
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = pixels[y * width + x]
                val r = (color shr 16) and 0xff
                val g = (color shr 8) and 0xff
                val b = color and 0xff
                yuv[yIndex++] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
                if (y % 2 == 0 && x % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) {
                        yuv[uIndex++] = u.toByte()
                        yuv[vIndex++] = v.toByte()
                    } else {
                        yuv[uIndex++] = u.toByte()
                        yuv[uIndex++] = v.toByte()
                    }
                }
            }
        }
        return yuv
    }
}
