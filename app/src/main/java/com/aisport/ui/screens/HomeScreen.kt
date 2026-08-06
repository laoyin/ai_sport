package com.aisport.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsMartialArts
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.CopyProvider
import com.aisport.ui.SportUiState
import com.aisport.ui.components.AnimatedProgressBar
import com.aisport.ui.components.CoachGradientCard
import com.aisport.ui.components.EnterAnimation
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.PrivacyBadge
import com.aisport.ui.components.SecondaryActionButton
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes
import com.aisport.workout.WorkoutInsights
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onStartLive: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenProfile: () -> Unit,
    onGoalChanged: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EnterAnimation { HomeHero(state, text) }
        EnterAnimation(delayMs = 60) {
            TodayPlanCard(state, text, format, onStartLive, onOpenReport, onOpenProfile)
        }
        EnterAnimation(delayMs = 120) { CheckInCard(state, text, format) }
        EnterAnimation(delayMs = 180) { MonthlyChallengeCard(state, text, format, onGoalChanged) }
        EnterAnimation(delayMs = 240) { RecentWorkoutsCard(state, text, format) }
    }
}

@Composable
private fun HomeHero(state: SportUiState, text: CopyProvider) {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greetingKey = when {
        hour < 12 -> "greet_morning"
        hour < 18 -> "greet_afternoon"
        else -> "greet_evening"
    }
    val greetingFallback = when {
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
    Card(
        shape = RoundedCornerShape(SportShapes.Hero),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(SportColors.BrandDark, Color(0xFF157A6B), Color(0xFF20A387))
                    ),
                    RoundedCornerShape(SportShapes.Hero)
                )
                .padding(22.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PrivacyBadge(text("privacy_short", "ON-DEVICE AI · PRIVATE"))
                    ModelStatusChip(state.modelReady, text)
                }
                Text(
                    text(greetingKey, greetingFallback),
                    color = SportColors.BrandGlow,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text("hero_subtitle", "Your private AI coach for plans, realtime form feedback and progress."),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp,
                    lineHeight = 31.sp
                )
            }
        }
    }
}

@Composable
private fun ModelStatusChip(modelReady: Boolean, text: CopyProvider) {
    val tint = if (modelReady) SportColors.BrandGlow else SportColors.Amber
    Row(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(SportShapes.Pill))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(7.dp).background(tint, CircleShape))
        Text(
            if (modelReady) text("hero_model_ready", "Model ready") else text("hero_model_missing", "Model starting"),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TodayPlanCard(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onStartLive: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val completed = state.workoutHistory.todayCompleted > 0
    CoachGradientCard {
        Text(
            text("home_plan_kicker", "TODAY'S AI PLAN"),
            color = SportColors.BrandDark,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            if (completed) {
                text("home_plan_done_title", "You completed today's session")
            } else {
                format("home_plan_todo_title", arrayOf(state.targetReps))
            },
            color = SportColors.Ink,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 28.sp
        )
        Text(
            if (completed) {
                text("home_plan_done_body", "Great momentum. Keep your streak alive tomorrow.")
            } else {
                text(
                    "home_plan_todo_body",
                    "About 3 minutes · real-time form coaching · private on-device analysis"
                )
            },
            color = SportColors.InkSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        PrimaryActionButton(
            label = text("home_start_live", "Start live workout"),
            enabled = state.modelReady,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = Icons.Rounded.PlayArrow,
            onClick = onStartLive
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryActionButton(
                text("home_report", "View report"),
                true,
                Modifier.weight(1f),
                Icons.Rounded.Insights,
                onOpenReport
            )
            SecondaryActionButton(
                text("home_progress", "My progress"),
                true,
                Modifier.weight(1f),
                Icons.Rounded.DirectionsRun,
                onOpenProfile
            )
        }
    }
}

@Composable
private fun CheckInCard(state: SportUiState, text: CopyProvider, format: (String, Array<out Any>) -> String) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text("week_title", "This week"), color = SportColors.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    Text(
                        format("week_streak", arrayOf(state.workoutHistory.currentStreakDays)),
                        color = SportColors.BrandDeep,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text("week_keep", "KEEP GOING"),
                    color = SportColors.InkMuted,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.sp
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                state.workoutHistory.weekDays.forEach { day ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text("week_${day.label}", day.label),
                            color = SportColors.InkMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(
                                    if (day.completed) SportColors.Brand else SportColors.SurfaceAlt,
                                    RoundedCornerShape(12.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (day.completed) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Text(day.dayOfMonth.toString(), color = SportColors.InkSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyChallengeCard(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onGoalChanged: (Int) -> Unit
) {
    val history = state.workoutHistory
    val progress = (history.monthlyCompleted.toFloat() / history.monthlyGoal).coerceIn(0f, 1f)
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Navy)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text("month_title", "MONTHLY CHALLENGE"), color = SportColors.NavySoft, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    text("month_goal", "Monthly goal"),
                    color = SportColors.NavySoft.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${history.monthlyCompleted}", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 42.sp)
                Text(
                    format("month_sessions", arrayOf(history.monthlyGoal)),
                    color = SportColors.NavySoft,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            AnimatedProgressBar(
                progress = progress,
                modifier = Modifier.fillMaxWidth(),
                tint = SportColors.BrandGlow,
                track = Color.White.copy(alpha = 0.16f)
            )
            Text(
                format("month_progress", arrayOf(history.activeDaysThisMonth, history.currentStreakDays)),
                color = SportColors.NavySoft,
                fontSize = 13.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(8, 12, 16).forEach { goal ->
                    val active = history.monthlyGoal == goal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onGoalChanged(goal) }
                            .background(
                                if (active) SportColors.Brand else Color.White.copy(alpha = 0.12f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$goal",
                            color = if (active) SportColors.Navy else Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentWorkoutsCard(state: SportUiState, text: CopyProvider, format: (String, Array<out Any>) -> String) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(text("history_title", "Training record"), color = SportColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            if (state.workoutHistory.recentRecords.isEmpty()) {
                Text(
                    text("history_empty", "Your first completed workout will appear here."),
                    color = SportColors.InkSecondary,
                    lineHeight = 20.sp
                )
            } else {
                state.workoutHistory.recentRecords.forEach { record ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(SportColors.BrandSoft, RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    sportIcon(record.sportType),
                                    contentDescription = null,
                                    tint = SportColors.BrandDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    record.sportType.replace('_', ' ').replaceFirstChar { it.uppercase() },
                                    fontWeight = FontWeight.Bold,
                                    color = SportColors.Ink
                                )
                                Text(
                                    SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(record.timestampMs)),
                                    color = SportColors.InkMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Text(
                            format("history_record", arrayOf(record.repetitions, WorkoutInsights.formatCalories(record.calories))),
                            color = SportColors.BrandDark,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

internal fun sportIcon(sportType: String): ImageVector = when (sportType) {
    "boxing" -> Icons.Rounded.SportsMartialArts
    "push_up", "squat", "sit_up" -> Icons.Rounded.DirectionsRun
    else -> Icons.Rounded.Insights
}
