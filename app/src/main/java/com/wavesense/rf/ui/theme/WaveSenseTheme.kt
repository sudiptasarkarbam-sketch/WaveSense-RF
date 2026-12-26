package com.wavesense.rf.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object WaveColors {
    val Background = Color(0xFF070B12)
    val Surface = Color(0xFF0D1420)
    val SurfaceVariant = Color(0xFF131D2E)
    val Border = Color(0xFF1E2D45)
    val CyanWave = Color(0xFF22D3EE)
    val BlueWave = Color(0xFF38BDF8)
    val VioletBle = Color(0xFFA78BFA)
    val CalmGreen = Color(0xFF34D399)
    val SubtleAmber = Color(0xFFF59E0B)
    val MotionCrimson = Color(0xFFF43F5E)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
}

private val DarkPalette = darkColorScheme(
    primary = WaveColors.CyanWave,
    onPrimary = Color(0xFF04131C),
    secondary = WaveColors.VioletBle,
    onSecondary = Color(0xFF140A2B),
    tertiary = WaveColors.CalmGreen,
    background = WaveColors.Background,
    onBackground = WaveColors.TextPrimary,
    surface = WaveColors.Surface,
    onSurface = WaveColors.TextPrimary,
    surfaceVariant = WaveColors.SurfaceVariant,
    onSurfaceVariant = WaveColors.TextSecondary,
    outline = WaveColors.Border,
    error = WaveColors.MotionCrimson
)

@Composable
fun WaveSenseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
