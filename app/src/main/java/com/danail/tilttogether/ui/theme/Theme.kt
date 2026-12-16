package com.danail.tilttogether.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = NeonGreen,
    onPrimary = NeonBackground,
    secondary = NeonPurple,
    onSecondary = NeonBackground,
    tertiary = NeonYellow,
    background = NeonBackground,
    onBackground = NeonText,
    surface = NeonSurface,
    onSurface = NeonText,
    surfaceVariant = NeonSurfaceBright,
    onSurfaceVariant = NeonMutedText,
    surfaceContainer = NeonSurface,
    surfaceContainerHigh = NeonSurfaceBright,
    surfaceContainerHighest = NeonSurfaceBright,
    primaryContainer = Color(0xFF14443F),
    onPrimaryContainer = NeonGreen,
    secondaryContainer = Color(0xFF403671),
    onSecondaryContainer = NeonText,
    outline = Color(0xFF8682A9),
    outlineVariant = NeonStroke,
    error = NeonDanger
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
