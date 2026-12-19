package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VoxDarkColorScheme = darkColorScheme(
    primary = ElectricTeal,
    onPrimary = OnTealDark,
    primaryContainer = TealContainer,
    onPrimaryContainer = ElectricTealGlow,
    secondary = AmberGuide,
    onSecondary = ObsidianBg,
    secondaryContainer = AmberContainer,
    onSecondaryContainer = AmberGuide,
    tertiary = SkyInfo,
    onTertiary = ObsidianBg,
    tertiaryContainer = SkyContainer,
    onTertiaryContainer = SkyInfo,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = GraphiteCard,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = GraphiteCard,
    surfaceContainerHigh = GraphiteElevated,
    surfaceContainerHighest = GraphiteStroke,
    outline = GraphiteStroke,
    outlineVariant = GraphiteElevated,
    error = CoralAlert,
    onError = ObsidianBg,
    errorContainer = CoralContainer,
    onErrorContainer = CoralAlert,
)

val VoxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun VoxPilotTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = VoxDarkColorScheme,
        typography = VoxTypography,
        shapes = VoxShapes,
        content = content,
    )
}
