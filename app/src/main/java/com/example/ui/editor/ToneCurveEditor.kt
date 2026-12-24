package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.CurvePoint
import com.example.domain.model.ToneCurveParams
import com.example.engine.CurveLutGenerator
import com.example.ui.components.RetroAmberButton
import com.example.ui.i18n.str
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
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
    val c = RetroTheme.colors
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
        else -> Color(0xFFEEE9DF)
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
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    0 to Color(0xFFEEE9DF),
                    1 to Color(0xFFEF5350),
                    2 to Color(0xFF66BB6A),
                    3 to Color(0xFF42A5F5)
                ).forEach { (idx, dotColor) ->
                    val selected = selectedChannel == idx
                    Surface(
                        onClick = { selectedChannel = idx },
                        shape = CircleShape,
                        color = if (selected) dotColor.copy(alpha = 0.25f) else c.inset,
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) c.accentLed else c.edge
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .background(dotColor, CircleShape)
                                    .border(0.6.dp, Color.Black.copy(alpha = 0.25f), CircleShape)
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (curve.isModified) {
                    TextButton(onClick = onResetCurve) {
                        Text(
                            text = str(R.string.reset_action).uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = c.accentOrange
                        )
                    }
                }
                RetroAmberButton(
                    onClick = onDone,
                    minHeight = 36.dp,
                    contentPaddingHorizontal = 14.dp,
                    testTag = "curve_done_button"
                ) {
                    Text(
                        text = str(R.string.done).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.amberInk
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(c.photoBg)
                .border(1.dp, c.edge, RoundedCornerShape(10.dp))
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

                for (i in 0..4) {
                    val x = w * (i / 4f)
                    val y = h * (i / 4f)
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.16f), Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                }
                drawLine(Color.White.copy(alpha = 0.30f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1.dp.toPx())

                val lut = CurveLutGenerator.evaluateCurve(activePoints)
                val path = Path()
                for (i in 0 until 256 step 4) {
                    val px = (i / 255f) * w
                    val py = (1f - lut[i]) * h
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.lineTo(w, (1f - lut[255]) * h)
                drawPath(path, color = channelColor, style = Stroke(width = 2.4.dp.toPx()))

                activePoints.forEachIndexed { idx, pt ->
                    val center = Offset(pt.x * w, (1f - pt.y) * h)
                    drawCircle(c.photoBg, radius = 7.dp.toPx(), center = center)
                    drawCircle(
                        color = if (idx == draggingIdx) c.accentLed else channelColor,
                        radius = 5.5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }
            }
        }
    }
}
