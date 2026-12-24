package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.CurvePoint
import com.example.domain.model.ToneCurveParams
import com.example.engine.CurveLutGenerator
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun ToneCurveEditor(
    curve: ToneCurveParams,
    onUpdateCurveLive: (ToneCurveParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetCurve: () -> Unit,
    onDone: () -> Unit
) {
    var selectedChannel by remember { mutableIntStateOf(0) } // 0=RGB, 1=R, 2=G, 3=B
    val activePoints = when (selectedChannel) {
        1 -> curve.red
        2 -> curve.green
        3 -> curve.blue
        else -> curve.rgb
    }
    val channelColor = when (selectedChannel) {
        1 -> Color(0xFFEF5350)
        2 -> Color(0xFF66BB6A)
        3 -> Color(0xFF42A5F5)
        else -> Color.White
    }

    val latestCurve by rememberUpdatedState(curve)
    val latestChannel by rememberUpdatedState(selectedChannel)
    var draggingIdx by remember { mutableIntStateOf(-1) }

    fun updateActivePoints(pts: List<CurvePoint>) {
        val sorted = pts.sortedBy { it.x }
        val next = when (latestChannel) {
            1 -> latestCurve.copy(red = sorted)
            2 -> latestCurve.copy(green = sorted)
            3 -> latestCurve.copy(blue = sorted)
            else -> latestCurve.copy(rgb = sorted)
        }
        onUpdateCurveLive(next)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    0 to Color.White,
                    1 to Color(0xFFEF5350),
                    2 to Color(0xFF66BB6A),
                    3 to Color(0xFF42A5F5)
                ).forEach { (idx, dotColor) ->
                    val selected = selectedChannel == idx
                    Surface(
                        onClick = { selectedChannel = idx },
                        shape = CircleShape,
                        color = if (selected) dotColor.copy(alpha = 0.24f) else PanelElevated,
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) dotColor else HairlineBorder),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .background(dotColor, CircleShape)
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (curve.isModified) {
                    TextButton(onClick = onResetCurve) {
                        Text(str(R.string.reset_action), color = TextSecondary)
                    }
                }
                Surface(
                    onClick = onDone,
                    shape = RoundedCornerShape(10.dp),
                    color = ApertureGold,
                    modifier = Modifier.testTag("curve_done_button")
                ) {
                    Text(
                        text = str(R.string.done),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(ObsidianBg, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val pts = when (latestChannel) {
                                    1 -> latestCurve.red
                                    2 -> latestCurve.green
                                    3 -> latestCurve.blue
                                    else -> latestCurve.rgb
                                }
                                val hitIdx = pts.indexOfFirst { p ->
                                    hypot(p.x * w - tap.x, (1f - p.y) * h - tap.y) < 28.dp.toPx()
                                }
                                if (hitIdx > 0 && hitIdx < pts.lastIndex) {
                                    updateActivePoints(pts.filterIndexed { i, _ -> i != hitIdx })
                                    onChangeFinished()
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val pts = when (latestChannel) {
                                    1 -> latestCurve.red
                                    2 -> latestCurve.green
                                    3 -> latestCurve.blue
                                    else -> latestCurve.rgb
                                }.toMutableList()

                                val hitIdx = pts.indexOfFirst { p ->
                                    hypot(p.x * w - start.x, (1f - p.y) * h - start.y) < 26.dp.toPx()
                                }
                                if (hitIdx >= 0) {
                                    draggingIdx = hitIdx
                                } else if (pts.size < 8) {
                                    val nx = (start.x / w).coerceIn(0.03f, 0.97f)
                                    val ny = (1f - start.y / h).coerceIn(0f, 1f)
                                    pts.add(CurvePoint(nx, ny))
                                    val sorted = pts.sortedBy { it.x }
                                    draggingIdx = sorted.indexOfFirst { abs(it.x - nx) < 0.001f }
                                    updateActivePoints(sorted)
                                }
                            },
                            onDrag = { change, _ ->
                                val idx = draggingIdx
                                if (idx < 0) return@detectDragGestures
                                change.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val pts = when (latestChannel) {
                                    1 -> latestCurve.red
                                    2 -> latestCurve.green
                                    3 -> latestCurve.blue
                                    else -> latestCurve.rgb
                                }.toMutableList()
                                if (idx !in pts.indices) return@detectDragGestures

                                val nxRaw = (change.position.x / w).coerceIn(0f, 1f)
                                val ny = (1f - change.position.y / h).coerceIn(0f, 1f)
                                val nx = when (idx) {
                                    0 -> nxRaw.coerceAtMost((pts.getOrNull(1)?.x ?: 1f) - 0.03f).coerceAtLeast(0f)
                                    pts.lastIndex -> nxRaw.coerceAtLeast((pts.getOrNull(idx - 1)?.x ?: 0f) + 0.03f).coerceAtMost(1f)
                                    else -> {
                                        val minX = pts[idx - 1].x + 0.03f
                                        val maxX = pts[idx + 1].x - 0.03f
                                        nxRaw.coerceIn(minX, maxX)
                                    }
                                }
                                pts[idx] = CurvePoint(nx, ny)
                                updateActivePoints(pts)
                            },
                            onDragEnd = {
                                draggingIdx = -1
                                onChangeFinished()
                            },
                            onDragCancel = {
                                draggingIdx = -1
                                onChangeFinished()
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height

                // 4x4 grid
                for (i in 0..4) {
                    val x = w * (i / 4f)
                    val y = h * (i / 4f)
                    drawLine(HairlineBorder.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                    drawLine(HairlineBorder.copy(alpha = 0.6f), Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                }
                // Diagonal reference
                drawLine(TextMuted.copy(alpha = 0.35f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1.dp.toPx())

                // Spline path
                val lut = CurveLutGenerator.evaluateCurve(activePoints)
                val path = Path()
                for (i in 0 until 256 step 4) {
                    val px = (i / 255f) * w
                    val py = (1f - lut[i]) * h
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.lineTo(w, (1f - lut[255]) * h)
                drawPath(path, color = channelColor, style = Stroke(width = 2.4.dp.toPx()))

                // Nodes
                activePoints.forEachIndexed { idx, pt ->
                    val center = Offset(pt.x * w, (1f - pt.y) * h)
                    drawCircle(ObsidianBg, radius = 7.dp.toPx(), center = center)
                    drawCircle(
                        color = if (idx == draggingIdx) ApertureGold else channelColor,
                        radius = 5.5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }
    }
}
