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
    secondary = CyanGlow,
    onSecondary = ObsidianBlack,
    secondaryContainer = ElevatedPanel,
    onSecondaryContainer = TextPrimary,
    tertiary = SignalGreen,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepSlate,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedPanel,
    onSurfaceVariant = TextSecondary,
    outline = CardBorder,
    outlineVariant = SilverBorder,
    error = SignalRed,
    onError = TextPrimary
)

// Tight architectural radii — machined studio hardware, never puffy pills
val BassForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp),
    small = RoundedCornerShape(5.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(14.dp)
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
