package com.aisport.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.camera.view.PreviewView
import com.aisport.ui.screens.DeveloperActions
import com.aisport.ui.screens.HomeScreen
import com.aisport.ui.screens.LiveWorkoutScreen
import com.aisport.ui.screens.ProfileScreen
import com.aisport.ui.screens.ReportScreen
import com.aisport.ui.screens.TrainingScreen
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportTheme

enum class AppSection(val titleKey: String, val fallbackTitle: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME("nav_home", "Home", Icons.Outlined.Home, Icons.Filled.Home),
    WORKOUT("nav_workout", "Workout", Icons.Outlined.FitnessCenter, Icons.Filled.FitnessCenter),
    REPORT("nav_report", "Report", Icons.Outlined.Insights, Icons.Filled.Insights),
    PROFILE("nav_profile", "Me", Icons.Outlined.Person, Icons.Filled.Person)
}

@Composable
fun SportAppShell(
    state: SportUiState,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onGoalChanged: (Int) -> Unit,
    onTargetChanged: (Int) -> Unit,
    onModeChanged: (String) -> Unit,
    onStartWorkout: () -> Unit,
    onFinishWorkout: () -> Unit,
    onVoiceToggle: () -> Unit,
    bindCamera: (PreviewView) -> Unit,
    onSharePoster: () -> Unit,
    onGenerateHighlight: () -> Unit,
    onSaveHighlight: () -> Unit,
    onShareHighlight: () -> Unit,
    onLanguageChanged: (String) -> Unit,
    onDeveloperChanged: (Boolean) -> Unit,
    developerActions: DeveloperActions
) {
    var selectedSectionName by rememberSaveable { mutableStateOf(AppSection.HOME.name) }
    val selectedSection = AppSection.valueOf(selectedSectionName)

    SportTheme {
        // Live training is immersive: no navigation chrome while the camera is running.
        if (state.liveMode) {
            Box(modifier = Modifier.fillMaxSize().background(SportColors.Background)) {
                LiveWorkoutScreen(
                    state = state,
                    text = text,
                    format = format,
                    bindCamera = bindCamera,
                    onVoiceToggle = onVoiceToggle,
                    onFinish = onFinishWorkout
                )
            }
            return@SportTheme
        }

        Scaffold(
            containerColor = SportColors.Background,
            bottomBar = {
                NavigationBar(
                    containerColor = SportColors.Surface,
                    tonalElevation = 6.dp
                ) {
                    AppSection.entries.forEach { section ->
                        val selected = selectedSection == section
                        NavigationBarItem(
                            selected = selected,
                            onClick = { selectedSectionName = section.name },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = SportColors.BrandDark,
                                selectedTextColor = SportColors.BrandDark,
                                indicatorColor = SportColors.BrandSoft,
                                unselectedIconColor = SportColors.InkMuted,
                                unselectedTextColor = SportColors.InkMuted
                            ),
                            icon = {
                                androidx.compose.material3.Icon(
                                    if (selected) section.selectedIcon else section.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp)
                                )
                            },
                            label = {
                                Text(
                                    text(section.titleKey, section.fallbackTitle),
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                )
                            }
                        )
                    }
                }
            }
        ) { paddingValues ->
            AnimatedContent(
                targetState = selectedSection,
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                transitionSpec = {
                    fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 28 } togetherWith
                        fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 36 }
                },
                label = "section_switch"
            ) { section ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SportColors.Background)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    when (section) {
                        AppSection.HOME -> HomeScreen(
                            state = state,
                            text = text,
                            format = format,
                            onStartLive = onStartWorkout,
                            onOpenReport = { selectedSectionName = AppSection.REPORT.name },
                            onOpenProfile = { selectedSectionName = AppSection.PROFILE.name },
                            onGoalChanged = onGoalChanged
                        )
                        AppSection.WORKOUT -> TrainingScreen(
                            state = state,
                            text = text,
                            format = format,
                            onTargetChanged = onTargetChanged,
                            onModeChanged = onModeChanged,
                            onStartWorkout = onStartWorkout
                        )
                        AppSection.REPORT -> ReportScreen(
                            analysis = state.analysis,
                            motionSummary = state.motionSummary,
                            perSportReps = state.perSportReps,
                            perSportAnalyses = state.perSportAnalyses,
                            samples = state.frameSamples,
                            fallbackQuality = state.poseEstimate?.qualityHint,
                            poster = state.posterBitmap,
                            bestFrame = state.selectedBitmap,
                            timeline = state.timelineBitmap,
                            highlightReady = state.highlightVideoPath != null,
                            highlightCaption = state.highlightCaption,
                            text = text,
                            format = format,
                            onShare = onSharePoster,
                            onGenerateHighlight = onGenerateHighlight,
                            onSaveHighlight = onSaveHighlight,
                            onShareHighlight = onShareHighlight
                        )
                        AppSection.PROFILE -> ProfileScreen(
                            state = state,
                            text = text,
                            onLanguageChanged = onLanguageChanged,
                            onDeveloperChanged = onDeveloperChanged,
                            developerActions = developerActions,
                            format = format
                        )
                    }
                    Box(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

/** Small brand header row used at the top of screens without their own hero. */
@Composable
fun BrandMark(text: CopyProvider, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(SportColors.Brand, RoundedCornerShape(4.dp))
        )
        Text("AI Sport", color = SportColors.Ink, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        Text(text("app_tagline", "Your private AI sport coach"), color = SportColors.InkMuted, fontSize = 11.sp)
    }
}
