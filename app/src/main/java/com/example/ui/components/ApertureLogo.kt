package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.TextPrimary
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Original geometric 6-blade camera aperture mark for Exposure.
 */
@Composable
fun ApertureLogoMark(
    modifier: Modifier = Modifier,
    irisOpening: Float = 0.42f, // 0.18 (closed) .. 0.48 (open)
    rotationDegrees: Float = 0f,
    ringAlpha: Float = 0.25f
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = min(size.width, size.height) * 0.46f
        val innerR = radius * irisOpening.coerceIn(0.15f, 0.52f)

        drawCircle(
            color = TextPrimary.copy(alpha = ringAlpha),
            radius = radius * 1.04f,
            center = Offset(cx, cy),
            style = Stroke(width = radius * 0.055f)
        )

        rotate(degrees = rotationDegrees, pivot = Offset(cx, cy)) {
            for (i in 0 until 6) {
                val a0 = Math.toRadians((i * 60 - 10).toDouble())
                val a1 = Math.toRadians((i * 60 + 42).toDouble())
                val aInner0 = Math.toRadians((i * 60 + 18).toDouble())
                val aInner1 = Math.toRadians((i * 60 + 62).toDouble())

                val path = Path().apply {
                    moveTo(cx + (radius * cos(a0)).toFloat(), cy + (radius * sin(a0)).toFloat())
                    lineTo(cx + (radius * cos(a1)).toFloat(), cy + (radius * sin(a1)).toFloat())
                    lineTo(cx + (innerR * cos(aInner1)).toFloat(), cy + (innerR * sin(aInner1)).toFloat())
                    lineTo(cx + (innerR * cos(aInner0)).toFloat(), cy + (innerR * sin(aInner0)).toFloat())
                    close()
                }
                val color = if (i % 2 == 0) ApertureGold else Color(0xFFD6DBE4)
                drawPath(path = path, color = color)
            }
        }
    }
}
