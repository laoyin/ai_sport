package com.aisport.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.ProductSectionHeading
import com.aisport.video.VideoMotionSummary
import com.aisport.vision.SportAnalysis
import com.aisport.workout.WorkoutInsights

@Composable
fun ReportScreen(
    analysis: SportAnalysis?,
    motionSummary: VideoMotionSummary?,
    samples: List<ExerciseFrameSample>,
    fallbackQuality: String?,
    poster: Bitmap?,
    bestFrame: Bitmap?,
    timeline: Bitmap?,
    onShare: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProductSectionHeading("YOUR PROGRESS", "Every set becomes a story", "Review your motion, see your quality score, and share a polished workout moment.")
        if (motionSummary == null && analysis == null) {
            EmptyReportCard()
            return@Column
        }
        val metrics = WorkoutInsights.buildSummary(motionSummary, samples, fallbackQuality, analysis?.sportType)
        val reps = motionSummary?.repetitionCount ?: analysis?.repetitionCount ?: 0
        val qualityScore = qualityScore(motionSummary?.confidence ?: analysis?.confidence?.toFloat() ?: 0f, fallbackQuality, reps)
        AchievementCard(reps, motionSummary?.inferredSportType ?: analysis?.sportType.orEmpty(), qualityScore, metrics.durationMs, metrics.calories, metrics.averageRepSeconds)
        CoachAdviceCard(analysis?.postureAdvice?.ifBlank { metrics.advice } ?: metrics.advice, qualityScore)
        ReportPreview("Share-ready workout card", poster)
        if (bestFrame != null) ReportPreview("Best action moment", bestFrame)
        if (timeline != null) ReportPreview("Motion timeline", timeline)
        PrimaryActionButton("Share my achievement", poster != null, Modifier.fillMaxWidth(), onShare)
    }
}

@Composable
private fun AchievementCard(reps: Int, sportType: String, quality: Int, durationMs: Long, calories: Float, pace: Float) {
    Card(shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF10243C))) {
        Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text("SESSION COMPLETE", color = Color(0xFF9BE7CF), fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
            Text(if (reps > 0) "You showed up and moved." else "Your next set is waiting.", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp)
            Text(sportType.replace('_', ' ').replaceFirstChar { it.uppercase() }, color = Color(0xFFD7E9E4), fontSize = 14.sp)
            Text(reps.toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 70.sp, lineHeight = 70.sp)
            Text("REPETITIONS", color = Color(0xFF9BE7CF), fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ReportMetric("QUALITY", "$quality / 100", Modifier.weight(1f))
                ReportMetric("TIME", WorkoutInsights.formatDuration(durationMs), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ReportMetric("ENERGY", WorkoutInsights.formatCalories(calories), Modifier.weight(1f))
                ReportMetric("PACE", WorkoutInsights.formatPace(pace), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ReportMetric(label: String, value: String, modifier: Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.12f))) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFFB7D8D1), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CoachAdviceCard(advice: String, quality: Int) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F8F5))) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI COACH", color = Color(0xFF0F766E), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(if (quality >= 80) "Strong session. Keep this rhythm." else "One adjustment for your next set", color = Color(0xFF111827), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(advice, color = Color(0xFF475569), lineHeight = 21.sp)
            Text("Analysis happened privately on your phone.", color = Color(0xFF0F766E), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ReportPreview(title: String, bitmap: Bitmap?) {
    if (bitmap == null) return
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Color(0xFF111827), fontWeight = FontWeight.Bold)
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = title, modifier = Modifier.fillMaxWidth().height(300.dp).background(Color(0xFFF8FAFC), RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun EmptyReportCard() {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("No workout report yet", color = Color(0xFF111827), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text("Complete a live workout to see your movement quality, calories and share-ready achievement card.", color = Color(0xFF64748B), lineHeight = 21.sp)
        }
    }
}

private fun qualityScore(confidence: Float, quality: String?, reps: Int): Int {
    val pose = when (quality?.lowercase()) { "excellent" -> 30; "good" -> 22; "fair" -> 14; else -> 7 }
    return (35 + pose + (confidence.coerceIn(0f, 1f) * 25).toInt() + if (reps > 0) 10 else 0).coerceIn(0, 100)
}
