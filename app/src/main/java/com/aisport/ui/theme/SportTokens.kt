package com.aisport.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Single source of truth for the AI Sport visual language.
 * Light, energetic palette inspired by commercial fitness products.
 */
object SportColors {
    // Brand greens
    val Brand = Color(0xFF10B981)
    val BrandDeep = Color(0xFF0E9F6E)
    val BrandDark = Color(0xFF0F5C54)
    val BrandSoft = Color(0xFFE4F6EE)
    val BrandGlow = Color(0xFFA7F3D0)

    // Surfaces
    val Background = Color(0xFFF5F8F7)
    val Surface = Color.White
    val SurfaceAlt = Color(0xFFF1F6F3)
    val Line = Color(0xFFE3ECE8)

    // Text
    val Ink = Color(0xFF111827)
    val InkSecondary = Color(0xFF475569)
    val InkMuted = Color(0xFF94A3B8)

    // Accents
    val Amber = Color(0xFFF5B841)
    val Navy = Color(0xFF10243C)
    val NavySoft = Color(0xFFB7D8D1)

    // Status
    val Success = Color(0xFF16A34A)
    val SuccessSoft = Color(0xFFE7F7EF)
    val Warning = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFFF4E0)
    val Danger = Color(0xFFDC2626)
    val Info = Color(0xFF2563EB)

    // Live HUD: dark overlays keep the camera view immersive.
    val HudDark = Color(0xE60F172A)
    val HudDarkSoft = Color(0xCC0F172A)
    val HudLight = Color(0xF2FFFFFF)
}

object SportShapes {
    val Pill = 99.dp
    val Chip = 18.dp
    val Control = 20.dp
    val Sheet = 22.dp
    val Card = 26.dp
    val Hero = 30.dp
}

object SportSpacing {
    val Page = 16.dp
    val Section = 16.dp
    val CardPadding = 20.dp
}
