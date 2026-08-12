package com.aisport.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val SportColorScheme = lightColorScheme(
    primary = SportColors.BrandDark,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = SportColors.BrandSoft,
    onPrimaryContainer = SportColors.BrandDark,
    secondary = SportColors.Brand,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    background = SportColors.Background,
    onBackground = SportColors.Ink,
    surface = SportColors.Surface,
    onSurface = SportColors.Ink,
    surfaceVariant = SportColors.SurfaceAlt,
    onSurfaceVariant = SportColors.InkSecondary,
    outline = SportColors.Line,
    error = SportColors.Danger
)

private val SportTypography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 44.sp),
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 31.sp),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
)

private val sportShapes = Shapes(
    small = RoundedCornerShape(SportShapes.Chip),
    medium = RoundedCornerShape(SportShapes.Control),
    large = RoundedCornerShape(SportShapes.Card)
)

@Composable
fun SportTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SportColorScheme,
        typography = SportTypography,
        shapes = sportShapes,
        content = content
    )
}
