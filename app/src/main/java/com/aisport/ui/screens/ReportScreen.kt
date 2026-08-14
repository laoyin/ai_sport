package com.aisport.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.exercise.ExerciseFrameSample
import com.aisport.ui.CopyProvider
import com.aisport.ui.components.EnterAnimation
import com.aisport.ui.components.PrimaryActionButton
import com.aisport.ui.components.ProductSectionHeading
import com.aisport.ui.components.SecondaryActionButton
import com.aisport.ui.components.SectionCard
import com.aisport.ui.components.StatChip
import com.aisport.ui.reportHeadline
import com.aisport.ui.sportTypeLabel
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes
import com.aisport.video.VideoMotionSummary
import com.aisport.vision.SportAnalysis
import com.aisport.workout.WorkoutInsights

@Composable
fun ReportScreen(
    analysis: SportAnalysis?,
    motionSummary: VideoMotionSummary?,
    perSportReps: Map<String, Int> = emptyMap(),
    perSportAnalyses: List<SportAnalysis> = emptyList(),
    samples: List<ExerciseFrameSample>,
    fallbackQuality: String?,
    poster: Bitmap?,
    bestFrame: Bitmap?,
    timeline: Bitmap?,
    highlightReady: Boolean,
    highlightCaption: String,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    onShare: () -> Unit,
    onGenerateHighlight: () -> Unit,
    onSaveHighlight: () -> Unit,
    onShareHighlight: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EnterAnimation {
            ProductSectionHeading(
                eyebrow = text("report_eyebrow", "YOUR PROGRESS"),
                title = text("report_title", "Every set becomes a story"),
                body = text(
                    "report_body",
                    "Review your motion, see your quality score, and share a polished workout moment."
                )
            )
        }
        if (motionSummary == null && analysis == null) {
            EnterAnimation(delayMs = 60) { EmptyReportCard(text) }
        } else {
            val metrics = WorkoutInsights.buildSummary(motionSummary, samples, fallbackQuality, analysis?.sportType)
            val reps = motionSummary?.repetitionCount ?: analysis?.repetitionCount ?: 0
            val qualityScore = qualityScore(
                motionSummary?.confidence ?: analysis?.confidence?.toFloat() ?: 0f,
                fallbackQuality,
                reps
            )
            EnterAnimation(delayMs = 60) {
                AchievementCard(
                    text = text,
                    format = format,
                    reps = reps,
                    sportType = motionSummary?.inferredSportType ?: analysis?.sportType.orEmpty(),
                    quality = qualityScore,
                    durationMs = metrics.durationMs,
                    calories = metrics.calories,
                    pace = metrics.averageRepSeconds,
                    paceValue = WorkoutInsights.formatPace(metrics.averageRepSeconds)
                )
            }
            EnterAnimation(delayMs = 90) {
                if (perSportReps.size > 1) {
                    Card(
                        shape = RoundedCornerShape(SportShapes.Card),
                        colors = CardDefaults.cardColors(containerColor = SportColors.Surface)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text("report_multi_title", "Multi-sport breakdown"),
                                color = SportColors.Ink,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            perSportReps.forEach { (sport, reps) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(sportTypeLabel(text, sport), color = SportColors.InkSecondary, fontSize = 14.sp)
                                    Text(
                                        format("workout_reps", arrayOf(reps)),
                                        color = SportColors.Ink,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
            EnterAnimation(delayMs = 105) {
                // 多运动会话：每个运动一张独立分析卡（各自的 VL 视觉判断与实测次数）。
                if (perSportAnalyses.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        perSportAnalyses.forEach { item ->
                            PerSportAnalysisCard(item, text, format)
                        }
                    }
                }
            }
            EnterAnimation(delayMs = 120) {
                CoachAdviceCard(
                    advice = analysis?.postureAdvice?.ifBlank { metrics.advice } ?: metrics.advice,
                    quality = qualityScore,
                    text = text
                )
            }
            EnterAnimation(delayMs = 180) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    poster?.let { ReportPreview(text("report_card_poster", "Share-ready workout card"), it) }
                    bestFrame?.let { ReportPreview(text("report_card_best", "Best action moment"), it) }
                    timeline?.let { ReportPreview(text("report_card_timeline", "Motion timeline"), it) }
                }
            }
            EnterAnimation(delayMs = 220) {
                MotionHighlightCard(
                    ready = highlightReady,
                    caption = highlightCaption,
                    text = text,
                    onGenerate = onGenerateHighlight,
                    onSave = onSaveHighlight,
                    onShare = onShareHighlight
                )
            }
            PrimaryActionButton(
                label = text("report_share", "Share my achievement"),
                enabled = poster != null,
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = Icons.Rounded.Share,
                onClick = onShare
            )
        }
    }
}

@Composable
private fun MotionHighlightCard(
    ready: Boolean,
    caption: String,
    text: CopyProvider,
    onGenerate: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    SectionCard(containerColor = SportColors.Navy) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Movie, contentDescription = null, tint = SportColors.BrandGlow)
                Column {
                    Text(
                        text("highlight_title", "AI motion highlight"),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp
                    )
                    Text(
                        text("highlight_body", "A short on-device skeleton video from your best action moment."),
                        color = SportColors.NavySoft,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
            if (ready && caption.isNotBlank()) {
                Text(caption, color = SportColors.BrandGlow, fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (!ready) {
                PrimaryActionButton(
                    label = text("highlight_generate", "Generate highlight video"),
                    enabled = true,
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = Icons.Rounded.Movie,
                    onClick = onGenerate
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SecondaryActionButton(
                        label = text("highlight_save", "Save video"),
                        enabled = true,
                        modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Rounded.Download,
                        onClick = onSave
                    )
                    PrimaryActionButton(
                        label = text("highlight_share", "Share highlight"),
                        enabled = true,
                        modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Rounded.Share,
                        onClick = onShare
                    )
                }
            }
        }
    }
}

@Composable
private fun PerSportAnalysisCard(
    item: SportAnalysis,
    text: CopyProvider,
    format: (String, Array<out Any>) -> String
) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    sportTypeLabel(text, item.sportType),
                    color = SportColors.Ink,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                )
                Text(
                    format("workout_reps", arrayOf(item.repetitionCount)),
                    color = SportColors.BrandDark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            if (item.highlight.isNotBlank()) {
                Text(item.highlight, color = SportColors.InkSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
            val advice = item.postureAdvice.ifBlank { item.riskTip }
            if (advice.isNotBlank()) {
                Text(advice, color = SportColors.InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun AchievementCard(
    text: CopyProvider,
    format: (String, Array<out Any>) -> String,
    reps: Int,
    sportType: String,
    quality: Int,
    durationMs: Long,
    calories: Float,
    pace: Float,
    paceValue: String
) {
    Card(
        shape = RoundedCornerShape(SportShapes.Hero),
        colors = CardDefaults.cardColors(containerColor = SportColors.Navy)
    ) {
        Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text("report_session", "SESSION COMPLETE"),
                        color = SportColors.BrandGlow,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp
                    )
                    Text(
                        reportHeadline(text, reps, pace),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        lineHeight = 26.sp
                    )
                    Text(
                        sportType.replace('_', ' ').replaceFirstChar { it.uppercase() },
                        color = SportColors.NavySoft,
                        fontSize = 13.sp
                    )
                }
                QualityRing(quality, Modifier.padding(start = 12.dp))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(reps.toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 60.sp, lineHeight = 62.sp)
                Text(
                    text("report_reps_label", "REPETITIONS"),
                    color = SportColors.BrandGlow,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ReportMetric(text("metric_time", "TIME"), WorkoutInsights.formatDuration(durationMs), Modifier.weight(1f))
                ReportMetric(text("metric_energy", "ENERGY"), WorkoutInsights.formatCalories(calories), Modifier.weight(1f))
                ReportMetric(text("metric_pace", "PACE"), paceValue, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QualityRing(quality: Int, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(targetValue = quality / 100f, animationSpec = tween(900), label = "quality_ring")
    val ringColor = when {
        quality >= 85 -> SportColors.BrandGlow
        quality >= 70 -> SportColors.Brand
        else -> SportColors.Amber
    }
    Box(modifier = modifier.size(86.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(86.dp)) {
            val stroke = 9.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * animated,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(quality.toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 28.sp)
            Text("SCORE", color = SportColors.NavySoft, fontSize = 8.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun ReportMetric(label: String, value: String, modifier: Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.10f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = SportColors.NavySoft, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun CoachAdviceCard(advice: String, quality: Int, text: CopyProvider) {
    Card(
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.BrandSoft)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.size(8.dp).background(SportColors.BrandDark, CircleShape))
                Text(text("coach_kicker", "AI COACH"), color = SportColors.BrandDark, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Text(
                if (quality >= 80) {
                    text("coach_great_title", "Strong session. Keep this rhythm.")
                } else {
                    text("coach_adjust_title", "One adjustment for your next set")
                },
                color = SportColors.Ink,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(advice, color = SportColors.InkSecondary, lineHeight = 21.sp)
            Text(
                text("coach_privacy", "Analysis happened privately on your phone."),
                color = SportColors.BrandDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ReportPreview(title: String, bitmap: Bitmap) {
    Card(
        shape = RoundedCornerShape(SportShapes.Sheet),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = SportColors.Ink, fontWeight = FontWeight.Bold)
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = title,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SportColors.SurfaceAlt),
                contentScale = ContentScale.Fit
            )
        }
    }
}

@Composable
private fun EmptyReportCard(text: CopyProvider) {
    Card(
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = SportColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(SportColors.BrandSoft, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = null,
                    tint = SportColors.BrandDark,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text("report_empty_title", "No workout report yet"),
                color = SportColors.Ink,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text(
                    "report_empty_body",
                    "Complete a live workout to see your movement quality, calories and share-ready achievement card."
                ),
                color = SportColors.InkSecondary,
                lineHeight = 21.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

private fun qualityScore(confidence: Float, quality: String?, reps: Int): Int {
    val pose = when (quality?.lowercase()) { "excellent" -> 30; "good" -> 22; "fair" -> 14; else -> 7 }
    return (35 + pose + (confidence.coerceIn(0f, 1f) * 25).toInt() + if (reps > 0) 10 else 0).coerceIn(0, 100)
}
