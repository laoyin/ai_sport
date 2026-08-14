package com.aisport.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aisport.ui.theme.SportColors
import com.aisport.ui.theme.SportShapes

@Composable
fun PrimaryActionButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val background = if (enabled) {
        Brush.horizontalGradient(listOf(SportColors.Brand, SportColors.BrandDeep))
    } else {
        SolidColor(SportColors.Line)
    }
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(SportShapes.Control))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = if (enabled) 1f else 0.6f),
                    modifier = Modifier.height(18.dp)
                )
            }
            Text(
                label,
                color = Color.White.copy(alpha = if (enabled) 1f else 0.65f),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SecondaryActionButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val contentColor = if (enabled) SportColors.BrandDark else SportColors.InkMuted
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(SportShapes.Control))
            .background(SportColors.Surface)
            .border(1.5.dp, if (enabled) SportColors.BrandSoft else SportColors.Line, RoundedCornerShape(SportShapes.Control))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.height(17.dp))
            }
            Text(label, color = contentColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
fun ModeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val background = if (selected) SportColors.BrandDark else SportColors.SurfaceAlt
    val contentColor = if (selected) Color.White else SportColors.InkSecondary
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(SportShapes.Chip))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.height(16.dp))
            }
            Text(label, color = contentColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: Color = SportColors.Surface,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Card),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) { content() }
    }
}

@Composable
fun ProductSectionHeading(eyebrow: String, title: String, body: String) {
    Column(
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 0.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(eyebrow, color = SportColors.BrandDeep, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        Text(title, color = SportColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 31.sp)
        Text(body, color = SportColors.InkSecondary, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
fun PrivacyBadge(label: String = "ON-DEVICE AI · PRIVATE") {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(SportShapes.Pill))
            .background(SportColors.BrandSoft)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = SportColors.BrandDark, modifier = Modifier.height(11.dp))
        Text(label, color = SportColors.BrandDark, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun StatChip(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = tint.copy(alpha = 0.10f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = SportColors.InkMuted, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            Text(value, color = tint, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** Light hero card used for coach-style highlight blocks on the home screen. */
@Composable
fun CoachGradientCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SportShapes.Hero),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(listOf(SportColors.BrandGlow, SportColors.BrandSoft, SportColors.Surface)),
                    RoundedCornerShape(SportShapes.Hero)
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content() }
    }
}

/** Animated integer that rolls towards [target] for score and rep counters. */
@Composable
fun CountUpNumber(
    target: Int,
    modifier: Modifier = Modifier,
    color: Color = SportColors.Ink,
    fontSize: androidx.compose.ui.unit.TextUnit = 38.sp
) {
    // 动画状态用当前目标值初始化：组件被重建（切页/布局树变化）时
    // 直接从当前值继续，绝不会出现从 0 刷回当前计数的回放。
    val animatable = remember { Animatable(target, Int.VectorConverter) }
    LaunchedEffect(target) {
        if (animatable.value != target) {
            animatable.animateTo(target, tween(450))
        }
    }
    Text(animatable.value.toString(), modifier = modifier, color = color, fontWeight = FontWeight.ExtraBold, fontSize = fontSize)
}

@Composable
fun AnimatedProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    tint: Color = SportColors.Brand,
    track: Color = SportColors.SurfaceAlt,
    height: androidx.compose.ui.unit.Dp = 9.dp
) {
    val animated by animateFloatAsState(targetValue = progress.coerceIn(0f, 1f), animationSpec = tween(700), label = "progress")
    Box(modifier = modifier.height(height).background(track, RoundedCornerShape(SportShapes.Pill))) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated)
                .height(height)
                .background(Brush.horizontalGradient(listOf(SportColors.Brand, tint)), RoundedCornerShape(SportShapes.Pill))
        )
    }
}

/** Slide-up + fade entrance used for screen-level sections. */
@Composable
fun EnterAnimation(delayMs: Int = 0, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(delayMs.toLong())
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 24 }
    ) { content() }
}
