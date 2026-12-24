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
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import kotlin.math.max

@Composable
fun HistogramOverlay(
    data: HistogramData?,
    modifier: Modifier = Modifier
) {
    if (data == null) return
    Box(
        modifier = modifier
            .width(136.dp)
            .height(54.dp)
            .background(ObsidianBg.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
            .border(1.dp, HairlineBorder.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val bins = data.luma.size
            if (bins < 2) return@Canvas

            // Ignore extreme 0 and max bin spikes slightly for smooth normalization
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

            drawPath(buildPath(data.red), color = Color(0xFFFF5252).copy(alpha = 0.34f))
            drawPath(buildPath(data.green), color = Color(0xFF4ADE80).copy(alpha = 0.34f))
            drawPath(buildPath(data.blue), color = Color(0xFF60A5FA).copy(alpha = 0.34f))
            drawPath(
                path = buildPath(data.luma),
                color = Color.White.copy(alpha = 0.55f),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
    }
}
