package com.sonora.music.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.abs

object SonoraColors {
    val ObsidianBg = Color(0xFF0A0B0F)
    val SurfaceDark = Color(0xFF11131B)
    val SurfaceElevated = Color(0xFF171A25)
    val SurfaceCard = Color(0xFF1D2130)
    val SurfaceHighlight = Color(0xFF262B3E)
    val SidebarBg = Color(0xFF0D0F16)

    val AuroraTeal = Color(0xFF00D4AA)
    val AuroraTealBright = Color(0xFF33F0C8)
    val AuroraTealDim = Color(0xFF0A3A33)
    val ElectricViolet = Color(0xFF7C6CFF)
    val RoseHeart = Color(0xFFFF4D79)
    val AmberBadge = Color(0xFFFFB84D)

    val TextPrimary = Color(0xFFF5F7FB)
    val TextSecondary = Color(0xFFA2AAC0)
    val TextMuted = Color(0xFF6B738C)
    val Divider = Color(0xFF232738)
    val ErrorRed = Color(0xFFFF5E6C)

    private val fallbackPalettes = listOf(
        Color(0xFF0D5C63) to Color(0xFF1B2A4A),
        Color(0xFF4A2C7A) to Color(0xFF171D3B),
        Color(0xFF1D4E89) to Color(0xFF0E1D33),
        Color(0xFF7A2848) to Color(0xFF1E162B),
        Color(0xFF1B5E4B) to Color(0xFF111C28),
        Color(0xFF6C4A1D) to Color(0xFF1E191B),
    )

    fun gradientForSeed(seed: String): Pair<Color, Color> {
        val idx = abs(seed.hashCode()) % fallbackPalettes.size
        return fallbackPalettes[idx]
    }
}

private val SonoraDarkColorScheme = darkColorScheme(
    primary = SonoraColors.AuroraTeal,
    onPrimary = Color(0xFF041A15),
    primaryContainer = SonoraColors.AuroraTealDim,
    onPrimaryContainer = SonoraColors.AuroraTealBright,
    secondary = SonoraColors.ElectricViolet,
    onSecondary = Color.White,
    background = SonoraColors.ObsidianBg,
    onBackground = SonoraColors.TextPrimary,
    surface = SonoraColors.SurfaceDark,
    onSurface = SonoraColors.TextPrimary,
    surfaceVariant = SonoraColors.SurfaceCard,
    onSurfaceVariant = SonoraColors.TextSecondary,
    outline = SonoraColors.Divider,
    error = SonoraColors.ErrorRed,
    onError = Color.White,
)

private val SonoraTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp,
    ),
)

@Composable
fun SonoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SonoraDarkColorScheme,
        typography = SonoraTypography,
        content = content,
    )
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val secStr = seconds.toString().padStart(2, '0')
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:$secStr"
    } else {
        "$minutes:$secStr"
    }
}
