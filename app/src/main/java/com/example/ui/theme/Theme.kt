package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BassForgeDarkColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = ObsidianBlack,
    primaryContainer = ElectricBlueDim,
    onPrimaryContainer = TextPrimary,
    secondary = CyanAccent,
    onSecondary = ObsidianBlack,
    secondaryContainer = ElevatedPanel,
    onSecondaryContainer = CyanAccent,
    tertiary = CyanGlow,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepSlate,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedPanel,
    onSurfaceVariant = TextSecondary,
    outline = CardBorder,
    outlineVariant = TextMuted,
    error = SignalRed,
    onError = TextPrimary
)

val BassForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BassForgeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BassForgeDarkColorScheme,
        typography = BassForgeTypography,
        shapes = BassForgeShapes,
        content = content
    )
}
