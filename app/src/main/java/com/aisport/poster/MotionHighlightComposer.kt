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
import com.aisport.ui.AppLocalizer
import com.aisport.video.SampledPoseFrame
import com.aisport.video.VideoMotionSummary
import java.io.File
import kotlin.math.max
import kotlin.math.roundToLong

/** Creates a short, silent, on-device MP4 from sampled YOLO pose frames. */
object MotionHighlightComposer {
    private const val TAG = "MotionHighlight"
    private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val FRAME_RATE = 15
    // 目标时长：优先取足真实动作帧填满 10 秒，每帧只播一次（不重复帧凑时长，
    // 避免慢动作观感）；播放帧率按片段时间戳推算的自然帧率自适应。
    private const val TARGET_FRAME_COUNT = 150
    // 采样源帧数不足时的播放帧率下限/上限，防止过快或过慢。
    private const val MIN_PLAYBACK_FPS = 8f
    private const val MAX_PLAYBACK_FPS = 25f
    private const val MAX_OUTPUT_EDGE = 720

    fun create(
        context: Context,
        frames: List<SampledPoseFrame>,
        summary: VideoMotionSummary,
        perSportReps: Map<String, Int> = emptyMap()
    ): File? {
        Log.i(
            TAG,
            "create requested sport=${summary.inferredSportType} reps=${summary.repetitionCount} frames=${frames.size}"
        )
        if (summary.repetitionCount <= 0 || !hasActionReadyPose(frames, summary.inferredSportType)) {
            Log.i(TAG, "create skipped: no complete action pose sport=${summary.inferredSportType} reps=${summary.repetitionCount}")
            return null
        }
        val sequence = selectPeakSequence(frames, summary)
        if (sequence.size < 3 || sequence.none { hasActionReadyPose(listOf(it), summary.inferredSportType) }) {
            Log.i(TAG, "create skipped: no eligible peak sequence size=${sequence.size}")
            return null
        }
        val (width, height) = outputSize(sequence.first().bitmap)
        val outputDir = File(context.cacheDir, "shared_highlights").apply { mkdirs() }
        val output = File(outputDir, "ai_motion_${System.currentTimeMillis()}.mp4")
        // 画面文案跟随当前 App 语言，生成时读取一次即可。
        val localizer = AppLocalizer(context)
        return try {
            Log.i(TAG, "encoding start output=${output.absolutePath} size=${width}x$height sequence=${sequence.size}")
            encode(output, sequence, summary, perSportReps, width, height, localizer)
            output.takeIf { it.exists() && it.length() > 0L }?.also {
                Log.i(TAG, "encoding complete path=${it.absolutePath} bytes=${it.length()}")
            } ?: run {
                Log.e(TAG, "encoding completed without a usable output file path=${output.absolutePath}")
                null
            }
        } catch (t: Throwable) {
            Log.e(
                TAG,
                "encoding failed sport=${summary.inferredSportType} reps=${summary.repetitionCount} " +
                    "frames=${sequence.size} size=${width}x$height",
                t
            )
            output.delete()
            null
        }
    }

    fun createShareUri(context: Context, file: File): Uri? {
        if (!file.exists() || file.length() <= 0L) {
            Log.w(TAG, "createShareUri skipped: file missing or empty (${file.absolutePath})")
            return null
        }
        // WeChat's Moments composer can open the FileProvider URI but may lose
        // access while it hands the video to its own upload activity. A public
        // MediaStore item behaves exactly like a video selected from Gallery.
        publishForSharing(context, file)?.let {
            Log.i(TAG, "Using MediaStore URI for Moments share: $it")
            return it
        }
        return try {
            Log.w(TAG, "MediaStore publish failed; falling back to FileProvider URI")
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to create a share URI", t)
            null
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
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: run {
            Log.w(TAG, "MediaStore publish insert returned null")
            return null
        }
        return try {
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: return null
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }, null, null)
            Log.i(TAG, "MediaStore publish complete uri=$uri bytes=${file.length()}")
            uri
        } catch (t: Throwable) {
            Log.e("MotionHighlight", "MediaStore URI fallback failed", t)
            resolver.delete(uri, null, null)
            null
        }
    }

    fun saveToGallery(context: Context, file: File): Uri? {
        if (!file.exists() || file.length() <= 0L) {
            Log.w(TAG, "saveToGallery skipped: file missing or empty (${file.absolutePath})")
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val directory = File(moviesDir, "AiSport").apply { mkdirs() }
            val target = File(directory, "AI_Motion_${System.currentTimeMillis()}.mp4")
            return try {
                file.copyTo(target, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
                Uri.fromFile(target)
            } catch (t: Throwable) {
                Log.e(TAG, "Legacy save failed", t)
                null
            }
        }
        // Q+：首选 IS_PENDING 两段式写入；部分国产 ROM 对 pending 条目
        // 处理异常，失败后用新文件名不带 pending 直接重写一遍兜底。
        return saveViaMediaStore(context, file, usePending = true)
            ?: saveViaMediaStore(context, file, usePending = false)
    }

    private fun saveViaMediaStore(context: Context, file: File, usePending: Boolean): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "AI_Motion_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AiSport")
            if (usePending) put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) {
            Log.w(TAG, "MediaStore insert returned null (pending=$usePending)")
            return null
        }
        return try {
            val written = resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { it.copyTo(output) }
                true
            } ?: false
            if (!written) {
                resolver.delete(uri, null, null)
                Log.w(TAG, "MediaStore openOutputStream failed (pending=$usePending)")
                return null
            }
            if (usePending) {
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null)
            }
            Log.i(TAG, "Highlight saved: $uri (pending=$usePending, bytes=${file.length()})")
            uri
        } catch (t: Throwable) {
            Log.e(TAG, "MediaStore save failed (pending=$usePending)", t)
            try { resolver.delete(uri, null, null) } catch (_: Throwable) { }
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
        val scored = ordered.map { frame -> frame to actionQuality(frame, sport) }
        val peakIndex = scored.indices.maxByOrNull { index ->
            val sample = ExerciseAnalyzer.buildFrameSample(ordered[index].timeMs, ordered[index].poseEstimate)
            // NaN 角度（关键点缺失）不允许参与比较，否则首帧站姿会霸占峰值。
            when (sport) {
                "push_up" -> ((180f - sample.pushupAngle.finiteOr(180f)).coerceIn(0f, 120f) * 10f) + sample.score * 100f
                "squat" -> ((180f - sample.squatAngle.finiteOr(180f)).coerceIn(0f, 120f) * 10f) + sample.score * 100f
                "boxing" -> BoxingCounter.bestShotPriority(ordered[index].poseEstimate)
                else -> sample.score
            }
        } ?: 0
        // 以峰值为中心扩窗：目标时长按真实动作帧的自然帧率折算，峰值保持在片头 1/3~2/3；
        // 优先纳入关键点可见的动作帧，不足再用步长均匀补足，全程不重复帧。
        val totalSpanMs = max(1L, ordered.last().timeMs - ordered.first().timeMs)
        val sourceFps = ordered.size / (totalSpanMs / 1000f)
        // 需要多少采样帧 ≈ 目标时长 × 源采样帧率；源帧率异常时退回固定帧数。
        val need = if (sourceFps > 0f) (TARGET_FRAME_COUNT / FRAME_RATE * sourceFps).toInt() else TARGET_FRAME_COUNT
        val targetCount = need.coerceIn(40, ordered.size)
        var start = max(0, peakIndex - targetCount / 3)
        var end = minOf(ordered.lastIndex, start + targetCount - 1)
        start = max(0, end - targetCount + 1)
        fun windowReadyCount(): Int = (start..end).count { scored[it].second >= 0.30f }
        while (end - start + 1 < targetCount && (start > 0 || end < ordered.lastIndex)) {
            val growLeft = end >= ordered.lastIndex ||
                (start > 0 && scored[start - 1].second >= scored[minOf(end + 1, ordered.lastIndex)].second)
            if (growLeft) start -= 1 else end += 1
            if (windowReadyCount() >= targetCount) break
        }
        var selected = ordered.subList(start, end + 1)
        if (selected.size < targetCount && ordered.size > selected.size) {
            // 采样帧整体偏少：按均匀步长从全时段补齐，峰值仍落在中段。
            val extra = targetCount - selected.size
            val stride = max(1, ordered.size / (extra + 1))
            val extras = ordered.indices.asSequence()
                .filter { it % stride == 0 && it !in start..end }
                .take(extra)
                .map { ordered[it] }
                .toList()
            selected = (selected + extras).sortedBy { it.timeMs }
        }
        return selected
    }

    /** 关键点可见度评分，扩窗时优先纳入动作清晰可见的帧。 */
    private fun actionQuality(frame: SampledPoseFrame, sport: String): Float {
        val points = frame.poseEstimate.keypoints
        fun conf(index: Int): Float = points.getOrNull(index)?.confidence ?: 0f
        val torso = max(conf(5), conf(6))
        val hips = max(conf(11), conf(12))
        val arms = max(max(conf(7), conf(8)), max(conf(9), conf(10)))
        val legs = max(max(conf(13), conf(14)), max(conf(15), conf(16)))
        return when (sport) {
            "boxing" -> (torso + arms) / 2f
            "squat" -> (torso + hips + legs) / 3f
            else -> (torso + arms + hips) / 3f
        }
    }

    /** Reject face-only and partial-body captures before the video encoder starts. */
    private fun hasActionReadyPose(frames: List<SampledPoseFrame>, sport: String): Boolean {
        return frames.any { frame ->
            val points = frame.poseEstimate.keypoints
            fun visible(index: Int, threshold: Float = 0.30f): Boolean =
                points.getOrNull(index)?.confidence?.let { it >= threshold } == true
            val torso = visible(5) || visible(6)
            val arms = (visible(7) || visible(8)) && (visible(9) || visible(10))
            val hips = visible(11) || visible(12)
            val legs = (visible(13) || visible(14)) && (visible(15) || visible(16))
            when (sport) {
                "boxing" -> torso && arms
                "squat" -> torso && hips && legs
                "push_up" -> torso && arms && hips
                else -> torso && arms && hips
            }
        }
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
        perSportReps: Map<String, Int>,
        width: Int,
        height: Int,
        localizer: AppLocalizer
    ) {
        val codec = MediaCodec.createEncoderByType(MIME_TYPE)
        val colorFormat = chooseColorFormat(codec)
        // 播放帧率取自片段时间戳推算的自然帧率：帧数即真实内容时长，杜绝重复帧慢动作。
        val spanMs = if (sourceFrames.size >= 2) {
            max(1L, sourceFrames.last().timeMs - sourceFrames.first().timeMs)
        } else {
            0L
        }
        val playbackFps = if (spanMs > 0L) {
            (((sourceFrames.size - 1) * 1000f / spanMs).coerceIn(MIN_PLAYBACK_FPS, MAX_PLAYBACK_FPS)).roundToLong().toInt()
        } else {
            FRAME_RATE
        }
        Log.i(TAG, "encoder=${codec.name} colorFormat=$colorFormat size=${width}x$height fps=$playbackFps")
        val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 4)
            setInteger(MediaFormat.KEY_FRAME_RATE, playbackFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val wristTrail = ArrayDeque<List<Pair<Float, Float>>>()
            var presentationUs = 0L
            sourceFrames.forEach { frame ->
                val rendered = renderHighlightFrame(frame, summary, perSportReps, width, height, wristTrail, localizer)
                val yuv = bitmapToYuv420(rendered, colorFormat)
                rendered.recycle()
                queueInput(codec, yuv, presentationUs, false)
                presentationUs += 1_000_000L / playbackFps
                val result = drain(codec, muxer, bufferInfo, trackIndex, muxerStarted, false)
                trackIndex = result.first
                muxerStarted = result.second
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
        var emptyPolls = 0
        while (true) {
            when (val outputIndex = codec.dequeueOutputBuffer(info, if (endOfStream) 20_000 else 0)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return trackIndex to muxerStarted
                    // A broken or slow device encoder can keep returning no data
                    // after EOS. Avoid leaving the generation thread spinning forever.
                    emptyPolls += 1
                    if (emptyPolls >= 50) {
                        throw IllegalStateException("Encoder did not finish after EOS")
                    }
                }
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                    emptyPolls = 0
                }
                else -> if (outputIndex >= 0) {
                    emptyPolls = 0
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
        perSportReps: Map<String, Int>,
        width: Int,
        height: Int,
        wristTrail: ArrayDeque<List<Pair<Float, Float>>>,
        localizer: AppLocalizer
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
        drawCaption(canvas, summary, perSportReps, width, height, localizer)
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

    private fun drawCaption(
        canvas: Canvas,
        summary: VideoMotionSummary,
        perSportReps: Map<String, Int>,
        width: Int,
        height: Int,
        localizer: AppLocalizer
    ) {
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
        canvas.drawText(localizer.text("highlight_caption_title", "AI MOTION HIGHLIGHT"), 28f, 52f, subPaint)
        if (perSportReps.size > 1) {
            // 多运动战报：总次数 + 逐运动次数全部上屏。
            val total = perSportReps.values.sum()
            canvas.drawText(localizer.format("highlight_caption_mixed", total), 28f, height - 84f, titlePaint)
            canvas.drawText(
                perSportReps.entries.joinToString("   ") {
                    localizer.format("highlight_caption_sport_item", displaySportType(localizer, it.key), it.value)
                },
                28f,
                height - 36f,
                subPaint
            )
        } else {
            val sport = displaySportType(localizer, summary.inferredSportType).uppercase()
            canvas.drawText(localizer.format("highlight_caption_single", summary.repetitionCount, sport), 28f, height - 40f, titlePaint)
        }
    }

    private fun displaySportType(localizer: AppLocalizer, type: String): String = when (type) {
        "squat" -> localizer.text("sport_squat", "Squat")
        "push_up" -> localizer.text("sport_pushup", "Push-up")
        "boxing" -> localizer.text("sport_boxing", "Boxing")
        "sit_up" -> localizer.text("sport_situp", "Sit-up")
        else -> localizer.text("sport_unknown", "Workout")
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

    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
}
