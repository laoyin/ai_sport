package com.aisport.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.SportUiState
import com.aisport.ui.components.CoachGradientCard
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.PrivacyBadge
import com.aisport.ui.components.SecondaryActionButton
import com.aisport.workout.WorkoutInsights
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    state: SportUiState,
    text: (String, String) -> String,
    format: (String, Array<out Any>) -> String,
    onStartTraining: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenProfile: () -> Unit,
    onGoalChanged: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HomeHero(state, text)
        CoachGradientCard {
            Text("TODAY'S AI PLAN", color = Color(0xFF9BE7CF), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (state.workoutHistory.todayCompleted > 0) "You completed today's session" else "${state.targetReps} rep focus set",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                if (state.workoutHistory.todayCompleted > 0) "Great momentum. Keep your streak alive tomorrow."
                else "About 3 minutes · real-time form coaching · private on-device analysis",
                color = Color(0xFFD7E9E4),
                fontSize = 14.sp
            )
            PrimaryActionButton(text("home_start_live", "Start live workout"), state.modelReady, Modifier.fillMaxWidth(), onStartTraining)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SecondaryActionButton(text("home_report", "View report"), true, Modifier.weight(1f), onOpenReport)
                SecondaryActionButton("My progress", true, Modifier.weight(1f), onOpenProfile)
            }
        }
        CheckInCard(state, text)
        MonthlyChallengeCard(state, format, onGoalChanged)
        RecentWorkoutsCard(state, text, format)
    }
}

@Composable
private fun HomeHero(state: SportUiState, text: (String, String) -> String) {
    Card(shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF21415C), Color(0xFF2F6A60))), RoundedCornerShape(32.dp))
                .padding(24.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrivacyBadge()
                Text(text("hero_kicker", "AI SPORT COACH"), color = Color(0xFFD7E9E4), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(text("hero_subtitle", "Your private AI coach for plans, realtime form feedback and progress."), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 27.sp, lineHeight = 32.sp)
                Text(
                    if (state.modelReady) "Ready to coach you today" else "Starting the on-device model...",
                    color = Color(0xFFD7E9E4), fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
private fun CheckInCard(state: SportUiState, text: (String, String) -> String) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(text("week_title", "This week"), color = Color(0xFF111827), fontWeight = FontWeight.ExtraBold, fontSize = 21.sp)
                    Text("${state.workoutHistory.currentStreakDays} day streak", color = Color(0xFF0F766E), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Text("KEEP GOING", color = Color(0xFF94A3B8), fontWeight = FontWeight.ExtraBold, fontSize = 10.sp)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                state.workoutHistory.weekDays.forEach { day ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text("week_${day.label}", day.label), color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier.size(34.dp).background(if (day.completed) Color(0xFF24A77A) else Color(0xFFF1F5F9), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (day.completed) "OK" else day.dayOfMonth.toString(), color = if (day.completed) Color.White else Color(0xFF64748B), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyChallengeCard(state: SportUiState, format: (String, Array<out Any>) -> String, onGoalChanged: (Int) -> Unit) {
    val history = state.workoutHistory
    val progress = (history.monthlyCompleted.toFloat() / history.monthlyGoal).coerceIn(0f, 1f)
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF10243C))) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("MONTHLY CHALLENGE", color = Color(0xFFB7D8D1), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text("${history.monthlyCompleted} / ${history.monthlyGoal}", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
            Box(modifier = Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))) {
                Box(modifier = Modifier.fillMaxWidth(progress).background(Color(0xFF4FD1A1), RoundedCornerShape(20.dp)).padding(vertical = 4.dp))
            }
            Text(format("month_progress", arrayOf(history.activeDaysThisMonth, history.currentStreakDays)), color = Color(0xFFB7D8D1), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(8, 12, 16).forEach { goal ->
                    val active = history.monthlyGoal == goal
                    androidx.compose.material3.Button(
                        onClick = { onGoalChanged(goal) }, modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = if (active) Color(0xFF4FD1A1) else Color.White.copy(alpha = 0.14f), contentColor = if (active) Color(0xFF10243C) else Color.White)
                    ) { Text("$goal", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun RecentWorkoutsCard(state: SportUiState, text: (String, String) -> String, format: (String, Array<out Any>) -> String) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text("history_title", "Training record"), color = Color(0xFF111827), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            if (state.workoutHistory.recentRecords.isEmpty()) {
                Text(text("history_empty", "Your first completed workout will appear here."), color = Color(0xFF64748B))
            } else {
                state.workoutHistory.recentRecords.forEach { record ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(record.sportType.replace('_', ' ').replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Bold, color = Color(0xFF1E293B))
                            Text(SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(record.timestampMs)), color = Color(0xFF94A3B8), fontSize = 12.sp)
                        }
                        Text(format("history_record", arrayOf(record.repetitions, WorkoutInsights.formatCalories(record.calories))), color = Color(0xFF277A67), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
