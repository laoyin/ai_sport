package com.aisport.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.SportUiState
import com.aisport.ui.components.ModeChip
import com.aisport.ui.components.PrivacyBadge

@Composable
fun ProfileScreen(
    state: SportUiState,
    text: (String, String) -> String,
    onLanguageChanged: (String) -> Unit,
    onDeveloperChanged: (Boolean) -> Unit,
    developerContent: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProfileHero(state)
        ProfileStats(state)
        PreferencesCard(state, text, onLanguageChanged)
        DeveloperCard(state.developerMode, onDeveloperChanged)
        if (state.developerMode) developerContent()
    }
}

@Composable
private fun ProfileHero(state: SportUiState) {
    Card(shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF10243C))) {
        Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrivacyBadge()
            Text("AI Sport member", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
            Text("Your plan, progress and pose analysis stay on this phone.", color = Color(0xFFD7E9E4), lineHeight = 21.sp)
            Text("${state.workoutHistory.currentStreakDays} day active streak", color = Color(0xFF9BE7CF), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProfileStats(state: SportUiState) {
    val totalReps = state.workoutHistory.recentRecords.sumOf { it.repetitions }
    Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(modifier = Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            ProfileStat("TRAINING DAYS", state.workoutHistory.activeDaysThisMonth.toString())
            ProfileStat("RECENT REPS", totalReps.toString())
            ProfileStat("MONTH GOAL", state.workoutHistory.monthlyGoal.toString())
        }
    }
}

@Composable
private fun ProfileStat(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color(0xFF94A3B8), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
        Text(value, color = Color(0xFF111827), fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun PreferencesCard(state: SportUiState, text: (String, String) -> String, onLanguageChanged: (String) -> Unit) {
    Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text("PREFERENCES", color = Color(0xFF0F766E), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(text("language", "Language"), color = Color(0xFF111827), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ModeChip(text("language_english", "English"), state.languageCode == "en", Modifier.weight(1f)) { onLanguageChanged("en") }
                ModeChip(text("language_chinese", "Chinese"), state.languageCode == "zh", Modifier.weight(1f)) { onLanguageChanged("zh") }
            }
            Text("Privacy: video stays on device and is never uploaded.", color = Color(0xFF0F766E), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DeveloperCard(enabled: Boolean, onDeveloperChanged: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("DEVELOPER MODE", color = Color(0xFF64748B), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text("Data export and model diagnostics", color = Color(0xFF111827), fontWeight = FontWeight.Bold)
            androidx.compose.material3.Button(onClick = { onDeveloperChanged(!enabled) }) {
                Text(if (enabled) "Hide developer tools" else "Open developer tools")
            }
        }
    }
}
