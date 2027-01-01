package com.sonora.music.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Sonora Design System — restrained, editorial dark palette inspired by
 * Apple Music's clean typography and Spotify's spacious discovery craft,
 * retaining Sonora's signature subtle Aurora Teal & Electric Violet accents.
 */
object SonoraColors {
    // Core dark canvas & elevation surfaces
    val ObsidianBg = Color(0xFF0A0B0F)
    val SurfaceDark = Color(0xFF0F1117)
    val SidebarBg = Color(0xFF0C0E13)
    val PlayerBarBg = Color(0xFF0E1016)
    val SurfaceElevated = Color(0xFF151822)
    val SurfaceCard = Color(0xFF1A1E2A)
    val SurfaceHighlight = Color(0xFF252A3B)

    // Subtle translucent interaction states (preferred over heavy opaque boxes)
    val HoverOverlay = Color(0x10FFFFFF)
    val HoverCard = Color(0x14FFFFFF)
    val ActiveOverlay = Color(0x18FFFFFF)
    val SubtleBorder = Color(0x14FFFFFF)
    val Divider = Color(0x12FFFFFF)

    // Restrained brand accents
    val AuroraTeal = Color(0xFF00D4AA)
    val AuroraTealBright = Color(0xFF3CE8C5)
    val AuroraTealDim = Color(0x1F00D4AA)
    val ElectricViolet = Color(0xFF8B7BFF)
    val AudiusAccent = Color(0xFFA974FF)
    val JamendoAccent = Color(0xFF2ED9C3)
    val RoseHeart = Color(0xFFFF4D79)
    val AmberBadge = Color(0xFFF5B759)

    // High-contrast readable ink scale
    val TextPrimary = Color(0xFFF5F7FB)
    val TextSecondary = Color(0xFFA4ACBF)
    val TextMuted = Color(0xFF6B738A)
    val ErrorRed = Color(0xFFFF6470)

    private val fallbackPalettes = listOf(
        Color(0xFF124E59) to Color(0xFF151D33),
        Color(0xFF42296B) to Color(0xFF14182D),
        Color(0xFF1B4478) to Color(0xFF0E182B),
        Color(0xFF6B2442) to Color(0xFF191324),
        Color(0xFF175243) to Color(0xFF101924),
        Color(0xFF5F411C) to Color(0xFF191619),
    )

    fun gradientForSeed(seed: String): Pair<Color, Color> {
        val idx = abs(seed.hashCode()) % fallbackPalettes.size
        return fallbackPalettes[idx]
    }
}

object SonoraSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val sectionGap = 32.dp
    val pageHorizontalDesktop = 32.dp
    val pageHorizontalCompact = 18.dp
}

object SonoraRadii {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 22.dp
    val pill = 999.dp
}

object SonoraSizes {
    val sidebarWidth = 244.dp
    val playerBarHeight = 84.dp
    val queuePanelWidth = 340.dp
    val contentMaxWidth = 1520.dp
    val trackRowArtwork = 46.dp
    val touchMin = 44.dp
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
    outline = SonoraColors.SubtleBorder,
    error = SonoraColors.ErrorRed,
    onError = Color.White,
)

private val SonoraTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
    ),
    headlineLarge = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.35).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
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
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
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
