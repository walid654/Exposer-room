package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import com.example.ui.theme.RetroTheme

/**
 * Exposure geometric aperture mark styled for the Exposure Retro UI.
 */
@Composable
fun ApertureLogoMark(
    modifier: Modifier = Modifier,
    irisOpening: Float = 0.42f,
    rotationDegrees: Float = 0f,
    ringAlpha: Float = 1f
) {
    val c = RetroTheme.colors
    RetroApertureIcon(
        modifier = modifier.rotate(rotationDegrees),
        strokeColor = c.darkroomLogo.copy(alpha = ringAlpha.coerceIn(0.2f, 1f)),
        innerFillColor = c.darkroomBottom
    )
}
