package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ExposureDarkColorScheme = darkColorScheme(
    primary = ApertureGold,
    onPrimary = ObsidianBg,
    primaryContainer = PanelSurfaceVariant,
    onPrimaryContainer = ApertureGold,
    secondary = CoolCyan,
    onSecondary = ObsidianBg,
    secondaryContainer = PanelElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = WarmHighlight,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = PanelElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = PanelElevated,
    surfaceContainerHigh = PanelSurfaceVariant,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder,
    error = ErrorRed,
    onError = ObsidianBg
)

val ExposureShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ExposureTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ExposureDarkColorScheme,
        typography = ExposureTypography,
        shapes = ExposureShapes,
        content = content
    )
}
