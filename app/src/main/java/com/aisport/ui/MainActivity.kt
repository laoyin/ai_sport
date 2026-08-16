package com.aisport.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.util.Log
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.aisport.camera.LiveWorkoutSession
import com.aisport.camera.LiveWorkoutSnapshot
import com.aisport.camera.RealtimeFrameAnalyzer
import com.aisport.coach.CoachCue
import com.aisport.engine.MnnEngine
import com.aisport.exercise.BoxingCounter
import com.aisport.exercise.ExerciseAnalyzer
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.poster.PoseDebugRenderer
import com.aisport.poster.PosterComposer
import com.aisport.poster.MotionHighlightComposer
import com.aisport.poster.WorkoutTimelineRenderer
import com.aisport.pose.NativePoseEstimator
import com.aisport.pose.PoseEstimate
import com.aisport.rep.NativeRepCounter
import com.aisport.training.AnnotationExport
import com.aisport.ui.screens.DeveloperActions
import com.aisport.video.SampledPoseFrame
import com.aisport.video.VideoFrameSampler
import com.aisport.video.VideoMotionSummary
import com.aisport.vision.SportAnalysis
import com.aisport.vision.SportAnalyzer
import com.aisport.vision.MultiFrameReviewComposer
import com.aisport.workout.WorkoutHistoryState
import com.aisport.workout.WorkoutHistoryStore
import com.aisport.workout.WorkoutInsights
import com.aisport.workout.WorkoutRecord
import com.aisport.voice.TtsSpeaker
import com.aisport.voice.AsrDecoder
import com.aisport.voice.HandsFreeVoiceMonitor
import com.aisport.voice.SherpaAsrDecoder
import com.aisport.voice.UnavailableDecoder
import com.aisport.voice.VoiceRuntimeLog
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

data class SportUiState(
    val modelReady: Boolean = false,
    val loading: Boolean = false,
    val status: String = "Waiting for model and input",
    val analysisMode: String = "squat",
    val analysis: SportAnalysis? = null,
    val selectedBitmap: Bitmap? = null,
    val diagnosticBitmap: Bitmap? = null,
    val qwenReviewBitmap: Bitmap? = null,
    val coachEvents: List<CoachCue> = emptyList(),
    val sampledDiagnosticFrames: List<DiagnosticFramePreview> = emptyList(),
    val sampledPoseFrames: List<SampledPoseFrame> = emptyList(),
    val frameSamples: List<ExerciseFrameSample> = emptyList(),
    val timelineBitmap: Bitmap? = null,
    val poseEstimate: PoseEstimate? = null,
    val motionSummary: VideoMotionSummary? = null,
    val posterBitmap: Bitmap? = null,
    val highlightVideoPath: String? = null,
    val highlightCaption: String = "",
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
    val livePerSportReps: Map<String, Int> = emptyMap(),
    val perSportReps: Map<String, Int> = emptyMap(),
    val workoutHistory: WorkoutHistoryState = WorkoutHistoryState(),
    val developerMode: Boolean = false,
    val languageCode: String = "en",
    val asrReady: Boolean = false,
    val voiceListening: Boolean = false,
    val coachQuestion: String = "",
    val coachAnswer: String = "",
    val perSportAnalyses: List<SportAnalysis> = emptyList()
)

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
    private lateinit var coachSpeaker: TtsSpeaker
    private var asrDecoder: AsrDecoder = UnavailableDecoder
    private lateinit var voiceMonitor: HandsFreeVoiceMonitor

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    // A/B 开关: false = 实时运动不录像（验证录像流是否挤占分析送帧）。
    private val LIVE_RECORDING_ENABLED = false
    private var cameraProvider: ProcessCameraProvider? = null
    private var livePreviewView: PreviewView? = null
    private var liveCameraBound = false
    private var liveCameraBinding = false
    private var liveWorkoutSession: LiveWorkoutSession? = null
    private var liveRecording: Recording? = null
    private var liveRecordingFile: File? = null
    private var pendingLiveExport: Pair<LiveWorkoutSnapshot, String>? = null
    private var pendingVideoUri: Uri? = null

    // 记住上次选择的运动模式与目标次数，下次启动自动恢复（白名单校验防脏值）。
    private val uiPrefs by lazy { getSharedPreferences("ai_sport_ui_prefs", MODE_PRIVATE) }
    private val allowedModes = setOf("squat", "push_up", "boxing")
    private val allowedTargets = setOf(5, 10, 20)

    private var uiState by mutableStateOf(SportUiState())

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startLiveWorkoutMode()
        } else {
            uiState = uiState.copy(status = "Camera permission denied")
            Toast.makeText(this, t("permission_camera_denied", "Camera permission is required for live workout"), Toast.LENGTH_LONG).show()
        }
    }

    private val requestAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startHandsFreeCoach()
        else uiState = uiState.copy(status = "Microphone permission is required for AI coach questions")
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
        installSplashScreen()
        super.onCreate(savedInstanceState)
        mnnEngine = MnnEngine(this)
        sportAnalyzer = SportAnalyzer(cacheDir, mnnEngine)
        poseEstimator = NativePoseEstimator(this)
        repCounter = NativeRepCounter(this)
        workoutHistoryStore = WorkoutHistoryStore(this)
        localizer = AppLocalizer(this)
        coachSpeaker = TtsSpeaker(this)
        VoiceRuntimeLog.initialize(this)
        voiceMonitor = HandsFreeVoiceMonitor(
            context = this,
            decoderProvider = { asrDecoder },
            onResult = ::handleHandsFreeQuestion
        )
        uiState = uiState.copy(
            analysisMode = uiPrefs.getString("last_analysis_mode", "squat")?.takeIf { it in allowedModes } ?: "squat",
            targetReps = uiPrefs.getInt("last_target_reps", 10).takeIf { it in allowedTargets } ?: 10,
            workoutHistory = workoutHistoryStore.load(),
            languageCode = localizer.languageCode
        )
        bootstrapModel()
        thread {
            val decoder = SherpaAsrDecoder.createOrFallback(this)
            asrDecoder = decoder
            VoiceRuntimeLog.log("asr_initialized ready=${decoder.isReady()}")
            runOnUiThread {
                uiState = uiState.copy(asrReady = decoder.isReady())
                if (decoder.isReady() && uiState.liveMode) ensureHandsFreePermission()
            }
        }
        setContent {
            SportAppShell(
                state = uiState,
                text = ::t,
                format = { key, values -> tf(key, *values) },
                onGoalChanged = { goal ->
                    uiState = uiState.copy(
                        workoutHistory = workoutHistoryStore.setMonthlyGoal(goal),
                        status = "Monthly goal set to $goal sessions"
                    )
                },
                onTargetChanged = { target -> applyTargetReps(target, tf("workout_goal_set", target)) },
                onModeChanged = { mode -> applyAnalysisMode(mode) },
                onStartWorkout = { ensureCameraPermissionAndStart() },
                onFinishWorkout = { stopLiveWorkoutMode() },
                onVoiceToggle = { toggleCoachListening() },
                bindCamera = { previewView -> bindLiveCamera(previewView) },
                onSharePoster = { sharePosterImage() },
                onGenerateHighlight = { generateMotionHighlight() },
                onSaveHighlight = { saveMotionHighlight() },
                onShareHighlight = { shareMotionHighlight() },
                onLanguageChanged = { code -> changeLanguage(code) },
                onDeveloperChanged = { enabled -> uiState = uiState.copy(developerMode = enabled) },
                developerActions = DeveloperActions(
                    onPickImage = { pickImageLauncher.launch("image/*") },
                    onTakePhoto = { takePicturePreviewLauncher.launch(null) },
                    onPickVideo = { pickVideoLauncher.launch("video/*") },
                    onRecordVideo = { captureVideo() },
                    onStartLive = { ensureCameraPermissionAndStart() },
                    onStopLive = { stopLiveWorkoutMode() },
                    onAnalyze = { analyzeAndGeneratePoster() },
                    onSavePoster = { savePoster() },
                    onExportLabels = { exportAnnotationPackage() },
                    onSharePoster = { sharePosterImage() },
                    onModeChanged = { mode -> applyAnalysisMode(mode, "Switched to $mode mode") },
                    onTargetChanged = { target -> applyTargetReps(target, "Target set to $target reps") },
                    onSelectFrame = { frame -> selectCandidateFrame(frame) }
                )
            )
        }
    }

    private fun t(key: String, fallback: String = key): String = localizer.text(key, fallback)

    private fun tf(key: String, vararg values: Any): String = localizer.format(key, *values)

    private fun changeLanguage(code: String) {
        localizer.setLanguage(code)
        uiState = uiState.copy(languageCode = localizer.languageCode)
    }

    private fun applyAnalysisMode(mode: String, status: String? = null) {
        uiPrefs.edit().putString("last_analysis_mode", mode).apply()
        uiState = uiState.copy(analysisMode = mode, status = status ?: uiState.status)
    }

    private fun applyTargetReps(target: Int, status: String) {
        uiPrefs.edit().putInt("last_target_reps", target).apply()
        uiState = uiState.copy(targetReps = target, status = status)
    }

    override fun onDestroy() {
        stopLiveRecording()
        keepScreenOn(false)
        cameraProvider?.unbindAll()
        liveCameraBound = false
        liveCameraBinding = false
        livePreviewView = null
        cameraExecutor.shutdown()
        mnnEngine.release()
        poseEstimator.release()
        repCounter.release()
        coachSpeaker.release()
        voiceMonitor.stop("activity_destroy")
        asrDecoder.release()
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
        poseEstimator.resetTemporalSmoothing()
        liveWorkoutSession = LiveWorkoutSession(
            poseEstimator = { bitmap, timeMs -> poseEstimator.estimateTemporal(bitmap, timeMs) },
            repCounter = repCounter,
            forcedSportType = uiState.analysisMode
        )
        keepScreenOn(true)
        uiState = uiState.copy(
            liveMode = true,
            liveRunning = false,
            liveCountdown = 5,
            liveRepCount = 0,
            liveConfidence = 0f,
            liveWaveform = emptyList(),
            liveElapsedMs = 0L,
            liveSportType = "unknown",
            liveDebug = "",
            livePrompt = t("live_prompt_start", "Position your body in the frame"),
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
            highlightVideoPath = null,
            highlightCaption = "",
            analysis = null,
            lastSavedUri = null,
            lastExportDir = null,
            sourceLabel = "Live camera",
            selectedFrameKey = null,
            status = "Get ready. Workout starts in 5 seconds"
        )
        liveCameraBound = false
        liveCameraBinding = false
        VoiceRuntimeLog.beginSession()
        VoiceRuntimeLog.log("workout_mode_started asr_ready=${asrDecoder.isReady()}")
        if (asrDecoder.isReady()) ensureHandsFreePermission()
        thread {
            for (value in 5 downTo 1) {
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
        voiceMonitor.stop("workout_finish")
        stopLiveRecording()
        cameraProvider?.unbindAll()
        liveCameraBound = false
        liveCameraBinding = false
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
        // AndroidView.update is called after every Compose state update. Keep the
        // current view before the countdown starts, and never enqueue concurrent
        // CameraX binds for the same PreviewView.
        if (livePreviewView !== previewView) {
            livePreviewView = previewView
            liveCameraBound = false
        }
        if (!uiState.liveMode || !uiState.liveRunning) return
        if (liveCameraBound || liveCameraBinding) return
        liveCameraBinding = true
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                // Ignore callbacks queued for a screen/view that is no longer live.
                if (!uiState.liveMode || !uiState.liveRunning || livePreviewView !== previewView) {
                    return@addListener
                }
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
                // 诊断: 实测 setTargetResolution(640,480) 在本机会被 HAL 解析成
                // 1080x1080 方形裁剪流，送帧只有 2.5fps。去掉指定分辨率，
                // 让 CameraX 随预览自选标准流，看送帧率是否恢复。
                .setImageQueueDepth(2)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analyzer ->
                    analyzer.setAnalyzer(cameraExecutor, RealtimeFrameAnalyzer(onFrame = { bitmap, timestampMs ->
                        val metrics = liveWorkoutSession?.processFrame(bitmap, timestampMs)
                        if (metrics != null) {
                            metrics.coachCue?.let { speakRealtimeCue(it.message) }
                            runOnUiThread {
                                uiState = uiState.copy(
                                    // A live callback may contain a shorter model window
                                    // and briefly report a lower value. Reps are monotonic
                                    // during one session; the final report is recalculated
                                    // from the complete captured sequence after Stop.
                                    // Keep the last valid count when the user
                                    // stands up or picks up the phone after a set.
                                    // Invalid frames must not add new repetitions.
                                    liveRepCount = when {
                                        // 多运动切换瞬间（运动类型翻转）大数字回到新段起点；
                                        // 其余情况一律只增不减，无效帧/尾部窗口回落
                                        // 不允许把展示计数拉回 0（否则数字会从 0 刷回当前值）。
                                        metrics.perSportReps.isNotEmpty() &&
                                            metrics.inferredSportType != uiState.liveSportType -> metrics.repetitionCount
                                        metrics.bodyValid -> maxOf(uiState.liveRepCount, metrics.repetitionCount)
                                        else -> uiState.liveRepCount
                                    },
                                    livePerSportReps = metrics.perSportReps,
                                    liveConfidence = metrics.confidence,
                                    liveWaveform = metrics.waveform,
                                    liveElapsedMs = metrics.elapsedMs,
                                    liveSportType = metrics.inferredSportType,
                                    liveDebug = "gate=${metrics.gateState} | ${metrics.gateReason} | ${metrics.debug}",
                                    livePrompt = metrics.coachCue?.message
                                        ?: livePromptFor(::t, metrics.gateState, metrics.gateReason, metrics.repetitionCount),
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
                                        "Live tracking: ${sportTypeLabel(::t, metrics.inferredSportType)} ${metrics.repetitionCount} reps"
                                    }
                                )
                            }
                        }
                    }))
                }

                provider.unbindAll()
            // A/B 诊断: 实测本机绑定录像流后分析流退化成每 850ms 一帧
            // (1080x1080)。先关录像验证送帧率是否恢复，确认后再定
            // 录像兼容方案，避免一直盲改。
                val useCases: Array<androidx.camera.core.UseCase> = if (LIVE_RECORDING_ENABLED) {
                    arrayOf(preview, analysis, videoCapture)
                } else {
                    arrayOf(preview, analysis)
                }
                try {
                    provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, *useCases)
                } catch (_: Throwable) {
                    provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, *useCases)
                }
                if (LIVE_RECORDING_ENABLED) {
                    startLiveRecording(videoCapture)
                }
                liveCameraBound = true
            } finally {
                liveCameraBinding = false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleCoachListening() {
        if (voiceMonitor.isRunning()) {
            voiceMonitor.stop("user_paused_voice_coach")
            uiState = uiState.copy(voiceListening = false, status = "Hands-free AI coach paused")
            return
        }
        ensureHandsFreePermission()
    }

    private fun ensureHandsFreePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startHandsFreeCoach()
        } else {
            requestAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startHandsFreeCoach() {
        if (!asrDecoder.isReady()) {
            uiState = uiState.copy(status = "Offline speech model is still loading")
            return
        }
        coachSpeaker.stop()
        voiceMonitor.start()
        uiState = uiState.copy(
            voiceListening = voiceMonitor.isRunning(),
            coachQuestion = "",
            status = "Hands-free coach ready. Say 教练 followed by your question"
        )
    }

    private fun handleHandsFreeQuestion(recognized: String) {
        Log.i("VoiceCoachCommand", "recognized=$recognized")
        VoiceRuntimeLog.log("command_recognized raw=$recognized")
        // 全局唯一唤醒词：与界面提示、讲稿、演示视频保持同一口令。
        val wakeWord = "教练"
        if (!recognized.contains(wakeWord)) {
            Log.i("VoiceCoachCommand", "ignored_without_wake_word")
            VoiceRuntimeLog.log("command_ignored reason=no_wake_word")
            return
        }
        voiceMonitor.stop("wake_word_detected")
        uiState = uiState.copy(voiceListening = false, status = "AI coach heard: $recognized")
        val question = recognized.replace(wakeWord, "")
            .trim(' ', '，', ',', '。', '？', '?')
            .ifBlank { "我刚才的动作怎么样" }
        dispatchVoiceCoachCommand(question)
    }

    private fun dispatchVoiceCoachCommand(question: String) {
        val command = question
            .lowercase()
            .replace(" ", "")
            .replace("，", "")
            .replace("。", "")
            .replace("？", "")
            .replace("?", "")
        Log.i("VoiceCoachCommand", "dispatch=$command")
        VoiceRuntimeLog.log("command_dispatch normalized=$command")
        when {
            command.contains("结束") || command.contains("停止运动") || command.contains("停止训练") -> {
                VoiceRuntimeLog.log("command_matched action=finish_workout")
                val answer = "好的，本次训练结束，正在为你生成运动战报。"
                uiState = uiState.copy(coachQuestion = question, coachAnswer = answer, status = answer)
                coachSpeaker.speak(answer)
                stopLiveWorkoutMode()
            }
            command.contains("多少个") || command.contains("几个") || command.contains("多少次") || command.contains("几次") || command.contains("当前次数") -> {
                VoiceRuntimeLog.log("command_matched action=query_reps reps=${uiState.liveRepCount}")
                speakLocalCoachAnswer(question, "你现在已经完成 ${uiState.liveRepCount} 次，继续保持。")
            }
            command.contains("卡路里") || command.contains("热量") || command.contains("消耗") -> {
                speakLocalCoachAnswer(
                    question,
                    "本次训练预计消耗 ${WorkoutInsights.formatCalories(uiState.liveCalories)}。"
                )
            }
            command.contains("多久") || command.contains("训练时间") || command.contains("运动时间") -> {
                speakLocalCoachAnswer(
                    question,
                    "本次训练已经进行了 ${WorkoutInsights.formatDuration(uiState.liveElapsedMs)}。"
                )
            }
            command.contains("关闭语音") || command.contains("停止语音") -> {
                val answer = "语音教练已暂停，你可以点击按钮重新开启。"
                uiState = uiState.copy(
                    voiceListening = false,
                    coachQuestion = question,
                    coachAnswer = answer,
                    status = answer
                )
                coachSpeaker.speak(answer)
            }
            else -> {
                val switchTarget = parseSwitchSportTarget(command)
                when {
                    switchTarget != null -> switchLiveSport(switchTarget, question)
                    // ASR 把运动名听错（实测“俯卧撑”→“服务”）时，命令含切换意图词但
                    // 匹配不到运动，直接短提示重说，避免掉进问答慢路径白等。
                    command.contains("切换") || command.contains("换个") -> {
                        VoiceRuntimeLog.log("command_switch_unclear normalized=$command")
                        speakLocalCoachAnswer(question, "没听清要切换什么运动，请说切换深蹲、俯卧撑或拳击。")
                    }
                    else -> askRealtimeCoach(question)
                }
            }
        }
    }

    // 语音切换多运动：“教练，切换深蹲”。必须同时含运动词与切换意图词，
    // 且排除问句（“深蹲怎么做”仍走问答），避免误抢实时教练问答。
    private fun parseSwitchSportTarget(command: String): String? {
        val sport = when {
            command.contains("深蹲") -> "squat"
            command.contains("俯卧撑") -> "push_up"
            command.contains("拳击") || command.contains("打拳") -> "boxing"
            else -> return null
        }
        val hasIntent = listOf("切换", "换", "改", "做", "来", "练").any { command.contains(it) }
        val isQuestion = command.contains("怎么") || command.contains("吗")
        return if (hasIntent && !isQuestion) sport else null
    }

    private fun switchLiveSport(target: String, question: String) {
        val session = liveWorkoutSession
        val label = sportTypeLabel(::t, target)
        if (!uiState.liveRunning || session == null) {
            speakLocalCoachAnswer(question, "当前不在训练中，先开始训练，再语音切换运动。")
            return
        }
        if (!session.switchSport(target)) {
            speakLocalCoachAnswer(question, "已经在${label}模式了，继续加油。")
            return
        }
        applyAnalysisMode(target)
        val answer = "好的，切换到${label}，继续加油。"
        uiState = uiState.copy(coachQuestion = question, coachAnswer = answer, status = answer)
        coachSpeaker.speak(answer) {
            if (uiState.liveMode && uiState.liveRunning) runOnUiThread { startHandsFreeCoach() }
        }
    }

    private fun speakLocalCoachAnswer(question: String, answer: String) {
        uiState = uiState.copy(coachQuestion = question, coachAnswer = answer, status = answer)
        coachSpeaker.speak(answer) {
            if (uiState.liveMode && uiState.liveRunning) runOnUiThread { startHandsFreeCoach() }
        }
    }

    private fun speakRealtimeCue(message: String) {
        // 相机分析线程回调，TTS/拾音状态统一在主线程操作。
        runOnUiThread {
            if (voiceMonitor.isCapturingSpeech()) {
                VoiceRuntimeLog.log("realtime_tts_skipped reason=user_speaking message=$message")
                return@runOnUiThread
            }
            // 低优先级姿态提示不得打断正在播报的问答回答：否则 QUEUE_FLUSH
            // 会截断用户刚问到的内容，且旧播报的回调还会连环杀掉新播报。
            if (coachSpeaker.isSpeaking()) {
                VoiceRuntimeLog.log("realtime_tts_skipped reason=tts_busy message=$message")
                return@runOnUiThread
            }
            val shouldResume = voiceMonitor.isRunning()
            if (shouldResume) voiceMonitor.stop("realtime_tts")
            coachSpeaker.speak(message) {
                if (shouldResume && uiState.liveMode && uiState.liveRunning) {
                    startHandsFreeCoach()
                }
            }
        }
    }

    private fun askRealtimeCoach(question: String) {
        val frames = liveWorkoutSession?.recentFrames().orEmpty()
        VoiceRuntimeLog.log("qwen_question question=$question recent_frames=${frames.size}")
        val review = MultiFrameReviewComposer.create(frames)
        if (review == null) {
            val answer = "我还没有看到完整动作，请保持身体入镜后再做一次。"
            uiState = uiState.copy(coachQuestion = question, coachAnswer = answer, status = answer)
            coachSpeaker.speak(answer) {
                if (uiState.liveMode && uiState.liveRunning) runOnUiThread { startHandsFreeCoach() }
            }
            return
        }
        // 实时训练中 uiState.motionSummary 恒为 null，必须用会话当前段的摘要，
        // 否则语音切换运动后问答 prompt 仍缺失/停留在旧运动上下文。
        val summary = liveWorkoutSession?.currentSummary() ?: uiState.motionSummary
        VoiceRuntimeLog.log(
            "qwen_context sport=${summary?.inferredSportType} reps=${summary?.repetitionCount} stage=${summary?.stageHint}"
        )
        uiState = uiState.copy(coachQuestion = question, coachAnswer = "", status = "AI coach is reviewing your last movement")
        thread {
            val modelAnswer = sportAnalyzer.answerCoachQuestion(review, question, summary)
            // 大模型退化重试仍失败时，按运动类型走规则兜底，保证演示时永远有
            // 有意义的中文指导可播报，不再出现“暂时无法分析”。
            val answer = modelAnswer ?: ruleBasedFallbackAdvice(summary)
            if (modelAnswer == null) {
                VoiceRuntimeLog.log("qwen_answer_fallback rule_based sport=${summary?.inferredSportType}")
            }
            VoiceRuntimeLog.log("qwen_answer length=${answer.length} text=$answer")
            runOnUiThread {
                uiState = uiState.copy(coachAnswer = answer, status = answer)
                coachSpeaker.speak(answer) {
                    if (uiState.liveMode && uiState.liveRunning) runOnUiThread { startHandsFreeCoach() }
                }
            }
        }
    }

    /**
     * 大模型问答失败（退化重试耗尽）后的最终兜底：按运动类型给规则化建议。
     * 深蹲额外检查最近帧是否弓背（髋屈角 <70°，与 RealtimeCoach 安全规则同阈值）。
     */
    private fun ruleBasedFallbackAdvice(summary: VideoMotionSummary?): String {
        return when (summary?.inferredSportType) {
            "push_up" -> "注意手臂夹紧身体两侧，肩、髋、脚踝保持一条直线，下放到位再推起。"
            "squat" -> {
                val backRounded = liveWorkoutSession?.recentSamples()?.any {
                    it.score >= 0.35f && it.hipFlexAngle.isFinite() && it.hipFlexAngle < 70f
                } == true
                if (backRounded) {
                    "刚才有弓背的情况，请挺胸直背、收紧核心，避免腰椎受伤。"
                } else {
                    "保持背部挺直、挺胸抬头，膝盖对准脚尖方向，蹲到大腿与地面平行。"
                }
            }
            "boxing" -> "出拳时手臂充分伸直，快速收拳护住面部，保持节奏和核心收紧。"
            else -> "暂时无法完成分析，请保持全身入镜后再试一次。"
        }
    }

    private fun finalizeLiveWorkout(snapshot: LiveWorkoutSnapshot) {
        val candidatePreviews = buildSampledDiagnosticFrames(snapshot.candidateFrames, snapshot.sourceLabel)
        val qwenReviewBitmap = MultiFrameReviewComposer.create(snapshot.candidateFrames)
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
        // 多运动：历史按运动每个各写一条；单运动会话账本恰一条，与旧版等价。
        val perSport = snapshot.perSportReps.filterValues { it > 0 }
        var history = workoutHistoryStore.load()
        for ((sport, reps) in perSport) {
            history = workoutHistoryStore.add(
                WorkoutRecord(
                    timestampMs = System.currentTimeMillis(),
                    sportType = sport,
                    repetitions = reps,
                    durationMs = workoutMetrics.durationMs,
                    calories = workoutMetrics.calories
                )
            )
        }
        uiState = uiState.copy(
            liveMode = false,
            liveRunning = false,
            selectedBitmap = selectedBitmap,
            diagnosticBitmap = diagnosticBitmap,
            qwenReviewBitmap = qwenReviewBitmap,
            coachEvents = snapshot.coachEvents,
            perSportReps = snapshot.perSportReps,
            sampledDiagnosticFrames = candidatePreviews,
            sampledPoseFrames = snapshot.sampledPoseFrames,
            frameSamples = snapshot.frameSamples,
            timelineBitmap = WorkoutTimelineRenderer.render(snapshot.motionSummary),
            poseEstimate = selectedPoseEstimate,
            motionSummary = snapshot.motionSummary,
            posterBitmap = null,
            highlightVideoPath = null,
            highlightCaption = "",
            analysis = null,
            perSportAnalyses = emptyList(),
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
                    runtimeLog = snapshot.runtimeLog +
                        "\n--- voice coach runtime ---\n" + VoiceRuntimeLog.sessionText()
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
            highlightVideoPath = null,
            highlightCaption = "",
            analysis = null,
            perSportAnalyses = emptyList(),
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
            highlightVideoPath = null,
            highlightCaption = "",
            analysis = null,
            perSportAnalyses = emptyList(),
            lastSavedUri = null,
            lastExportDir = null,
            sourceLabel = sourceLabel,
            selectedFrameKey = null,
            status = "Parsing video: ${analysisModeLabel(::t, uiState.analysisMode)}"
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
                    val galleryBaseLabel = "$sourceLabel ? ${sportTypeLabel(::t, result.motionSummary.inferredSportType)} ? ${result.motionSummary.repetitionCount} reps"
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
                        status = "Video analysis done: ${sportTypeLabel(::t, result.motionSummary.inferredSportType)} ${result.motionSummary.repetitionCount} reps"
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
        val analysisInput = uiState.qwenReviewBitmap ?: uiState.diagnosticBitmap ?: originalInput
        val poseEstimate = uiState.poseEstimate
        val motionSummary = uiState.motionSummary
        val sourceLabel = uiState.sourceLabel
        // 多运动会话：每个有计数的运动各做一张分析卡，主线程先捕获帧与账本。
        val perSport = uiState.perSportReps.filterValues { it > 0 }
        val sampledFrames = uiState.sampledPoseFrames
        uiState = uiState.copy(loading = true, status = "AI is generating report and poster")
        thread {
            val analysis = sportAnalyzer.analyze(analysisInput, poseEstimate, motionSummary, uiState.coachEvents)
            val poster = analysis?.let {
                PosterComposer.createPoster(
                    source = originalInput,
                    analysis = it,
                    poseEstimate = null,
                    sourceLabel = sourceLabel,
                    perSportReps = perSport
                )
            }
            val perSportAnalyses = if (perSport.size > 1) {
                buildPerSportAnalyses(perSport, sampledFrames)
            } else {
                emptyList()
            }
            runOnUiThread {
                uiState = uiState.copy(
                    loading = false,
                    analysis = analysis,
                    posterBitmap = poster,
                    perSportAnalyses = perSportAnalyses,
                    status = if (analysis != null && poster != null) {
                        "AI report generated"
                    } else {
                        "Analysis done, poster generation failed"
                    }
                )
            }
        }
    }

    /** 多运动战报：每个运动选自己的高光帧，各跑一次端侧 VL 分析。 */
    private fun buildPerSportAnalyses(
        perSport: Map<String, Int>,
        sampledFrames: List<SampledPoseFrame>
    ): List<SportAnalysis> {
        if (sampledFrames.size < 3) return emptyList()
        return perSport.mapNotNull { (sport, reps) ->
            val frame = pickHighlightFrameFor(sport, sampledFrames) ?: return@mapNotNull null
            val segmentSummary = VideoMotionSummary(
                inferredSportType = sport,
                repetitionCount = reps,
                confidence = frame.poseEstimate.score
            )
            sportAnalyzer.analyze(frame.bitmap, frame.poseEstimate, segmentSummary)
        }
    }

    /** 按运动类型从全序列选高光帧：深度/出拳幅度主导，检测分决胜。 */
    private fun pickHighlightFrameFor(sport: String, frames: List<SampledPoseFrame>): SampledPoseFrame? {
        // 先过滤出“真的是在做该运动”的帧，避免只拍到腿/站姿的帧入选；
        // 全部被过滤时退回全集保底。
        val candidates = when (sport) {
            "push_up" -> frames.filter { frame ->
                val sample = ExerciseAnalyzer.buildFrameSample(frame.timeMs, frame.poseEstimate)
                sample.pushupAngle.isFinite() && sample.pushupAngle <= 130f &&
                    sample.torsoHorizontal >= 0.5f &&
                    keypointChainVisible(frame.poseEstimate, 5, 6) &&
                    keypointChainVisible(frame.poseEstimate, 9, 10) &&
                    keypointChainVisible(frame.poseEstimate, 11, 12)
            }.ifEmpty { frames }
            "squat" -> frames.filter { frame ->
                val sample = ExerciseAnalyzer.buildFrameSample(frame.timeMs, frame.poseEstimate)
                sample.squatAngle.isFinite() && sample.squatAngle <= 135f && sample.score >= 0.30f
            }.ifEmpty { frames }
            else -> frames
        }
        return candidates.maxByOrNull { frame ->
            val sample = ExerciseAnalyzer.buildFrameSample(frame.timeMs, frame.poseEstimate)
            when (sport) {
                "squat" -> {
                    val angle = sample.squatAngle
                    val depth = ((180f - if (angle.isFinite()) angle else 180f) / 100f).coerceIn(0f, 1f)
                    depth * 1_000f + sample.score * 250f
                }
                "push_up" -> {
                    val angle = sample.pushupAngle
                    val depth = ((180f - if (angle.isFinite()) angle else 180f) / 110f).coerceIn(0f, 1f)
                    depth * 1_000f + sample.score * 250f
                }
                "boxing" -> BoxingCounter.bestShotPriority(frame.poseEstimate)
                else -> sample.score
            }
        }
    }

    /** 指定关键点组里至少一个高置信可见（用于排除只拍到局部的帧）。 */
    private fun keypointChainVisible(estimate: PoseEstimate, vararg indices: Int): Boolean =
        indices.any { index ->
            estimate.keypoints.getOrNull(index)?.confidence?.let { it >= 0.30f } == true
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
            highlightVideoPath = null,
            highlightCaption = "",
            analysis = null,
            perSportAnalyses = emptyList(),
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

    private fun generateMotionHighlight() {
        val summary = uiState.motionSummary
        val frames = uiState.sampledPoseFrames
        val bestFrame = uiState.selectedBitmap
        if (summary == null || summary.repetitionCount <= 0 || frames.size < 3 || bestFrame == null) {
            val message = t("highlight_need_workout", "Complete a counted workout with your body in frame first")
            uiState = uiState.copy(status = message)
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        // 多运动账本上屏：视频内展示总次数 + 逐运动次数。
        val perSport = uiState.perSportReps.filterValues { it > 0 }
        uiState = uiState.copy(loading = true, status = t("highlight_creating", "Creating on-device AI motion highlight"))
        thread {
            val video = try {
                MotionHighlightComposer.create(this, frames, summary, perSport)
            } catch (t: Throwable) {
                Log.e("MotionHighlight", "generation failed", t)
                null
            }
            val caption = try {
                video?.let {
                    sportAnalyzer.generateHighlightCaption(bestFrame, summary, localizer.languageCode)
                        ?: defaultHighlightCaption(summary)
                }.orEmpty()
            } catch (t: Throwable) {
                Log.w("MotionHighlight", "caption generation failed", t)
                defaultHighlightCaption(summary)
            }
            runOnUiThread {
                uiState = uiState.copy(
                    loading = false,
                    highlightVideoPath = video?.absolutePath,
                    highlightCaption = caption,
                    status = if (video != null) t("highlight_ready", "AI motion highlight ready")
                        else t("highlight_create_failed", "Failed to create motion highlight")
                )
                if (video == null) {
                    Toast.makeText(this, t("highlight_create_failed", "Failed to create motion highlight"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun saveMotionHighlight() {
        val path = uiState.highlightVideoPath
        if (path == null) {
            val message = t("highlight_generate_first", "Generate the motion highlight first")
            uiState = uiState.copy(status = message)
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            return
        }
        val file = File(path)
        if (!file.exists() || file.length() <= 0L) {
            val message = t("highlight_file_missing", "Highlight video file missing, regenerate it")
            uiState = uiState.copy(status = message)
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = MotionHighlightComposer.saveToGallery(this, file)
        uiState = uiState.copy(
            lastSavedUri = uri?.toString() ?: uiState.lastSavedUri,
            status = if (uri != null) t("highlight_saved", "Motion highlight saved to Movies/AiSport")
                else t("highlight_save_failed", "Failed to save motion highlight")
        )
        Toast.makeText(
            this,
            if (uri != null) t("highlight_saved", "Saved to gallery: Movies/AiSport")
                else t("highlight_save_failed", "Failed to save motion highlight"),
            Toast.LENGTH_LONG
        ).show()
    }

    private fun shareMotionHighlight() {
        val file = uiState.highlightVideoPath?.let(::File) ?: return
        try {
            val uri = MotionHighlightComposer.createShareUri(this, file)
                ?: error("Highlight video URI is unavailable")
            val caption = uiState.highlightCaption.ifBlank { defaultHighlightCaption(uiState.motionSummary) }
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                ClipData.newPlainText("ai_sport_highlight_caption", caption)
            )
            // Use the same public ACTION_SEND route as the proven poster share.
            // ShareToTimeLineUI is a private WeChat activity: on MIUI its
            // secondary upload page drops URI access and reports a resource error.
            val weChatIntent = Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(contentResolver, "ai_sport_motion_highlight", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                setPackage("com.tencent.mm")
            }
            grantShareUriPermission(uri, weChatIntent)
            try {
                startActivity(weChatIntent)
                uiState = uiState.copy(status = t("highlight_share_wechat", "WeChat opened. Caption copied for Moments."))
            } catch (_: Throwable) {
                val genericShare = Intent(Intent.ACTION_SEND).apply {
                    type = "video/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, caption)
                    clipData = ClipData.newUri(contentResolver, "ai_sport_motion_highlight", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                grantShareUriPermission(uri, genericShare)
                try {
                    startActivity(Intent.createChooser(genericShare, t("highlight_share", "Share highlight")))
                    uiState = uiState.copy(status = t("highlight_share_system", "System share opened. Caption copied for Moments."))
                } catch (_: Throwable) {
                    error("No available video share target")
                }
            }
        } catch (e: Throwable) {
            Log.e("MotionHighlight", "share failed path=${file.absolutePath} bytes=${file.length()}", e)
            uiState = uiState.copy(status = "${t("highlight_share_failed", "Motion highlight share failed")}: ${e.message ?: "unknown error"}")
            Toast.makeText(this, t("highlight_share_failed", "Motion highlight share failed"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun defaultHighlightCaption(summary: VideoMotionSummary?): String {
        val sport = sportTypeLabel(::t, summary?.inferredSportType.orEmpty())
        val reps = summary?.repetitionCount ?: 0
        return tf("highlight_caption_default", sport, reps)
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
