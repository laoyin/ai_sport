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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.SportUiState
import com.aisport.ui.components.ModeChip
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.ProductSectionHeading

@Composable
fun TrainingScreen(
    state: SportUiState,
    text: (String, String) -> String,
    format: (String, Array<out Any>) -> String,
    onTargetChanged: (Int) -> Unit,
    onModeChanged: (String) -> Unit,
    onStartWorkout: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProductSectionHeading(
            eyebrow = "AI COACH",
            title = "Train with a clear target",
            body = "Set one goal, place your phone, and let on-device AI follow every repetition."
        )
        SetupCard(state, text, format, onTargetChanged, onModeChanged, onStartWorkout)
        CameraGuideCard()
        ReadinessCard(state, text)
    }
}

@Composable
private fun SetupCard(
    state: SportUiState,
    text: (String, String) -> String,
    format: (String, Array<out Any>) -> String,
    onTargetChanged: (Int) -> Unit,
    onModeChanged: (String) -> Unit,
    onStartWorkout: () -> Unit
) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text("workout_title", "Live workout"), color = Color(0xFF111827), fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Text(text("workout_setup", "Place the phone sideways in front of you. Keep shoulders, elbows, wrists and hips in frame."), color = Color(0xFF64748B), lineHeight = 21.sp)
            Text(text("workout_target", "Workout target"), color = Color(0xFF111827), fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(5, 10, 20).forEach { target ->
                    ModeChip(format("workout_reps", arrayOf(target)), state.targetReps == target, Modifier.weight(1f)) { onTargetChanged(target) }
                }
            }
            Text(text("workout_action", "Workout type"), color = Color(0xFF111827), fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ModeChip(text("workout_auto", "Auto"), state.analysisMode == "auto", Modifier.weight(1f)) { onModeChanged("auto") }
                ModeChip(text("workout_pushup", "Push-up"), state.analysisMode == "push_up", Modifier.weight(1f)) { onModeChanged("push_up") }
                ModeChip(text("workout_boxing", "Boxing"), state.analysisMode == "boxing", Modifier.weight(1f)) { onModeChanged("boxing") }
            }
            PrimaryActionButton(
                label = format("workout_start", arrayOf(state.targetReps)),
                enabled = state.modelReady && !state.liveRunning,
                modifier = Modifier.fillMaxWidth(),
                onClick = onStartWorkout
            )
        }
    }
}

@Composable
private fun CameraGuideCard() {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFEEF6F1))) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text("GET POSITIONED", color = Color(0xFF0F766E), fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
            Text("Three steps to better AI coaching", color = Color(0xFF111827), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            GuideStep("1", "Place phone sideways", "Set it at body height, about 1.5-2 m away.")
            GuideStep("2", "Keep your full body visible", "Show shoulders, elbows, wrists, hips and feet.")
            GuideStep("3", "Follow the countdown", "Counting starts only after the 3-second preparation.")
        }
    }
}

@Composable
private fun GuideStep(number: String, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(30.dp).background(Color(0xFF156D64), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Text(number, color = Color.White, fontWeight = FontWeight.ExtraBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color(0xFF1E293B), fontWeight = FontWeight.Bold)
            Text(detail, color = Color(0xFF64748B), fontSize = 12.sp)
        }
    }
}

@Composable
private fun ReadinessCard(state: SportUiState, text: (String, String) -> String) {
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = if (state.modelReady) Color(0xFFE7F7EF) else Color(0xFFFFF7E8))) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(text("ready_title", "AI workout ready"), fontWeight = FontWeight.Bold, color = Color(0xFF14532D))
            Text(if (state.modelReady) text("ready_body", "Model is ready. Counting starts after the countdown.") else text("ready_loading", "Loading the on-device model. Please wait."), color = Color(0xFF355B47), fontSize = 13.sp)
        }
    }
}
