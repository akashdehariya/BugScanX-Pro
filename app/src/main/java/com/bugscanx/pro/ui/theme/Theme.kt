package com.bugscanx.pro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF070B14)
val BgSurface = Color(0xFF0E1525)
val BgCard = Color(0xFF141E33)
val BgCardAlt = Color(0xFF1A2742)
val BorderGlow = Color(0xFF233554)

val NeonCyan = Color(0xFF00E5FF)
val NeonGreen = Color(0xFF00E676)
val NeonAmber = Color(0xFFFFB300)
val NeonRed = Color(0xFFFF5252)
val NeonPurple = Color(0xFFB388FF)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

private val DarkColors = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF041016),
    secondary = NeonGreen,
    onSecondary = Color(0xFF041A0E),
    tertiary = NeonPurple,
    background = BgObsidian,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgCard,
    onSurfaceVariant = TextSecondary,
    outline = BorderGlow,
    error = NeonRed
)

@Composable
fun BugScanXTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
