package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.engine.HistogramData
import com.example.ui.theme.RetroTheme
import kotlin.math.max

@Composable
fun HistogramOverlay(
    data: HistogramData?,
    modifier: Modifier = Modifier
) {
    if (data == null) return
    val c = RetroTheme.colors
    Box(
        modifier = modifier
            .width(126.dp)
            .height(50.dp)
            .background(c.photoBg.copy(alpha = 0.84f), RoundedCornerShape(8.dp))
            .border(1.dp, c.hi.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(5.dp)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val bins = data.luma.size
            if (bins < 2) return@Canvas

            var peak = 1
            for (i in 1 until bins - 1) {
                peak = max(peak, data.luma[i])
                peak = max(peak, data.red[i])
                peak = max(peak, data.green[i])
                peak = max(peak, data.blue[i])
            }
            val peakF = peak.toFloat()

            fun buildPath(values: IntArray): Path {
                val path = Path()
                path.moveTo(0f, size.height)
                for (i in 0 until bins) {
                    val x = (i.toFloat() / (bins - 1)) * size.width
                    val norm = (values[i] / peakF).coerceIn(0f, 1f)
                    val y = size.height - norm * size.height
                    path.lineTo(x, y)
                }
                path.lineTo(size.width, size.height)
                path.close()
                return path
            }

            drawPath(buildPath(data.red), color = Color(0xFFFF6B5B).copy(alpha = 0.38f))
            drawPath(buildPath(data.green), color = Color(0xFF66D19E).copy(alpha = 0.36f))
            drawPath(buildPath(data.blue), color = Color(0xFF6AAAF7).copy(alpha = 0.38f))
            drawPath(
                path = buildPath(data.luma),
                color = Color(0xFFEEE9DF).copy(alpha = 0.72f),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
    }
}
