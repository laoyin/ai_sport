package com.aisport.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.aisport.ui.components.PrivacyBadge
import com.aisport.ui.components.SecondaryActionButton
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes

@Composable
fun ProfileScreen(
    state: SportUiState,
    text: CopyProvider,
    onLanguageChanged: (String) -> Unit,
    onDeveloperChanged: (Boolean) -> Unit,
    developerActions: DeveloperActions,
    format: (String, Array<out Any>) -> String
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EnterAnimation { ProfileHero(state, text, format) }
        EnterAnimation(delayMs = 60) { ProfileStats(state, text) }
        EnterAnimation(delayMs = 120) { PreferencesCard(state, text, onLanguageChanged) }
        EnterAnimation(delayMs = 180) { DeveloperCard(state.developerMode, text, onDeveloperChanged) }
        if (state.developerMode) {
            DeveloperSection(state, text, format, developerActions)
        }
    }
}

@Composable
private fun ProfileHero(state: SportUiState, text: CopyProvider, format: (String, Array<out Any>) -> String) {
    Card(
        shape = RoundedCornerShape(SportShapes.Hero),
        colors = CardDefaults.cardColors(containerColor = SportColors.Navy)
    ) {
        Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrivacyBadge(text("privacy_short", "ON-DEVICE AI · PRIVATE"))
            Text(text("profile_title", "AI Sport member"), color = androidx.compose.ui.graphics.Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                text("profile_body", "Your plan, progress and pose analysis stay on this phone."),
                color = SportColors.NavySoft,
                lineHeight = 21.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(
                    Icons.Rounded.LocalFireDepartment,
                    contentDescription = null,
                    tint = SportColors.Amber,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    format("profile_streak", arrayOf(state.workoutHistory.currentStreakDays)),
                    color = SportColors.BrandGlow,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun ProfileStats(state: SportUiState, text: CopyProvider) {
    val totalReps = state.workoutHistory.recentRecords.sumOf { it.repetitions }
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ProfileStat(
                icon = Icons.Rounded.CalendarMonth,
                label = text("stat_days", "TRAINING DAYS"),
                value = state.workoutHistory.activeDaysThisMonth.toString()
            )
            ProfileStat(
                icon = Icons.Rounded.LocalFireDepartment,
                label = text("stat_reps", "RECENT REPS"),
                value = totalReps.toString()
            )
            ProfileStat(
                icon = Icons.Rounded.Flag,
                label = text("stat_goal", "MONTH GOAL"),
                value = state.workoutHistory.monthlyGoal.toString()
            )
        }
    }
}

@Composable
private fun ProfileStat(icon: ImageVector, label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.size(34.dp).background(SportColors.BrandSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = SportColors.BrandDark, modifier = Modifier.size(17.dp))
        }
        Text(value, color = SportColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = SportColors.InkMuted, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun PreferencesCard(state: SportUiState, text: CopyProvider, onLanguageChanged: (String) -> Unit) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Translate, contentDescription = null, tint = SportColors.BrandDark, modifier = Modifier.size(16.dp))
                Text(text("language", "Language"), color = SportColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ModeChip(text("language_english", "English"), state.languageCode == "en", Modifier.weight(1f)) { onLanguageChanged("en") }
                ModeChip(text("language_chinese", "Chinese"), state.languageCode == "zh", Modifier.weight(1f)) { onLanguageChanged("zh") }
            }
            Text(
                text("profile_privacy", "Privacy: video stays on device and is never uploaded."),
                color = SportColors.BrandDark,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun DeveloperCard(enabled: Boolean, text: CopyProvider, onDeveloperChanged: (Boolean) -> Unit) {
    Card(
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.SurfaceAlt)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text("dev_kicker", "DEVELOPER MODE"), color = SportColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(text("dev_title", "Data export and model diagnostics"), color = SportColors.Ink, fontWeight = FontWeight.Bold)
            SecondaryActionButton(
                label = if (enabled) text("dev_hide", "Hide developer tools") else text("dev_open", "Open developer tools"),
                enabled = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onDeveloperChanged(!enabled) }
            )
        }
    }
}
