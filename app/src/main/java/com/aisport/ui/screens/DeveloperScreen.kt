package com.aisport.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.CopyProvider
import com.aisport.ui.DiagnosticFramePreview
import com.aisport.ui.SportUiState
import com.aisport.ui.components.ModeChip
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.SecondaryActionButton
import com.aisport.ui.sportTypeLabel
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes
import com.aisport.vision.SportAnalysis
import com.aisport.workout.WorkoutInsights
import kotlin.concurrent.thread

/** All developer-tool intents, wired by MainActivity. */
class DeveloperActions(
    val onPickImage: () -> Unit,
    val onTakePhoto: () -> Unit,
    val onPickVideo: () -> Unit,
    val onRecordVideo: () -> Unit,
    val onStartLive: () -> Unit,
    val onStopLive: () -> Unit,
    val onAnalyze: () -> Unit,
    val onSavePoster: () -> Unit,
    val onExportLabels: () -> Unit,
    val onSharePoster: () -> Unit,
    val onModeChanged: (String) -> Unit,
    val onTargetChanged: (Int) -> Unit,
    val onSelectFrame: (DiagnosticFramePreview) -> Unit
)

@Composable
fun DeveloperSection(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    actions: DeveloperActions
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProductImportCard(state, text, actions)
        DeveloperControlsCard(state, text, format, actions)
        Sme2EvidenceCard(text)
        PreviewCard(text("dev_preview_source", "Source frame"), state.selectedBitmap, text)
        PreviewCard(text("dev_preview_pose", "Pose overlay"), state.diagnosticBitmap, text)
        SampledFrameGallery(state.sampledDiagnosticFrames, state.selectedFrameKey, text) { frame ->
            actions.onSelectFrame(frame)
        }
        AnalysisCard(state.analysis, state.lastSavedUri, text)
    }
}

@Composable
private fun ProductImportCard(state: SportUiState, text: CopyProvider, actions: DeveloperActions) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text("dev_tools_title", "Analyze a workout"), color = SportColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                text("dev_tools_body", "Import a workout image or video. AI will create a private on-device report."),
                color = SportColors.InkSecondary,
                lineHeight = 20.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(text("dev_choose_video", "Choose video"), true, Modifier.weight(1f)) { actions.onPickVideo() }
                SecondaryActionButton(text("dev_choose_image", "Choose image"), true, Modifier.weight(1f)) { actions.onPickImage() }
            }
            if (state.selectedBitmap != null) {
                PrimaryActionButton(
                    label = text("dev_generate", "Generate AI report"),
                    enabled = state.modelReady && !state.loading,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { actions.onAnalyze() }
                )
            }
            Text(
                text("privacy", "Privacy: analysis happens on this phone. Your video is not uploaded."),
                color = SportColors.BrandDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun DeveloperControlsCard(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    actions: DeveloperActions
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(text("dev_controls", "Controls"), fontWeight = FontWeight.ExtraBold, color = SportColors.Ink, fontSize = 21.sp)
            Text(
                text(
                    "dev_controls_body",
                    "Live mode is for realtime demo impact. Photo and video modes are for analysis, annotation export and poster generation."
                ),
                color = SportColors.InkSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            DevGroupLabel(text("dev_mode", "Analysis Mode"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ModeChip(text("sport_squat", "Squat"), state.analysisMode == "squat", Modifier.weight(1f)) { actions.onModeChanged("squat") }
                ModeChip(text("sport_pushup", "Push-up"), state.analysisMode == "push_up", Modifier.weight(1f)) { actions.onModeChanged("push_up") }
            }

            DevGroupLabel(text("dev_target", "Workout Target"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(5, 10, 20).forEach { target ->
                    ModeChip(format("workout_reps", arrayOf(target)), state.targetReps == target, Modifier.weight(1f)) {
                        actions.onTargetChanged(target)
                    }
                }
            }

            DevGroupLabel(text("dev_live", "Live Workout"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(
                    label = format("dev_start_live", arrayOf(state.targetReps)),
                    enabled = state.modelReady && !state.liveRunning,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onStartLive() }
                )
                SecondaryActionButton(
                    label = text("dev_stop", "Stop"),
                    enabled = state.liveRunning,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onStopLive() }
                )
            }

            DevGroupLabel(text("dev_input", "Input"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(text("dev_take_photo", "Take Photo"), true, Modifier.weight(1f)) { actions.onTakePhoto() }
                SecondaryActionButton(text("dev_record_video", "Record Video"), true, Modifier.weight(1f)) { actions.onRecordVideo() }
            }

            DevGroupLabel(text("dev_output", "Output"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                PrimaryActionButton(
                    label = text("dev_save_poster", "Save Poster"),
                    enabled = state.posterBitmap != null && !state.loading,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onSavePoster() }
                )
                SecondaryActionButton(
                    label = text("dev_export_labels", "Export Labels"),
                    enabled = state.sampledPoseFrames.isNotEmpty() && !state.loading,
                    modifier = Modifier.weight(1f),
                    onClick = { actions.onExportLabels() }
                )
            }
            SecondaryActionButton(
                label = text("dev_share_poster", "Share Poster"),
                enabled = state.posterBitmap != null && !state.loading,
                modifier = Modifier.fillMaxWidth(),
                onClick = { actions.onSharePoster() }
            )
        }
    }
}

@Composable
private fun DevGroupLabel(label: String) {
    Text(label, fontWeight = FontWeight.Bold, color = SportColors.Ink, fontSize = 13.sp)
}

/**
 * SME2 加速实证日志卡片：现场演示用。
 * 只读拉取本进程 logcat 中 AI_SPORT_JNI 的性能埋点（PERF_INIT / PERF ok=...），
 * 展示模型加载耗时与 prefill/decode 实测吞吐，证明内嵌 libMNN 为 SME2-ON 优胜构建。
 * 纯只读操作，不触碰推理/训练任何主流程。
 */
@Composable
private fun Sme2EvidenceCard(text: CopyProvider) {
    var evidence by remember { mutableStateOf("") }
    var fetched by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text("dev_sme2_title", "SME2 指令集加速 · 真机实证日志"),
                fontWeight = FontWeight.ExtraBold,
                color = SportColors.Ink,
                fontSize = 21.sp
            )
            Text(
                text(
                    "dev_sme2_body",
                    "内嵌 libMNN 为 SME2 开启的优胜构建。下方为本进程实时推理埋点：模型加载耗时、首 token 延迟与 prefill/decode 吞吐（tok/s），现场可验证 SME2 优化真实生效。"
                ),
                color = SportColors.InkSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            SecondaryActionButton(
                label = text("dev_sme2_refresh", "刷新实证日志"),
                enabled = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    // logcat 读取放后台线程，避免阻塞 UI；Compose state 支持跨线程写入。
                    thread {
                        evidence = readSme2EvidenceLines()
                        fetched = true
                    }
                }
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0F1720))
                    .padding(12.dp)
            ) {
                val scrollState = rememberScrollState()
                when {
                    !fetched -> Text(
                        text("dev_sme2_empty", "点击“刷新实证日志”拉取本进程推理性能埋点；如暂无记录，先做一次 AI 分析或教练问答再刷新。"),
                        color = Color(0xFF8FA3B8),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    evidence.isEmpty() -> Text(
                        text("dev_sme2_nodata", "暂无推理日志：先做一次 AI 分析或教练问答，再点刷新。"),
                        color = Color(0xFF8FA3B8),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    else -> Column(
                        modifier = Modifier.verticalScroll(scrollState)
                    ) {
                        Text(
                            evidence,
                            color = Color(0xFF7CE38B),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

/** 拉取本进程 AI_SPORT_JNI 性能埋点行（Android 允许读取自身进程 logcat，无需额外权限）。 */
private fun readSme2EvidenceLines(): String {
    return try {
        val process = Runtime.getRuntime().exec(
            arrayOf(
                "logcat", "-d", "-v", "time",
                "--pid=${android.os.Process.myPid()}",
                "-s", "AI_SPORT_JNI"
            )
        )
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        // PERF 单行过长会被 logcat 拆行，prefill_ms= 那半行也要保留。
        val lines = output.lines().filter {
            it.contains("PERF_INIT") || it.contains("PERF ok=") ||
                it.contains("prefill_ms=") || it.contains("degenerate")
        }
        lines.takeLast(60).joinToString("\n")
    } catch (t: Throwable) {
        ""
    }
}

@Composable
private fun PreviewCard(title: String, bitmap: Bitmap?, text: CopyProvider) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = SportColors.Ink)
            if (bitmap == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SportColors.SurfaceAlt)
                        .padding(18.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    Text(text("dev_preview_empty", "No image available yet."), color = SportColors.InkMuted, fontSize = 12.sp)
                }
            } else {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SportColors.SurfaceAlt),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

@Composable
private fun SampledFrameGallery(
    frames: List<DiagnosticFramePreview>,
    selectedFrameKey: String?,
    text: CopyProvider,
    onSelect: (DiagnosticFramePreview) -> Unit
) {
    if (frames.isEmpty()) return
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text("dev_frames", "Candidate Frames"), fontWeight = FontWeight.Bold, color = SportColors.Ink)
            Text(
                text("dev_frames_body", "Tap a frame to switch the main shot and regenerate the report."),
                color = SportColors.InkSecondary,
                fontSize = 12.sp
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
                            .width(250.dp)
                            .clickable { onSelect(frame) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) SportColors.BrandSoft else SportColors.SurfaceAlt
                        )
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Image(
                                bitmap = frame.bitmap.asImageBitmap(),
                                contentDescription = "sample_${frame.timeMs}",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White),
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                "${if (selected) "• " else ""}${frame.timeMs}ms · score=${"%.2f".format(frame.score)}",
                                color = if (selected) SportColors.BrandDark else SportColors.InkSecondary,
                                fontSize = 12.sp,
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
private fun AnalysisCard(analysis: SportAnalysis?, savedUri: String?, text: CopyProvider) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(text("dev_result", "Structured Result"), fontWeight = FontWeight.Bold, color = SportColors.Ink)
            if (analysis == null) {
                Text(
                    text("dev_result_empty", "The generated summary, advice and raw JSON will appear here."),
                    color = SportColors.InkSecondary,
                    fontSize = 13.sp
                )
            } else {
                DevResultLine("Title", analysis.summaryTitle.ifBlank { "Workout Report" })
                DevResultLine("Sport", sportTypeLabel(text, analysis.sportType))
                DevResultLine("Reps", analysis.repetitionCount.toString())
                DevResultLine("Stage", analysis.stage.ifBlank { "-" })
                DevResultLine("Pose", analysis.poseQuality)
                DevResultLine("Calories", WorkoutInsights.formatCalories(analysis.calories))
                DevResultLine("Duration", WorkoutInsights.formatDuration(analysis.durationMs))
                DevResultLine("Advice", analysis.postureAdvice.ifBlank { analysis.riskTip.ifBlank { "-" } })
                if (savedUri != null) {
                    Text("Gallery URI: $savedUri", color = SportColors.BrandDark, fontSize = 12.sp)
                }
                Text("Raw JSON: ${analysis.rawJson}", color = SportColors.InkMuted, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun DevResultLine(label: String, value: String) {
    Text("$label: $value", color = SportColors.InkSecondary, fontSize = 13.sp)
}
