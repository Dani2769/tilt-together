package com.danail.tilttogether.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = NeonBackground,
    secondary = NeonPink,
    onSecondary = NeonBackground,
    tertiary = NeonYellow,
    background = NeonBackground,
    onBackground = NeonText,
    surface = NeonSurface,
    onSurface = NeonText,
    surfaceVariant = NeonSurfaceBright,
    onSurfaceVariant = NeonMutedText,
    error = Color(0xFFFF5370)
)

@Composable
fun TiltTogetherTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
