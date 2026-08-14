package com.aisport.ui.screens

import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aisport.camera.LiveWorkoutChart
import com.aisport.camera.PoseOverlayView
import com.aisport.ui.CopyProvider
import com.aisport.ui.SportUiState
import com.aisport.ui.components.CountUpNumber
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.liveStatusColor
import com.aisport.ui.liveStatusLabel
import com.aisport.ui.movementQuality
import com.aisport.ui.sportTypeLabel
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes
import com.aisport.workout.WorkoutInsights

@Composable
fun LiveWorkoutScreen(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    bindCamera: (PreviewView) -> Unit,
    onVoiceToggle: () -> Unit,
    onFinish: () -> Unit
) {
    val quality = movementQuality(
        text = text,
        confidence = state.liveConfidence,
        poseQuality = state.poseEstimate?.qualityHint,
        averageRepSeconds = state.liveAverageRepSeconds,
        repetitions = state.liveRepCount
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CameraStage(state, text, format, bindCamera, Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth().height(132.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SkeletonPreviewCard(state, text, Modifier.weight(1.05f))
            MotionCurveCard(state, text, Modifier.weight(1f))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Box(modifier = Modifier.size(7.dp).background(quality.color, CircleShape))
            Text(
                "${quality.coaching} ${text("live_privacy", "Analysis stays on this phone; your video is never uploaded.")}",
                color = SportColors.InkSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        if (state.coachAnswer.isNotBlank()) {
            Text("AI Coach: ${state.coachAnswer}", color = SportColors.BrandDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onVoiceToggle,
                enabled = state.asrReady && state.liveRunning,
                modifier = Modifier.weight(0.85f),
                colors = ButtonDefaults.buttonColors(containerColor = if (state.voiceListening) SportColors.Amber else SportColors.BrandDark)
            ) {
                Text(if (state.voiceListening) "语音教练 已开启" else "开启语音教练", maxLines = 1)
            }
            PrimaryActionButton(
                label = if (state.liveCountdown > 0) text("live_cancel", "Cancel") else text("live_finish", "Finish Workout"),
                enabled = true,
                modifier = Modifier.weight(1.15f),
                onClick = onFinish
            )
        }
    }
}

@Composable
private fun CameraStage(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    bindCamera: (PreviewView) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(SportShapes.Hero)).background(Color(0xFF0B1220))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                PreviewView(context).also { previewView ->
                    previewView.scaleType = PreviewView.ScaleType.FILL_CENTER
                    bindCamera(previewView)
                }
            },
            update = { previewView -> bindCamera(previewView) }
        )
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context -> PoseOverlayView(context) },
            update = { overlayView ->
                overlayView.setPose(
                    state.poseEstimate,
                    state.liveSourceWidth,
                    state.liveSourceHeight,
                    mirrorX = true,
                    // RealtimeFrameAnalyzer already rotates sensor frames into
                    // portrait coordinates before pose inference.
                    rotateCcw90 = false
                )
            }
        )

        // Top HUD: rep counter on the left, session status on the right.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            RepCounterHud(state, text)
            SessionStatusHud(state, text, format)
        }

        if (state.liveCountdown > 0) {
            CountdownOverlay(state.liveCountdown, state.targetReps, text, format, Modifier.align(Alignment.Center))
        }

        // Bottom guidance bar keeps the body centered in frame.
        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            colors = CardDefaults.cardColors(containerColor = SportColors.HudDark),
            shape = RoundedCornerShape(SportShapes.Chip)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(modifier = Modifier.size(8.dp).background(SportColors.BrandGlow, CircleShape))
                Text(
                    state.livePrompt,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun RepCounterHud(state: SportUiState, text: CopyProvider) {
    Card(
        modifier = Modifier.width(112.dp),
        colors = CardDefaults.cardColors(containerColor = SportColors.HudDarkSoft),
        shape = RoundedCornerShape(SportShapes.Sheet)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text("live_reps_label", "REPS"), color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            CountUpNumber(state.liveRepCount, color = Color.White, fontSize = 40.sp)
            Text(
                sportTypeLabel(text, state.liveSportType),
                color = SportColors.Amber,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                maxLines = 1
            )
            if (state.livePerSportReps.size > 1) {
                Text(
                    state.livePerSportReps.entries.joinToString(" · ") { (sport, reps) ->
                        "${sportTypeLabel(text, sport)} $reps"
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            if (state.liveSportType == "boxing") {
                Text(
                    "L ${state.liveLeftPunches} / R ${state.liveRightPunches}",
                    color = SportColors.BrandGlow,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun SessionStatusHud(state: SportUiState, text: CopyProvider, format: (String, Array<out Any>) -> String) {
    val statusColor = liveStatusColor(text, state)
    val quality = movementQuality(
        text = text,
        confidence = state.liveConfidence,
        poseQuality = state.poseEstimate?.qualityHint,
        averageRepSeconds = state.liveAverageRepSeconds,
        repetitions = state.liveRepCount
    )
    Card(
        modifier = Modifier.width(150.dp),
        colors = CardDefaults.cardColors(containerColor = SportColors.HudLight),
        shape = RoundedCornerShape(SportShapes.Sheet)
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(modifier = Modifier.size(7.dp).background(statusColor, CircleShape))
                Text(liveStatusLabel(text, state), color = statusColor, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp, maxLines = 1)
            }
            Text(
                "${WorkoutInsights.formatDuration(state.liveElapsedMs)}  ·  ${WorkoutInsights.formatCalories(state.liveCalories)}",
                color = SportColors.Warning,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1
            )
            Text(
                format("live_pace", arrayOf(WorkoutInsights.formatPace(state.liveAverageRepSeconds))),
                color = SportColors.BrandDark,
                fontSize = 11.sp,
                maxLines = 1
            )
            Text(
                format("live_form", arrayOf(quality.score, quality.label)),
                color = quality.color,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CountdownOverlay(
    count: Int,
    targetReps: Int,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    modifier: Modifier = Modifier
) {
    val scale = remember { Animatable(1.5f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(count) {
        scale.snapTo(1.5f)
        alpha.snapTo(0f)
        alpha.animateTo(1f, tween(180))
        scale.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
    }
    Card(
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            this.alpha = alpha.value
        },
        shape = RoundedCornerShape(SportShapes.Hero),
        colors = CardDefaults.cardColors(containerColor = SportColors.HudDark)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 34.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text("live_get_ready", "GET READY"), color = SportColors.BrandGlow, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            Text(count.toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 68.sp, lineHeight = 70.sp)
            Text(format("live_target", arrayOf(targetReps)), color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun SkeletonPreviewCard(state: SportUiState, text: CopyProvider, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text("live_skeleton", "Pose Skeleton"), fontWeight = FontWeight.Bold, color = SportColors.Ink, fontSize = 12.sp)
            val overlay = state.liveOverlayBitmap
            if (overlay != null) {
                Image(
                    bitmap = overlay.asImageBitmap(),
                    contentDescription = "live_overlay",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SportColors.SurfaceAlt),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SportColors.SurfaceAlt),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text("live_skeleton_empty", "Skeleton preview will appear after live camera starts."),
                        color = SportColors.InkMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun MotionCurveCard(state: SportUiState, text: CopyProvider, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text("live_curve", "Motion Curve"), fontWeight = FontWeight.Bold, color = SportColors.Ink, fontSize = 12.sp)
            LiveWorkoutChart(values = state.liveWaveform, modifier = Modifier.fillMaxWidth().height(78.dp))
        }
    }
}
