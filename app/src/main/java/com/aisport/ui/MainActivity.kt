package com.aisport.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.aisport.camera.LiveWorkoutChart
import com.aisport.camera.LiveWorkoutSession
import com.aisport.camera.LiveWorkoutSnapshot
import com.aisport.camera.PoseOverlayView
import com.aisport.camera.RealtimeFrameAnalyzer
import com.aisport.engine.MnnEngine
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.poster.PoseDebugRenderer
import com.aisport.poster.PosterComposer
import com.aisport.poster.WorkoutTimelineRenderer
import com.aisport.pose.NativePoseEstimator
import com.aisport.pose.PoseEstimate
import com.aisport.rep.NativeRepCounter
import com.aisport.training.AnnotationExport
import com.aisport.ui.screens.HomeScreen
import com.aisport.ui.screens.ProfileScreen
import com.aisport.ui.screens.ReportScreen
import com.aisport.ui.screens.TrainingScreen
import com.aisport.video.SampledPoseFrame
import com.aisport.video.VideoFrameSampler
import com.aisport.video.VideoMotionSummary
import com.aisport.vision.SportAnalysis
import com.aisport.vision.SportAnalyzer
import com.aisport.workout.WorkoutInsights
import com.aisport.workout.WorkoutHistoryState
import com.aisport.workout.WorkoutHistoryStore
import com.aisport.workout.WorkoutRecord
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

data class SportUiState(
    val modelReady: Boolean = false,
    val loading: Boolean = false,
    val status: String = "Waiting for model and input",
    val analysisMode: String = "auto",
    val analysis: SportAnalysis? = null,
    val selectedBitmap: Bitmap? = null,
    val diagnosticBitmap: Bitmap? = null,
    val sampledDiagnosticFrames: List<DiagnosticFramePreview> = emptyList(),
    val sampledPoseFrames: List<SampledPoseFrame> = emptyList(),
    val frameSamples: List<ExerciseFrameSample> = emptyList(),
    val timelineBitmap: Bitmap? = null,
    val poseEstimate: PoseEstimate? = null,
    val motionSummary: VideoMotionSummary? = null,
    val posterBitmap: Bitmap? = null,
    val lastSavedUri: String? = null,
    val lastExportDir: String? = null,
    val sourceLabel: String = "Waiting for source",
    val selectedFrameKey: String? = null,
    val liveMode: Boolean = false,
    val liveRunning: Boolean = false,
    val liveCountdown: Int = 0,
    val targetReps: Int = 10,
    val liveRepCount: Int = 0,
    val liveConfidence: Float = 0f,
    val liveWaveform: List<Float> = emptyList(),
    val liveElapsedMs: Long = 0L,
    val liveSportType: String = "unknown",
    val liveDebug: String = "",
    val livePrompt: String = "Position your body in the frame",
    val liveCalories: Float = 0f,
    val liveAverageRepSeconds: Float = 0f,
    val liveOverlayBitmap: Bitmap? = null,
    val liveSourceWidth: Int = 1,
    val liveSourceHeight: Int = 1,
    val liveLeftPunches: Int = 0,
    val liveRightPunches: Int = 0,
    val workoutHistory: WorkoutHistoryState = WorkoutHistoryState(),
    val developerMode: Boolean = false,
    val languageCode: String = "en"
)

private data class MovementQuality(
    val score: Int,
    val label: String,
    val color: Color,
    val coaching: String
)

private enum class AppSection(val titleKey: String, val symbol: String) {
    HOME("nav_home", "●"),
    WORKOUT("nav_workout", "◎"),
    REPORT("nav_report", "◇"),
    PROFILE("nav_profile", "□")
}

data class DiagnosticFramePreview(
    val key: String,
    val timeMs: Long,
    val score: Float,
    val bitmap: Bitmap,
    val sourceBitmap: Bitmap,
    val poseEstimate: PoseEstimate,
    val sourceLabel: String
)

class MainActivity : ComponentActivity() {

    private lateinit var mnnEngine: MnnEngine
    private lateinit var sportAnalyzer: SportAnalyzer
    private lateinit var poseEstimator: NativePoseEstimator
    private lateinit var repCounter: NativeRepCounter
    private lateinit var workoutHistoryStore: WorkoutHistoryStore
    private lateinit var localizer: AppLocalizer

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var livePreviewView: PreviewView? = null
    private var liveCameraBound = false
    private var liveWorkoutSession: LiveWorkoutSession? = null
    private var liveRecording: Recording? = null
    private var liveRecordingFile: File? = null
    private var pendingLiveExport: Pair<LiveWorkoutSnapshot, String>? = null
    private var pendingVideoUri: Uri? = null

    private var uiState by mutableStateOf(SportUiState())

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startLiveWorkoutMode()
        } else {
            uiState = uiState.copy(status = "Camera permission denied")
        }
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadBitmap(uri)
    }

    private val takePicturePreviewLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) applySelectedBitmap(bitmap, "Camera photo")
    }

    private val pickVideoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadVideo(uri, "Album video")
    }

    private val captureVideoLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = pendingVideoUri
        pendingVideoUri = null
        if (result.resultCode == RESULT_OK && uri != null) {
            loadVideo(uri, "Recorded video")
        } else {
            uiState = uiState.copy(status = "Video recording cancelled")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mnnEngine = MnnEngine(this)
        sportAnalyzer = SportAnalyzer(cacheDir, mnnEngine)
        poseEstimator = NativePoseEstimator(this)
        repCounter = NativeRepCounter(this)
        workoutHistoryStore = WorkoutHistoryStore(this)
        localizer = AppLocalizer(this)
        uiState = uiState.copy(
            workoutHistory = workoutHistoryStore.load(),
            languageCode = localizer.languageCode
        )
        bootstrapModel()
        setContent { AiSportScreen() }
    }

    private fun t(key: String, fallback: String = key): String = localizer.text(key, fallback)

    private fun tf(key: String, vararg values: Any): String = localizer.format(key, *values)

    private fun changeLanguage(code: String) {
        localizer.setLanguage(code)
        uiState = uiState.copy(languageCode = localizer.languageCode)
    }

    override fun onDestroy() {
        stopLiveRecording()
        keepScreenOn(false)
        cameraProvider?.unbindAll()
        liveCameraBound = false
        cameraExecutor.shutdown()
        mnnEngine.release()
        poseEstimator.release()
        repCounter.release()
        super.onDestroy()
    }

    private fun bootstrapModel() {
        thread {
            val llmReady = mnnEngine.loadModelBundle("qwen3-vl-mnn")
            val poseReady = poseEstimator.loadModel()
            val repReady = repCounter.loadModel()
            runOnUiThread {
                uiState = uiState.copy(
                    modelReady = llmReady && poseReady,
                    status = when {
                        llmReady && poseReady && repReady -> "AI Sport is ready for live tracking and report generation"
                        llmReady && poseReady -> "Vision models are ready, rep model is missing"
                        else -> "Model loading failed, check assets files"
                    }
                )
            }
        }
    }

    private fun ensureCameraPermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) startLiveWorkoutMode() else requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startLiveWorkoutMode() {
        liveRecordingFile = null
        liveWorkoutSession = LiveWorkoutSession(
            poseEstimator = { bitmap -> poseEstimator.estimate(bitmap) },
            repCounter = repCounter,
            forcedSportType = uiState.analysisMode
        )
        keepScreenOn(true)
        uiState = uiState.copy(
            liveMode = true,
            liveRunning = false,
            liveCountdown = 3,
            liveRepCount = 0,
            liveConfidence = 0f,
            liveWaveform = emptyList(),
            liveElapsedMs = 0L,
            liveSportType = "unknown",
            liveDebug = "",
            livePrompt = "Position your body in the frame",
            liveCalories = 0f,
            liveAverageRepSeconds = 0f,
            liveOverlayBitmap = null,
            liveSourceWidth = 1,
            liveSourceHeight = 1,
            liveLeftPunches = 0,
            liveRightPunches = 0,
            selectedBitmap = null,
            diagnosticBitmap = null,
            sampledDiagnosticFrames = emptyList(),
            sampledPoseFrames = emptyList(),
            frameSamples = emptyList(),
            timelineBitmap = null,
            poseEstimate = null,
            motionSummary = null,
            posterBitmap = null,
            analysis = null,
            lastSavedUri = null,
            lastExportDir = null,
            sourceLabel = "Live camera",
            selectedFrameKey = null,
            status = "Get ready. Workout starts in 3 seconds"
        )
        liveCameraBound = false
        thread {
            for (value in 3 downTo 1) {
                runOnUiThread {
                    if (uiState.liveMode && !uiState.liveRunning) {
                        uiState = uiState.copy(liveCountdown = value)
                    }
                }
                Thread.sleep(1000L)
            }
            runOnUiThread {
                if (uiState.liveMode && !uiState.liveRunning) {
                    uiState = uiState.copy(
                        liveRunning = true,
                        liveCountdown = 0,
                        status = "Live workout started, recording now"
                    )
                    livePreviewView?.let { bindLiveCamera(it) }
                }
            }
        }
    }

    private fun stopLiveWorkoutMode() {
        keepScreenOn(false)
        stopLiveRecording()
        cameraProvider?.unbindAll()
        liveCameraBound = false
        val snapshot = liveWorkoutSession?.finish()
        liveWorkoutSession = null
        if (snapshot == null) {
            uiState = uiState.copy(
                liveMode = false,
                liveRunning = false,
                liveCountdown = 0,
                status = "Live workout ended with no valid result"
            )
            return
        }
        finalizeLiveWorkout(snapshot)
    }

    private fun bindLiveCamera(previewView: PreviewView) {
        if (!uiState.liveMode || !uiState.liveRunning) return
        if (liveCameraBound && livePreviewView === previewView) return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            cameraProvider = provider
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.SD))
                .build()
            val videoCapture = VideoCapture.withOutput(recorder)
            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setTargetResolution(Size(640, 480))
                .setImageQueueDepth(2)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analyzer ->
                    analyzer.setAnalyzer(cameraExecutor, RealtimeFrameAnalyzer { bitmap, timestampMs ->
                        val metrics = liveWorkoutSession?.processFrame(bitmap, timestampMs) ?: return@RealtimeFrameAnalyzer
                        runOnUiThread {
                            uiState = uiState.copy(
                                // A live callback may contain a shorter model window
                                // and briefly report a lower value. Reps are monotonic
                                // during one session; the final report is recalculated
                                // from the complete captured sequence after Stop.
                                // Keep the last valid count when the user
                                // stands up or picks up the phone after a set.
                                // Invalid frames must not add new repetitions.
                                liveRepCount = if (metrics.bodyValid) {
                                    maxOf(uiState.liveRepCount, metrics.repetitionCount)
                                } else {
                                    uiState.liveRepCount
                                },
                                liveConfidence = metrics.confidence,
                                liveWaveform = metrics.waveform,
                                liveElapsedMs = metrics.elapsedMs,
                                liveSportType = metrics.inferredSportType,
                                liveDebug = "gate=${metrics.gateState} | ${metrics.gateReason} | ${metrics.debug}",
                                livePrompt = livePromptFor(metrics.gateState, metrics.gateReason, metrics.repetitionCount),
                                liveCalories = metrics.calories,
                                liveAverageRepSeconds = metrics.averageRepSeconds,
                                liveOverlayBitmap = metrics.overlayBitmap,
                                liveSourceWidth = metrics.sourceWidth,
                                liveSourceHeight = metrics.sourceHeight,
                                liveLeftPunches = metrics.leftPunchCount,
                                liveRightPunches = metrics.rightPunchCount,
                                poseEstimate = metrics.poseEstimate,
                                status = if (uiState.analysisMode == "push_up") {
                                    "Push-up ${metrics.gateState}: ${metrics.gateReason}"
                                } else if (uiState.analysisMode == "boxing") {
                                    "Boxing: L ${metrics.leftPunchCount} / R ${metrics.rightPunchCount}"
                                } else {
                                    "Live tracking: ${sportTypeLabel(metrics.inferredSportType)} ${metrics.repetitionCount} reps"
                                }
                            )
                        }
                    })
                }

            provider.unbindAll()
            try {
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis, videoCapture)
            } catch (_: Throwable) {
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, videoCapture)
            }
            startLiveRecording(videoCapture)
            liveCameraBound = true
        }, ContextCompat.getMainExecutor(this))
    }

    private fun finalizeLiveWorkout(snapshot: LiveWorkoutSnapshot) {
        val candidatePreviews = buildSampledDiagnosticFrames(snapshot.candidateFrames, snapshot.sourceLabel)
        val defaultPreview = candidatePreviews.firstOrNull()
        val selectedBitmap = defaultPreview?.sourceBitmap ?: snapshot.bestFrame
        val selectedPoseEstimate = defaultPreview?.poseEstimate ?: snapshot.bestPoseEstimate
        val selectedLabel = defaultPreview?.sourceLabel ?: snapshot.sourceLabel
        val diagnosticBitmap = PoseDebugRenderer.render(
            selectedBitmap,
            selectedPoseEstimate,
            selectedLabel
        )
        val workoutMetrics = WorkoutInsights.buildSummary(
            motionSummary = snapshot.motionSummary,
            samples = snapshot.frameSamples,
            poseQuality = selectedPoseEstimate.qualityHint
        )
        val history = if (snapshot.motionSummary.repetitionCount > 0) {
            workoutHistoryStore.add(
                WorkoutRecord(
                    timestampMs = System.currentTimeMillis(),
                    sportType = snapshot.motionSummary.inferredSportType,
                    repetitions = snapshot.motionSummary.repetitionCount,
                    durationMs = workoutMetrics.durationMs,
                    calories = workoutMetrics.calories
                )
            )
        } else {
            workoutHistoryStore.load()
        }
        uiState = uiState.copy(
            liveMode = false,
            liveRunning = false,
            selectedBitmap = selectedBitmap,
            diagnosticBitmap = diagnosticBitmap,
            sampledDiagnosticFrames = candidatePreviews,
            sampledPoseFrames = snapshot.sampledPoseFrames,
            frameSamples = snapshot.frameSamples,
            timelineBitmap = WorkoutTimelineRenderer.render(snapshot.motionSummary),
            poseEstimate = selectedPoseEstimate,
            motionSummary = snapshot.motionSummary,
            posterBitmap = null,
            analysis = null,
            lastSavedUri = null,
            sourceLabel = selectedLabel,
            selectedFrameKey = defaultPreview?.key,
            status = "Live workout finished, generating report",
            workoutHistory = history
        )
        pendingLiveExport = snapshot to selectedLabel
        flushPendingLiveExportIfReady()
        analyzeAndGeneratePoster()
    }

    private fun keepScreenOn(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun createLiveRecordingFile(): File {
        val dir = File(getExternalFilesDir(null) ?: cacheDir, "live_records").apply { mkdirs() }
        return File(dir, "live_${System.currentTimeMillis()}.mp4")
    }

    private fun startLiveRecording(videoCapture: VideoCapture<Recorder>) {
        if (liveRecording != null) return
        val outputFile = createLiveRecordingFile()
        liveRecordingFile = outputFile
        val outputOptions = FileOutputOptions.Builder(outputFile).build()
        liveRecording = videoCapture.output
            .prepareRecording(this, outputOptions)
            .start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        runOnUiThread {
                            uiState = uiState.copy(
                                status = "Live workout started, recording to ${outputFile.name}"
                            )
                        }
                    }

                    is VideoRecordEvent.Finalize -> {
                        val fileName = liveRecordingFile?.name ?: outputFile.name
                        val message = if (!event.hasError()) {
                            "Live recording saved: $fileName"
                        } else {
                            "Live recording failed: ${event.error}"
                        }
                        liveRecording = null
                        runOnUiThread {
                            flushPendingLiveExportIfReady()
                            if (!uiState.liveRunning) {
                                uiState = uiState.copy(status = message)
                            }
                        }
                    }
                }
            }
    }

    private fun stopLiveRecording() {
        liveRecording?.stop()
    }

    private fun flushPendingLiveExportIfReady() {
        val pending = pendingLiveExport ?: return
        if (liveRecording != null) {
            uiState = uiState.copy(status = "Live workout finished, finalizing recording and labels")
            return
        }
        pendingLiveExport = null
        autoExportLiveAnnotationPackage(pending.first, pending.second)
    }

    private fun autoExportLiveAnnotationPackage(
        snapshot: LiveWorkoutSnapshot,
        label: String
    ) {
        val analysisMode = uiState.analysisMode
        thread {
            try {
                val result = AnnotationExport.exportVideoAnnotationPackage(
                    context = this,
                    videoLabel = "${label}_live",
                    analysisMode = analysisMode,
                    sampledPoseFrames = snapshot.sampledPoseFrames,
                    frameSamples = snapshot.frameSamples,
                    motionSummary = snapshot.motionSummary,
                    recordedVideoFile = liveRecordingFile,
                    runtimeLog = snapshot.runtimeLog
                )
                runOnUiThread {
                    uiState = uiState.copy(
                        lastExportDir = result.directory.absolutePath,
                        status = "Live report ready. Labels exported to ${result.directory.name}"
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadBitmap(uri: Uri) {
        contentResolver.openInputStream(uri)?.use { stream ->
            val bitmap = BitmapFactory.decodeStream(stream)
            if (bitmap != null) applySelectedBitmap(bitmap, "Album image")
        }
    }

    private fun applySelectedBitmap(bitmap: Bitmap, sourceLabel: String) {
        val poseEstimate = poseEstimator.estimate(bitmap)
        val diagnosticBitmap = PoseDebugRenderer.render(bitmap, poseEstimate, sourceLabel)
        uiState = uiState.copy(
            selectedBitmap = bitmap,
            diagnosticBitmap = diagnosticBitmap,
            sampledDiagnosticFrames = emptyList(),
            sampledPoseFrames = emptyList(),
            frameSamples = emptyList(),
            timelineBitmap = null,
            poseEstimate = poseEstimate,
            motionSummary = null,
            posterBitmap = null,
            analysis = null,
            lastSavedUri = null,
            lastExportDir = null,
            sourceLabel = sourceLabel,
            selectedFrameKey = null,
            status = "Pose analysis ready"
        )
    }

    private fun loadVideo(uri: Uri, sourceLabel: String) {
        uiState = uiState.copy(
            loading = true,
            selectedBitmap = null,
            diagnosticBitmap = null,
            sampledDiagnosticFrames = emptyList(),
            sampledPoseFrames = emptyList(),
            frameSamples = emptyList(),
            timelineBitmap = null,
            poseEstimate = null,
            motionSummary = null,
            posterBitmap = null,
            analysis = null,
            lastSavedUri = null,
            lastExportDir = null,
            sourceLabel = sourceLabel,
            selectedFrameKey = null,
            status = "Parsing video: ${analysisModeLabel(uiState.analysisMode)}"
        )
        thread {
            val result = VideoFrameSampler.extractBestFrame(
                context = this,
                uri = uri,
                poseEstimator = poseEstimator,
                repCounter = repCounter,
                forcedSportType = uiState.analysisMode
            )
            runOnUiThread {
                if (result != null) {
                    val galleryBaseLabel = "$sourceLabel ? ${sportTypeLabel(result.motionSummary.inferredSportType)} ? ${result.motionSummary.repetitionCount} reps"
                    val candidatePreviews = buildSampledDiagnosticFrames(result.sampledPoseFrames, galleryBaseLabel)
                    val selectedPreview = candidatePreviews.firstOrNull { it.timeMs == result.bestFrameTimeMs } ?: candidatePreviews.firstOrNull()
                    val selectedBitmap = selectedPreview?.sourceBitmap ?: result.bestFrame
                    val selectedPoseEstimate = selectedPreview?.poseEstimate ?: result.poseEstimate
                    val selectedLabel = selectedPreview?.sourceLabel ?: "$sourceLabel ? best frame ${result.bestFrameTimeMs}ms / ${result.durationMs}ms"
                    val diagnosticBitmap = PoseDebugRenderer.render(
                        selectedBitmap,
                        selectedPoseEstimate,
                        selectedLabel
                    )
                    uiState = uiState.copy(
                        loading = false,
                        selectedBitmap = selectedBitmap,
                        diagnosticBitmap = diagnosticBitmap,
                        sampledDiagnosticFrames = candidatePreviews,
                        sampledPoseFrames = result.sampledPoseFrames,
                        frameSamples = result.frameSamples,
                        timelineBitmap = WorkoutTimelineRenderer.render(result.motionSummary),
                        poseEstimate = selectedPoseEstimate,
                        motionSummary = result.motionSummary,
                        sourceLabel = selectedLabel,
                        selectedFrameKey = selectedPreview?.key,
                        status = "Video analysis done: ${sportTypeLabel(result.motionSummary.inferredSportType)} ${result.motionSummary.repetitionCount} reps"
                    )
                } else {
                    uiState = uiState.copy(
                        loading = false,
                        status = "Video analysis failed"
                    )
                }
            }
        }
    }

    private fun captureVideo() {
        val uri = createCaptureVideoUri()
        pendingVideoUri = uri
        val intent = Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newUri(contentResolver, "ai_sport_capture_video", uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            uiState = uiState.copy(status = "Opening system camera for recording")
            captureVideoLauncher.launch(intent)
        } catch (_: Throwable) {
            pendingVideoUri = null
            uiState = uiState.copy(status = "Failed to open system camera")
            Toast.makeText(this, "Failed to open system camera", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createCaptureVideoUri(): Uri {
        val dir = File(getExternalFilesDir(null) ?: cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "sport_capture_${System.currentTimeMillis()}.mp4")
        return FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
    }

    private fun analyzeAndGeneratePoster() {
        val originalInput = uiState.selectedBitmap ?: return
        val analysisInput = uiState.diagnosticBitmap ?: originalInput
        val poseEstimate = uiState.poseEstimate
        val motionSummary = uiState.motionSummary
        val sourceLabel = uiState.sourceLabel
        uiState = uiState.copy(loading = true, status = "AI is generating report and poster")
        thread {
            val analysis = sportAnalyzer.analyze(analysisInput, poseEstimate, motionSummary)
            val poster = analysis?.let {
                PosterComposer.createPoster(
                    source = analysisInput,
                    analysis = it,
                    poseEstimate = null,
                    sourceLabel = sourceLabel
                )
            }
            runOnUiThread {
                uiState = uiState.copy(
                    loading = false,
                    analysis = analysis,
                    posterBitmap = poster,
                    status = if (analysis != null && poster != null) {
                        "AI report generated"
                    } else {
                        "Analysis done, poster generation failed"
                    }
                )
            }
        }
    }

    private fun savePoster() {
        val poster = uiState.posterBitmap ?: return
        val uri = PosterComposer.savePoster(this, poster)
        uiState = uiState.copy(
            lastSavedUri = uri,
            status = if (uri != null) "Poster saved to gallery" else "Failed to save poster"
        )
        Toast.makeText(this, uiState.status, Toast.LENGTH_SHORT).show()
    }

    private fun selectCandidateFrame(frame: DiagnosticFramePreview) {
        val diagnosticBitmap = PoseDebugRenderer.render(
            frame.sourceBitmap,
            frame.poseEstimate,
            frame.sourceLabel
        )
        uiState = uiState.copy(
            selectedBitmap = frame.sourceBitmap,
            diagnosticBitmap = diagnosticBitmap,
            poseEstimate = frame.poseEstimate,
            posterBitmap = null,
            analysis = null,
            lastSavedUri = null,
            sourceLabel = frame.sourceLabel,
            selectedFrameKey = frame.key,
            status = "Switched to frame ${frame.timeMs}ms, regenerating report"
        )
        analyzeAndGeneratePoster()
    }

    private fun exportAnnotationPackage() {
        if (uiState.sampledPoseFrames.isEmpty() || uiState.frameSamples.isEmpty()) {
            uiState = uiState.copy(status = "No annotation data to export")
            return
        }
        uiState = uiState.copy(
            loading = true,
            status = "Exporting annotation package with JSON and pose data"
        )
        thread {
            try {
                val result = AnnotationExport.exportVideoAnnotationPackage(
                    context = this,
                    videoLabel = uiState.sourceLabel,
                    analysisMode = uiState.analysisMode,
                    sampledPoseFrames = uiState.sampledPoseFrames,
                    frameSamples = uiState.frameSamples,
                    motionSummary = uiState.motionSummary
                )
                runOnUiThread {
                    uiState = uiState.copy(
                        loading = false,
                        lastExportDir = result.directory.absolutePath,
                        status = "Annotation exported: ${result.frameCount} frames ? ${result.directory.absolutePath}"
                    )
                    Toast.makeText(this, "Annotation export success", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    uiState = uiState.copy(
                        loading = false,
                        status = "Annotation export failed: ${t.message ?: "unknown error"}"
                    )
                    Toast.makeText(this, "Annotation export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun sharePosterImage() {
        val poster = uiState.posterBitmap ?: return
        val uri = PosterComposer.createShareUri(this, poster)
        if (uri == null) {
            uiState = uiState.copy(status = "Failed to create shareable poster file")
            Toast.makeText(this, "Failed to create shareable poster file", Toast.LENGTH_SHORT).show()
            return
        }

        val weChatIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(contentResolver, "ai_sport_poster", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage("com.tencent.mm")
        }
        grantShareUriPermission(uri, weChatIntent)
        try {
            startActivity(weChatIntent)
            uiState = uiState.copy(status = "WeChat share opened")
            return
        } catch (_: Throwable) {
        }

        val genericShare = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(contentResolver, "ai_sport_poster", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        grantShareUriPermission(uri, genericShare)
        try {
            startActivity(Intent.createChooser(genericShare, "Share workout report"))
            uiState = uiState.copy(status = "System share sheet opened")
        } catch (_: Throwable) {
            uiState = uiState.copy(status = "Poster share failed")
            Toast.makeText(this, "Poster share failed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun grantShareUriPermission(uri: Uri, intent: Intent) {
        packageManager.queryIntentActivities(intent, 0).forEach { resolveInfo ->
            grantUriPermission(
                resolveInfo.activityInfo.packageName,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AiSportScreen() {
        var selectedSectionName by rememberSaveable { mutableStateOf(AppSection.HOME.name) }
        val selectedSection = AppSection.valueOf(selectedSectionName)
        MaterialTheme {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("AI Sport", fontWeight = FontWeight.ExtraBold)
                                Text(
                                    if (uiState.liveRunning) "LIVE SESSION" else t(selectedSection.titleKey),
                                    color = Color(0xFF64748B),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color(0xFFF6F1E7),
                            titleContentColor = Color(0xFF111827)
                        )
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFFFFFCF6)) {
                        AppSection.entries.forEach { section ->
                            NavigationBarItem(
                                selected = selectedSection == section,
                                onClick = { selectedSectionName = section.name },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color(0xFF0F172A),
                                    selectedTextColor = Color(0xFF0F172A),
                                    indicatorColor = Color(0xFFD9F4E7),
                                    unselectedIconColor = Color(0xFF64748B),
                                    unselectedTextColor = Color(0xFF64748B)
                                ),
                                icon = {
                                    Text(
                                        section.symbol,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                label = {
                                    Text(t(section.titleKey), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            )
                        }
                    }
                },
                containerColor = Color(0xFFF7F3EA)
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFFF7F0E2),
                                    Color(0xFFF9FBFF),
                                    Color(0xFFF1F7EE)
                                )
                            )
                        )
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (uiState.liveMode) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            LiveWorkoutCard(uiState)
                            PrimaryActionButton(
                                label = if (uiState.liveCountdown > 0) "Cancel" else "Finish Workout",
                                enabled = uiState.liveMode,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { stopLiveWorkoutMode() }
                            )
                        }
                    } else {
                        when (selectedSection) {
                            AppSection.HOME -> {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    HomeScreen(
                                        state = uiState,
                                        text = ::t,
                                        format = { key, values -> tf(key, *values) },
                                        onStartTraining = { selectedSectionName = AppSection.WORKOUT.name },
                                        onOpenReport = { selectedSectionName = AppSection.REPORT.name },
                                        onOpenProfile = { selectedSectionName = AppSection.PROFILE.name },
                                        onGoalChanged = { goal ->
                                            uiState = uiState.copy(
                                                workoutHistory = workoutHistoryStore.setMonthlyGoal(goal),
                                                status = "Monthly goal set to $goal sessions"
                                            )
                                        }
                                    )
                                }
                            }
                            AppSection.WORKOUT -> {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    TrainingScreen(
                                        state = uiState,
                                        text = ::t,
                                        format = { key, values -> tf(key, *values) },
                                        onTargetChanged = { target ->
                                            uiState = uiState.copy(targetReps = target, status = tf("workout_goal_set", target))
                                        },
                                        onModeChanged = { mode -> uiState = uiState.copy(analysisMode = mode) },
                                        onStartWorkout = { ensureCameraPermissionAndStart() }
                                    )
                                }
                            }
                            AppSection.REPORT -> {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    ReportScreen(
                                        analysis = uiState.analysis,
                                        motionSummary = uiState.motionSummary,
                                        samples = uiState.frameSamples,
                                        fallbackQuality = uiState.poseEstimate?.qualityHint,
                                        poster = uiState.posterBitmap,
                                        bestFrame = uiState.selectedBitmap,
                                        timeline = uiState.timelineBitmap,
                                        onShare = { sharePosterImage() }
                                    )
                                }
                            }
                            AppSection.PROFILE -> {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    ProfileScreen(
                                        state = uiState,
                                        text = ::t,
                                        onLanguageChanged = { changeLanguage(it) },
                                        onDeveloperChanged = { enabled -> uiState = uiState.copy(developerMode = enabled) }
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                            ProductToolsCard()
                                        ActionArea()
                                        PreviewCard("Source frame", uiState.selectedBitmap)
                                        PreviewCard("Pose overlay", uiState.diagnosticBitmap)
                                        SampledFrameGallery(uiState.sampledDiagnosticFrames, uiState.selectedFrameKey) { frame ->
                                            selectCandidateFrame(frame)
                                        }
                                        AnalysisCard(uiState.analysis, uiState.lastSavedUri)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    @Composable
    private fun HeroHeader(state: SportUiState) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            shape = RoundedCornerShape(32.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF0F172A),
                                Color(0xFF21415C),
                                Color(0xFF2F6A60)
                            )
                        ),
                        shape = RoundedCornerShape(32.dp)
                    )
                    .padding(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        t("hero_kicker"),
                        color = Color.White.copy(alpha = 0.74f),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                    Text(
                        if (state.liveRunning) t("hero_live") else t("hero_idle"),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 30.sp,
                        lineHeight = 34.sp
                    )
                    Text(
                        if (state.liveRunning) {
                            "${sportTypeLabel(state.liveSportType)} ? ${state.liveRepCount} reps ? ${WorkoutInsights.formatCalories(state.liveCalories)}"
                        } else {
                            t("hero_subtitle")
                        },
                        color = Color(0xFFDCE6E0),
                        fontSize = 15.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HeroBadge(if (state.modelReady) t("hero_model_ready") else t("hero_model_missing"))
                        HeroBadge(if (state.liveRunning) t("hero_live_running") else t("hero_idle_badge"))
                    }
                }
            }
        }
    }

    @Composable
    private fun HeroBadge(label: String) {
        Card(
            shape = RoundedCornerShape(99.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.14f))
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    @Composable
    private fun StatusCard(state: SportUiState) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(t("status_title"), fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827), fontSize = 22.sp)
                Text(state.status, color = Color(0xFF475569), lineHeight = 22.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SmallMetricCard(t("status_coach"), if (state.modelReady) t("status_ready") else t("status_starting"), Modifier.weight(1f))
                    SmallMetricCard(t("status_today"), tf("status_reps", state.workoutHistory.todayRepetitions), Modifier.weight(1f))
                    SmallMetricCard(t("status_streak"), tf("status_days", state.workoutHistory.currentStreakDays), Modifier.weight(1f))
                }
                Text(t("privacy"), color = Color(0xFF0F766E))
                if (state.developerMode) {
                    Text("Source: ${state.sourceLabel}", color = Color(0xFF334155))
                    state.poseEstimate?.let {
                        Text(
                            "Pose: ${it.engineName} ? score=${"%.2f".format(it.score)} ? ${it.qualityHint}",
                            color = Color(0xFF6D4CC3)
                        )
                    }
                }
                if (state.loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Processing frame and pose...", color = Color(0xFF475569))
                    }
                }
            }
        }
    }

    @Composable
    private fun HomeQuickStart(
        onStartWorkout: () -> Unit,
        onOpenTools: () -> Unit,
        onOpenReport: () -> Unit
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF135C54), Color(0xFF0F2E3D))),
                        RoundedCornerShape(28.dp)
                    )
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("START A FOCUSED SET", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9BE7CF))
                Text(t("home_start_title"), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Text(t("home_start_body"), color = Color(0xFFD7E9E4), lineHeight = 20.sp)
                PrimaryActionButton(
                    label = t("home_start_live"),
                    enabled = uiState.modelReady,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStartWorkout
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    SecondaryActionButton(t("home_import"), true, Modifier.weight(1f), onOpenTools)
                    SecondaryActionButton(t("home_report"), true, Modifier.weight(1f), onOpenReport)
                }
            }
        }
    }

    @Composable
    private fun ProductSectionHeading(eyebrow: String, title: String, body: String) {
        Column(
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 0.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(eyebrow, color = Color(0xFF0F766E), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(title, color = Color(0xFF111827), fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 31.sp)
            Text(body, color = Color(0xFF64748B), fontSize = 14.sp, lineHeight = 20.sp)
        }
    }

    @Composable
    private fun TodayCoachPlanCard(history: WorkoutHistoryState, targetReps: Int) {
        val completed = history.todayCompleted > 0
        val title = if (completed) t("today_complete") else t("today_plan")
        val message = if (completed) {
            tf("today_complete_message", history.todayRepetitions, targetReps)
        } else {
            tf("today_plan_message", targetReps)
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (completed) Color(0xFFE8F7EE) else Color(0xFFFFF7E8)
            )
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (completed) t("today_complete_kicker") else t("today_kicker"),
                    color = if (completed) Color(0xFF15803D) else Color(0xFFB45309),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(title, color = Color(0xFF111827), fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text(message, color = Color(0xFF475569), lineHeight = 21.sp)
                Text(
                    if (completed) tf("today_streak", history.currentStreakDays) else t("today_tip"),
                    color = Color(0xFF0F766E),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }
    }

    @Composable
    private fun WeeklyCheckInCard(history: WorkoutHistoryState) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(t("week_title"), color = Color(0xFF111827), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    history.weekDays.forEach { day ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(t("week_${day.label}"), color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(
                                        if (day.completed) Color(0xFF24A77A) else Color(0xFFF1F5F9),
                                        RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (day.completed) "OK" else day.dayOfMonth.toString(),
                                    color = if (day.completed) Color.White else Color(0xFF64748B),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                Text(
                    t("week_description"),
                    color = Color(0xFF64748B),
                    fontSize = 12.sp
                )
            }
        }
    }

    @Composable
    private fun ProductToolsCard() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Analyze a workout", color = Color(0xFF111827), fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text("Import a workout image or video. AI will create a private on-device report.", color = Color(0xFF64748B))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    PrimaryActionButton("Choose video", true, Modifier.weight(1f)) {
                        pickVideoLauncher.launch("video/*")
                    }
                    SecondaryActionButton("Choose image", true, Modifier.weight(1f)) {
                        pickImageLauncher.launch("image/*")
                    }
                }
                if (uiState.selectedBitmap != null) {
                    PrimaryActionButton(
                        label = "Generate AI report",
                        enabled = uiState.modelReady && !uiState.loading,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { analyzeAndGeneratePoster() }
                    )
                }
                Text("Privacy: pose analysis runs locally on this phone. Your video is not uploaded.", color = Color(0xFF0F766E), fontSize = 12.sp)
                Text(t("language"), color = Color(0xFF111827), fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ModeChip(t("language_english"), uiState.languageCode == "en", Modifier.weight(1f)) {
                        changeLanguage("en")
                    }
                    ModeChip(t("language_chinese"), uiState.languageCode == "zh", Modifier.weight(1f)) {
                        changeLanguage("zh")
                    }
                }
            }
        }
    }

    @Composable
    private fun DeveloperModeCard(enabled: Boolean, onToggle: () -> Unit) {
        OutlinedButton(
            onClick = onToggle,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(if (enabled) "Hide developer tools" else "Developer tools", fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun MonthlyPlanCard(history: WorkoutHistoryState, onGoalChanged: (Int) -> Unit) {
        val progress = (history.monthlyCompleted.toFloat() / history.monthlyGoal).coerceIn(0f, 1f)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF10243C))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(t("month_title"), color = Color(0xFFB7D8D1), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                    Text("${history.monthlyCompleted}", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        tf("month_sessions", history.monthlyGoal),
                        color = Color(0xFFDCE7E5),
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                        fontSize = 15.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(9.dp)
                        .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(9.dp)
                            .background(Color(0xFF4FD1A1), RoundedCornerShape(20.dp))
                    )
                }
                Text(
                    tf("month_progress", history.activeDaysThisMonth, history.currentStreakDays),
                    color = Color(0xFFB7D8D1),
                    fontSize = 14.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(8, 12, 16).forEach { goal ->
                        ModeChip("$goal", history.monthlyGoal == goal, Modifier.weight(1f)) {
                            onGoalChanged(goal)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun WorkoutHistoryCard(history: WorkoutHistoryState) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(t("history_title"), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827))
                if (history.recentRecords.isEmpty()) {
                    Text(t("history_empty"), color = Color(0xFF64748B))
                } else {
                    history.recentRecords.forEach { record ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    sportTypeLabel(record.sportType),
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1E293B)
                                )
                                Text(
                                    SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(record.timestampMs)),
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                tf("history_record", record.repetitions, WorkoutInsights.formatCalories(record.calories)),
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF277A67),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun WorkoutSetupCard(onStartWorkout: () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(t("workout_title"), fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827), fontSize = 26.sp)
                Text(t("workout_setup"), color = Color(0xFF64748B))
                Text(t("workout_target"), fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(5, 10, 20).forEach { target ->
                        ModeChip(tf("workout_reps", target), uiState.targetReps == target, Modifier.weight(1f)) {
                            uiState = uiState.copy(targetReps = target, status = tf("workout_goal_set", target))
                        }
                    }
                }
                Text(t("workout_action"), fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ModeChip(t("workout_auto"), uiState.analysisMode == "auto", Modifier.weight(1f)) {
                        uiState = uiState.copy(analysisMode = "auto")
                    }
                    ModeChip(t("workout_pushup"), uiState.analysisMode == "push_up", Modifier.weight(1f)) {
                        uiState = uiState.copy(analysisMode = "push_up")
                    }
                    ModeChip(t("workout_boxing", "Boxing"), uiState.analysisMode == "boxing", Modifier.weight(1f)) {
                        uiState = uiState.copy(analysisMode = "boxing")
                    }
                }
                PrimaryActionButton(
                    label = tf("workout_start", uiState.targetReps),
                    enabled = uiState.modelReady && !uiState.liveRunning,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStartWorkout
                )
            }
        }
    }

    @Composable
    private fun TrainingStartGuide() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFEEF4FF))
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Before you start", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827))
                TrainingGuideStep("1", "Place phone sideways", "Set it at body height, about 1.5-2 m away.")
                TrainingGuideStep("2", "Keep your full body visible", "Show shoulders, elbows, wrists, hips and feet.")
                TrainingGuideStep("3", "Follow the 3-second countdown", "AI starts counting after your pose is ready.")
            }
        }
    }

    @Composable
    private fun TrainingGuideStep(number: String, title: String, detail: String) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(Color(0xFF1D4ED8), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(number, color = Color.White, fontWeight = FontWeight.ExtraBold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Color(0xFF1E293B), fontWeight = FontWeight.Bold)
                Text(detail, color = Color(0xFF64748B), fontSize = 12.sp)
            }
        }
    }

    @Composable
    private fun WorkoutReadinessCard(state: SportUiState) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFEEF6F1))
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("ready_title"), fontWeight = FontWeight.Bold, color = Color(0xFF14532D))
                Text(
                    if (state.modelReady) t("ready_body") else t("ready_loading"),
                    color = Color(0xFF355B47)
                )
            }
        }
    }

    @Composable
    private fun EmptyReportCard() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("report_empty_title"), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827))
                Text(t("report_empty_body"), color = Color(0xFF64748B))
            }
        }
    }

    @Composable
    private fun ActionArea() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Controls", fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827), fontSize = 22.sp)
                Text(
                    "Live mode is for realtime demo impact. Photo and video modes are for analysis, annotation export and poster generation. Candidate frames can be switched anytime.",
                    color = Color(0xFF64748B)
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Analysis Mode", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        ModeChip("Auto", uiState.analysisMode == "auto", Modifier.weight(1f)) {
                            uiState = uiState.copy(analysisMode = "auto", status = "Switched to auto recognition mode")
                        }
                        ModeChip("Squat", uiState.analysisMode == "squat", Modifier.weight(1f)) {
                            uiState = uiState.copy(analysisMode = "squat", status = "Switched to squat mode")
                        }
                        ModeChip("Push-up", uiState.analysisMode == "push_up", Modifier.weight(1f)) {
                            uiState = uiState.copy(analysisMode = "push_up", status = "Switched to push-up mode")
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Workout Target", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(5, 10, 20).forEach { target ->
                            ModeChip(
                                label = "$target reps",
                                selected = uiState.targetReps == target,
                                modifier = Modifier.weight(1f)
                            ) {
                                uiState = uiState.copy(
                                    targetReps = target,
                                    status = "Target set to $target reps"
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Live Workout", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryActionButton(
                            label = "Start Live · ${uiState.targetReps} reps",
                            enabled = uiState.modelReady && !uiState.liveRunning,
                            modifier = Modifier.weight(1f),
                            onClick = { ensureCameraPermissionAndStart() }
                        )
                        SecondaryActionButton(
                            label = "Stop",
                            enabled = uiState.liveRunning,
                            modifier = Modifier.weight(1f),
                            onClick = { stopLiveWorkoutMode() }
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Input", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryActionButton("Choose Image", true, Modifier.weight(1f)) {
                            pickImageLauncher.launch("image/*")
                        }
                        PrimaryActionButton("Take Photo", true, Modifier.weight(1f)) {
                            takePicturePreviewLauncher.launch(null)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryActionButton("Choose Video", true, Modifier.weight(1f)) {
                            pickVideoLauncher.launch("video/*")
                        }
                        SecondaryActionButton("Record Video", true, Modifier.weight(1f)) {
                            captureVideo()
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Output", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryActionButton(
                            label = "Generate Report",
                            enabled = uiState.modelReady && uiState.selectedBitmap != null && !uiState.loading,
                            modifier = Modifier.weight(1f),
                            onClick = { analyzeAndGeneratePoster() }
                        )
                        SecondaryActionButton(
                            label = "Save Poster",
                            enabled = uiState.posterBitmap != null && !uiState.loading,
                            modifier = Modifier.weight(1f),
                            onClick = { savePoster() }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryActionButton(
                            label = "Export Labels",
                            enabled = uiState.sampledPoseFrames.isNotEmpty() && !uiState.loading,
                            modifier = Modifier.weight(1f),
                            onClick = { exportAnnotationPackage() }
                        )
                        SecondaryActionButton(
                            label = "Share Poster",
                            enabled = uiState.posterBitmap != null && !uiState.loading,
                            modifier = Modifier.weight(1f),
                            onClick = { sharePosterImage() }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun ModeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        Button(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (selected) Color(0xFF111827) else Color(0xFFF3F4F6),
                contentColor = if (selected) Color.White else Color(0xFF475569)
            )
        ) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun PrimaryActionButton(
        label: String,
        enabled: Boolean,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF6D4CC3),
                contentColor = Color.White,
                disabledContainerColor = Color(0xFFD8D2EA),
                disabledContentColor = Color.White.copy(alpha = 0.72f)
            )
        ) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun SecondaryActionButton(
        label: String,
        enabled: Boolean,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(20.dp)
        ) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun LiveWorkoutCard(state: SportUiState) {
        val quality = movementQuality(
            confidence = state.liveConfidence,
            poseQuality = state.poseEstimate?.qualityHint,
            averageRepSeconds = state.liveAverageRepSeconds,
            repetitions = state.liveRepCount
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Live Workout", fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827), fontSize = 24.sp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .background(
                            brush = Brush.linearGradient(
                                listOf(Color(0xFFF2E8D7), Color(0xFFF8FBFF), Color(0xFFEAF7F0))
                            ),
                            shape = RoundedCornerShape(24.dp)
                        )
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                        factory = { context ->
                            PreviewView(context).also { previewView ->
                                previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
                                livePreviewView = previewView
                                bindLiveCamera(previewView)
                            }
                        },
                        update = { previewView ->
                            livePreviewView = previewView
                            bindLiveCamera(previewView)
                        }
                    )
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                        factory = { context -> PoseOverlayView(context) },
                        update = { overlayView ->
                            val bitmap = state.liveOverlayBitmap
                            overlayView.setPose(
                                state.poseEstimate,
                                state.liveSourceWidth,
                                state.liveSourceHeight,
                                mirrorX = true,
                                rotateCcw90 = true
                            )
                        }
                    )
                    if (state.liveCountdown > 0) {
                        Card(
                            modifier = Modifier.align(Alignment.Center),
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xE60F172A))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 30.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("GET READY", color = Color(0xFFB8F2D0), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(
                                    state.liveCountdown.toString(),
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 64.sp
                                )
                                Text("Target  ${state.targetReps} reps", color = Color.White.copy(alpha = 0.82f))
                            }
                        }
                    }
                    // One compact top HUD keeps the center of the camera view free for the body.
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Card(
                            modifier = Modifier.width(104.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xCC0F172A))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text("REPS", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
                                Text(
                                    state.liveRepCount.toString(),
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 38.sp
                                )
                                Text(sportTypeLabel(state.liveSportType), color = Color(0xFFF6D777), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
                                if (state.liveSportType == "boxing") {
                                    Text("L ${state.liveLeftPunches} / R ${state.liveRightPunches}", color = Color(0xFFB8F2D0), fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                        }
                        Card(
                            modifier = Modifier.width(142.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xEEFFFFFF))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(modifier = Modifier.size(7.dp).background(liveStatusColor(state), RoundedCornerShape(99.dp)))
                                    Text(liveStatusLabel(state), color = liveStatusColor(state), fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                                }
                                Text("${WorkoutInsights.formatDuration(state.liveElapsedMs)}  ·  ${WorkoutInsights.formatCalories(state.liveCalories)}", color = Color(0xFFB45309), fontSize = 11.sp, maxLines = 1)
                                Text("Pace ${WorkoutInsights.formatPace(state.liveAverageRepSeconds)}", color = Color(0xFF0F766E), fontSize = 11.sp, maxLines = 1)
                                Text("Form ${quality.score} · ${quality.label}", color = quality.color, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                    Card(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xE60F172A)),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            state.livePrompt,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 2
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Card(
                        modifier = Modifier.weight(1.05f),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Pose Skeleton", fontWeight = FontWeight.SemiBold, color = Color(0xFF111827))
                            val overlay = state.liveOverlayBitmap
                            if (overlay != null) {
                                Image(
                                    bitmap = overlay.asImageBitmap(),
                                    contentDescription = "live_overlay",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .background(Color.White, RoundedCornerShape(16.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                PlaceholderBox("Skeleton preview will appear after live camera starts.", 180)
                            }
                        }
                    }
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Motion Curve", fontWeight = FontWeight.SemiBold, color = Color(0xFF111827))
                            LiveWorkoutChart(values = state.liveWaveform)
                        }
                    }
                }
                Text(
                    "${quality.coaching} Analysis stays on this phone; your video is never uploaded.",
                    color = Color(0xFF64748B),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    @Composable
    private fun WorkoutReportCard(
        analysis: SportAnalysis?,
        motionSummary: VideoMotionSummary?,
        samples: List<ExerciseFrameSample>,
        fallbackQuality: String?
    ) {
        val metrics = WorkoutInsights.buildSummary(motionSummary, samples, fallbackQuality, analysis?.sportType)
        val quality = movementQuality(
            confidence = motionSummary?.confidence ?: 0f,
            poseQuality = analysis?.poseQuality ?: fallbackQuality,
            averageRepSeconds = metrics.averageRepSeconds,
            repetitions = motionSummary?.repetitionCount ?: 0
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Your achievement", fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = Color(0xFF111827))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("SESSION COMPLETE", color = Color(0xFFB8F2D0), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text(
                            reportHeadline(motionSummary?.repetitionCount ?: 0, metrics.averageRepSeconds),
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp
                        )
                        Text(
                            "Analyzed on device with pose and motion signals",
                            color = Color(0xFFCBD5E1),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Text(
                    analysis?.summaryTitle?.ifBlank { "This session has been analyzed. Review reps, duration, pace, calories and posture quality below." }
                        ?: "This session has been analyzed. Review reps, duration, pace, calories and posture quality below.",
                    color = Color(0xFF475569)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    SmallMetricCard("REPS", (motionSummary?.repetitionCount ?: 0).toString(), Modifier.weight(1f))
                    SmallMetricCard("DURATION", WorkoutInsights.formatDuration(metrics.durationMs), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    SmallMetricCard("PACE", WorkoutInsights.formatPace(metrics.averageRepSeconds), Modifier.weight(1f))
                    SmallMetricCard("ENERGY", WorkoutInsights.formatCalories(metrics.calories), Modifier.weight(1f))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ReportHighlight(
                        title = "Movement",
                        value = if ((motionSummary?.repetitionCount ?: 0) > 0) "Completed" else "Needs review",
                        color = if ((motionSummary?.repetitionCount ?: 0) > 0) Color(0xFF0F766E) else Color(0xFFB45309),
                        modifier = Modifier.weight(1f)
                    )
                    ReportHighlight(
                        title = "Movement quality",
                        value = "${quality.score} / ${quality.label}",
                        color = quality.color,
                        modifier = Modifier.weight(1f)
                    )
                    ReportHighlight(
                        title = "On-device",
                        value = "Private",
                        color = Color(0xFF1D4ED8),
                        modifier = Modifier.weight(1f)
                    )
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Posture Advice", fontWeight = FontWeight.SemiBold, color = Color(0xFF111827))
                        Text(
                            analysis?.postureAdvice?.ifBlank { metrics.advice } ?: metrics.advice,
                            color = Color(0xFF475569)
                        )
                        Text(quality.coaching, color = quality.color, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Best shot: ${analysis?.bestShotLabel?.ifBlank { metrics.bestShotLabel } ?: metrics.bestShotLabel}",
                            color = Color(0xFF6D4CC3)
                        )
                    }
                }
                PrimaryActionButton(
                    label = "Share my achievement",
                    enabled = uiState.posterBitmap != null && !uiState.loading,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { sharePosterImage() }
                )
            }
        }
    }

    @Composable
    private fun SmallMetricCard(label: String, value: String, modifier: Modifier = Modifier) {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label, color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                Text(value, color = Color(0xFF111827), fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
            }
        }
    }

    @Composable
    private fun PreviewCard(title: String, bitmap: Bitmap?) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                if (bitmap == null) {
                    PlaceholderBox("No image available yet.", 120)
                } else {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                            .background(Color(0xFFF8FAFC), RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    @Composable
    private fun PlaceholderBox(text: String, heightDp: Int) {
        Text(
            text,
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp.dp)
                .background(Color(0xFFF8FAFC), RoundedCornerShape(18.dp))
                .padding(24.dp),
            color = Color(0xFF64748B)
        )
    }

    @Composable
    private fun SampledFrameGallery(
        frames: List<DiagnosticFramePreview>,
        selectedFrameKey: String?,
        onSelect: (DiagnosticFramePreview) -> Unit
    ) {
        if (frames.isEmpty()) return
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Candidate Frames", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                Text(
                    "Tap a frame to switch the main shot and regenerate the report.",
                    color = Color(0xFF64748B),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    frames.forEach { frame ->
                        val selected = frame.key == selectedFrameKey
                        Card(
                            modifier = Modifier
                                .width(280.dp)
                                .clickable { onSelect(frame) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) Color(0xFFEDE9FE) else Color(0xFFF8FAFC)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Image(
                                    bitmap = frame.bitmap.asImageBitmap(),
                                    contentDescription = "sample_${frame.timeMs}",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .background(Color.White, RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Text(
                                    if (selected) {
                                        "Selected ? ${frame.timeMs}ms ? score=${"%.2f".format(frame.score)}"
                                    } else {
                                        "${frame.timeMs}ms ? score=${"%.2f".format(frame.score)}"
                                    },
                                    color = if (selected) Color(0xFF6D4CC3) else Color(0xFF475569),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun AnalysisCard(analysis: SportAnalysis?, savedUri: String?) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Structured Result", fontWeight = FontWeight.Bold, color = Color(0xFF111827))
                if (analysis == null) {
                    Text("The generated summary, advice and raw JSON will appear here.", color = Color(0xFF64748B))
                } else {
                    Text("Title: ${analysis.summaryTitle.ifBlank { "Workout Report" }}")
                    Text("Sport: ${sportTypeLabel(analysis.sportType)}")
                    Text("Reps: ${analysis.repetitionCount}")
                    Text("Stage: ${analysis.stage.ifBlank { "-" }}")
                    Text("Pose: ${analysis.poseQuality}")
                    Text("Calories: ${WorkoutInsights.formatCalories(analysis.calories)}")
                    Text("Duration: ${WorkoutInsights.formatDuration(analysis.durationMs)}")
                    Text("Advice: ${analysis.postureAdvice.ifBlank { analysis.riskTip.ifBlank { "-" } }}")
                    if (savedUri != null) {
                        Text("Gallery URI: $savedUri", color = Color(0xFF0F766E))
                    }
                    Text("Raw JSON: ${analysis.rawJson}", color = Color(0xFF64748B))
                }
            }
        }
    }

    private fun livePromptFor(gateState: String, reason: String, reps: Int): String {
        return when {
            gateState == "boxing" -> reason.ifBlank { "Return to guard, then throw a straight punch" }
            gateState == "invalid" -> reason.ifBlank { "Show more of your body to start counting" }
            reps > 0 -> "Great rhythm. Keep your body straight"
            reason.contains("ready", ignoreCase = true) -> "Ready. Start your first repetition"
            reason.contains("down", ignoreCase = true) -> "Lower with control"
            else -> "Keep your body straight and move steadily"
        }
    }

    private fun movementQuality(
        confidence: Float,
        poseQuality: String?,
        averageRepSeconds: Float,
        repetitions: Int
    ): MovementQuality {
        val poseBonus = when (poseQuality?.lowercase(Locale.ROOT)) {
            "excellent" -> 28
            "good" -> 20
            "fair" -> 12
            "needs_attention" -> 4
            else -> 7
        }
        val rhythmBonus = when {
            repetitions <= 0 -> 0
            averageRepSeconds in 1.5f..6.5f -> 15
            averageRepSeconds in 0.8f..9f -> 7
            else -> 2
        }
        var score = 35 + poseBonus + rhythmBonus + (confidence.coerceIn(0f, 1f) * 18f).toInt()
        if (repetitions <= 0) score = minOf(score, 59)
        score = score.coerceIn(0, 100)
        return when {
            score >= 85 -> MovementQuality(score, "Excellent", Color(0xFF15803D), "Excellent form. Keep your current rhythm.")
            score >= 70 -> MovementQuality(score, "Good", Color(0xFF0F766E), "Good control. Slow down slightly for cleaner reps.")
            repetitions > 0 -> MovementQuality(score, "Needs adjustment", Color(0xFFB45309), "Keep your body straight and make each rep more deliberate.")
            else -> MovementQuality(score, "Get positioned", Color(0xFFB45309), "Show your full body before AI starts evaluating form.")
        }
    }

    @Composable
    private fun ReportHighlight(
        title: String,
        value: String,
        color: Color,
        modifier: Modifier = Modifier
    ) {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Color(0xFF64748B), style = MaterialTheme.typography.labelSmall)
                Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }

    private fun liveStatusLabel(state: SportUiState): String {
        return when {
            state.liveRunning && state.liveRepCount >= state.targetReps -> "TARGET REACHED"
            state.livePrompt.contains("more of your body", ignoreCase = true) -> "ADJUST POSITION"
            state.livePrompt.contains("position", ignoreCase = true) -> "ADJUST POSITION"
            state.liveRepCount > 0 -> "TRACKING"
            state.liveConfidence >= 0.55f -> "READY"
            else -> "ANALYZING"
        }
    }

    private fun liveStatusColor(state: SportUiState): Color {
        return when (liveStatusLabel(state)) {
            "TRACKING" -> Color(0xFF4ADE80)
            "TARGET REACHED" -> Color(0xFF34D399)
            "READY" -> Color(0xFFFACC15)
            "ADJUST POSITION" -> Color(0xFFF97316)
            else -> Color(0xFF60A5FA)
        }
    }

    private fun reportHeadline(reps: Int, paceSeconds: Float): String {
        return when {
            reps <= 0 -> "Ready for your next set"
            paceSeconds in 0.1f..1.3f -> "Powerful set. Slow down for cleaner reps"
            reps >= 10 -> "Strong set. You kept the momentum"
            else -> "Great work. Your movement was captured"
        }
    }

    private fun analysisModeLabel(mode: String): String = when (mode) {
        "boxing" -> "Boxing"
        "squat" -> "Squat"
        "push_up" -> "Push-up"
        else -> "Auto"
    }

    private fun sportTypeLabel(type: String): String = when (type) {
        "boxing" -> "Boxing"
        "squat" -> "Squat"
        "push_up" -> "Push-up"
        "sit_up" -> "Sit-up"
        else -> "Unknown"
    }

    private fun buildSampledDiagnosticFrames(
        frames: List<SampledPoseFrame>,
        baseLabel: String
    ): List<DiagnosticFramePreview> {
        return frames.map { frame ->
            DiagnosticFramePreview(
                key = buildFrameKey(frame.timeMs),
                timeMs = frame.timeMs,
                score = frame.poseEstimate.score,
                bitmap = PoseDebugRenderer.renderThumbnail(
                    source = frame.bitmap,
                    poseEstimate = frame.poseEstimate,
                    sourceLabel = "${frame.timeMs}ms",
                    withHeader = false
                ),
                sourceBitmap = frame.bitmap,
                poseEstimate = frame.poseEstimate,
                sourceLabel = "$baseLabel ? ${frame.timeMs}ms"
            )
        }
    }

    private fun buildFrameKey(timeMs: Long): String = "frame_$timeMs"
}
