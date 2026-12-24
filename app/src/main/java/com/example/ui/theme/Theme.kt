package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalRetroColors = staticCompositionLocalOf { LightRetroColors }
val LocalRetroLanguage = staticCompositionLocalOf { "en" }

object RetroTheme {
    val colors: RetroColors
        @Composable
        @ReadOnlyComposable
        get() = LocalRetroColors.current
}

private val ExposureLightColorScheme = lightColorScheme(
    primary = LightRetroColors.accentOrange,
    onPrimary = LightRetroColors.amberInk,
    primaryContainer = LightRetroColors.goldTop,
    onPrimaryContainer = LightRetroColors.goldInk,
    secondary = LightRetroColors.amberBottom,
    onSecondary = LightRetroColors.amberInk,
    secondaryContainer = LightRetroColors.inset,
    onSecondaryContainer = LightRetroColors.ink,
    background = LightRetroColors.bgTop,
    onBackground = LightRetroColors.ink,
    surface = LightRetroColors.panel,
    onSurface = LightRetroColors.ink,
    surfaceVariant = LightRetroColors.inset,
    onSurfaceVariant = LightRetroColors.muted,
    outline = LightRetroColors.edge,
    outlineVariant = LightRetroColors.dock,
    error = LightRetroColors.danger,
    onError = LightRetroColors.hi
)

private val ExposureDarkColorScheme = darkColorScheme(
    primary = DarkRetroColors.accentOrange,
    onPrimary = DarkRetroColors.amberInk,
    primaryContainer = DarkRetroColors.goldTop,
    onPrimaryContainer = DarkRetroColors.goldInk,
    secondary = DarkRetroColors.amberBottom,
    onSecondary = DarkRetroColors.amberInk,
    secondaryContainer = DarkRetroColors.inset,
    onSecondaryContainer = DarkRetroColors.ink,
    background = DarkRetroColors.bgTop,
    onBackground = DarkRetroColors.ink,
    surface = DarkRetroColors.panel,
    onSurface = DarkRetroColors.ink,
    surfaceVariant = DarkRetroColors.inset,
    onSurfaceVariant = DarkRetroColors.muted,
    outline = DarkRetroColors.edge,
    outlineVariant = DarkRetroColors.dock,
    error = DarkRetroColors.danger,
    onError = DarkRetroColors.ink
)

val ExposureShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun ExposureTheme(
    darkTheme: Boolean = false,
    languageCode: String = "en",
    content: @Composable () -> Unit
) {
    val retroColors = if (darkTheme) DarkRetroColors else LightRetroColors
    val colorScheme = if (darkTheme) ExposureDarkColorScheme else ExposureLightColorScheme
    val typography = buildExposureTypography(languageCode)

    CompositionLocalProvider(
        LocalRetroColors provides retroColors,
        LocalRetroLanguage provides languageCode
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = ExposureShapes,
            content = content
        )
    }
}
