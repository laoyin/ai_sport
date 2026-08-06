package com.aisport.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsMartialArts
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.CopyProvider
import com.aisport.ui.SportUiState
import com.aisport.ui.components.EnterAnimation
import com.aisport.ui.components.ModeChip
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.ProductSectionHeading
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes

@Composable
fun TrainingScreen(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onTargetChanged: (Int) -> Unit,
    onModeChanged: (String) -> Unit,
    onStartWorkout: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EnterAnimation {
            ProductSectionHeading(
                eyebrow = text("train_eyebrow", "AI COACH"),
                title = text("train_title", "Train with a clear target"),
                body = text(
                    "train_body",
                    "Set one goal, place your phone, and let on-device AI follow every repetition."
                )
            )
        }
        EnterAnimation(delayMs = 60) { SetupCard(state, text, format, onTargetChanged, onModeChanged, onStartWorkout) }
        EnterAnimation(delayMs = 120) { CameraGuideCard(text) }
        EnterAnimation(delayMs = 180) { ReadinessCard(state, text) }
    }
}

@Composable
private fun SetupCard(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onTargetChanged: (Int) -> Unit,
    onModeChanged: (String) -> Unit,
    onStartWorkout: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Text(text("workout_title", "Live workout"), color = SportColors.Ink, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                text("workout_setup", "Place the phone sideways in front of you. Keep shoulders, elbows, wrists and hips in frame."),
                color = SportColors.InkSecondary,
                lineHeight = 21.sp
            )
            Text(text("workout_target", "Workout target"), color = SportColors.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(5, 10, 20).forEach { target ->
                    ModeChip(
                        format("workout_reps", arrayOf(target)),
                        state.targetReps == target,
                        Modifier.weight(1f)
                    ) { onTargetChanged(target) }
                }
            }
            Text(text("workout_action", "Workout type"), color = SportColors.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            // 多运动矩阵入口：规则检测的运动可持续低成本扩展（2×2 网格）
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                WorkoutModeChip(
                    label = text("workout_auto", "Auto"),
                    icon = Icons.Rounded.AutoAwesome,
                    selected = state.analysisMode == "auto",
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChanged("auto") }
                )
                WorkoutModeChip(
                    label = text("workout_pushup", "Push-up"),
                    icon = Icons.Rounded.FitnessCenter,
                    selected = state.analysisMode == "push_up",
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChanged("push_up") }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                WorkoutModeChip(
                    label = text("workout_squat", "Squat"),
                    icon = Icons.Rounded.AccessibilityNew,
                    selected = state.analysisMode == "squat",
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChanged("squat") }
                )
                WorkoutModeChip(
                    label = text("workout_boxing", "Boxing"),
                    icon = Icons.Rounded.SportsMartialArts,
                    selected = state.analysisMode == "boxing",
                    modifier = Modifier.weight(1f),
                    onClick = { onModeChanged("boxing") }
                )
            }
            PrimaryActionButton(
                label = format("workout_start", arrayOf(state.targetReps)),
                enabled = state.modelReady && !state.liveRunning,
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = Icons.Rounded.PlayArrow,
                onClick = onStartWorkout
            )
        }
    }
}

@Composable
private fun WorkoutModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ModeChip(label = label, selected = selected, modifier = modifier, icon = icon, onClick = onClick)
}

@Composable
private fun CameraGuideCard(text: CopyProvider) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.BrandSoft)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text(text("guide_kicker", "GET POSITIONED"), color = SportColors.BrandDark, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
            Text(
                text("guide_title", "Three steps to better AI coaching"),
                color = SportColors.Ink,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )
            GuideStep("1", text("guide_step1_title", "Place phone sideways"), text("guide_step1_body", "Set it at body height, about 1.5-2 m away."))
            GuideStep("2", text("guide_step2_title", "Keep your full body visible"), text("guide_step2_body", "Show shoulders, elbows, wrists, hips and feet."))
            GuideStep("3", text("guide_step3_title", "Follow the countdown"), text("guide_step3_body", "Counting starts only after the 3-second preparation."))
        }
    }
}

@Composable
private fun GuideStep(number: String, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(SportColors.BrandDark, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.ExtraBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = SportColors.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(detail, color = SportColors.InkSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ReadinessCard(state: SportUiState, text: CopyProvider) {
    val ready = state.modelReady
    Card(
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(
            containerColor = if (ready) SportColors.SuccessSoft else SportColors.WarningSoft
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (ready) {
                Icon(
                    Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = SportColors.Success,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = SportColors.Warning
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text("ready_title", "AI workout ready"),
                    fontWeight = FontWeight.Bold,
                    color = if (ready) androidx.compose.ui.graphics.Color(0xFF14532D) else androidx.compose.ui.graphics.Color(0xFF7C4A03)
                )
                Text(
                    if (ready) {
                        text("ready_body", "Model is ready. Counting starts after the countdown.")
                    } else {
                        text("ready_loading", "Loading the on-device model. Please wait.")
                    },
                    color = SportColors.InkSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}
