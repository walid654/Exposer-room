package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.domain.model.MaskComponent
import com.example.domain.model.MaskToolType
import com.example.engine.ExposureGLRenderer
import com.example.ui.theme.ApertureGold
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private enum class GradHandle {
    START, END, CENTER, RADIAL_RX, RADIAL_RY
}

@Composable
fun MaskCanvasOverlay(
    component: MaskComponent?,
    quadBounds: ExposureGLRenderer.QuadBounds,
    brushSize: Float,
    brushIsEraser: Boolean,
    viewportToOriented: (Float, Float) -> Pair<Float, Float>,
    orientedToViewport: (Float, Float) -> Pair<Float, Float>,
    onUpdateComponentLive: ((MaskComponent) -> MaskComponent) -> Unit,
    onChangeFinished: () -> Unit,
    onBrushStart: (Float, Float) -> Unit,
    onBrushMove: (Float, Float) -> Unit,
    onBrushEnd: () -> Unit,
    onPickColorAt: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    if (component == null) return

    val latestComp by rememberUpdatedState(component)
    val latestQuad by rememberUpdatedState(quadBounds)
    var activeHandle by remember { mutableStateOf<GradHandle?>(null) }
    var brushPointerPos by remember { mutableStateOf<Offset?>(null) }

    val pointerMod = when (component.type) {
        MaskToolType.BRUSH -> {
            Modifier.pointerInput(component.id) {
                detectDragGestures(
                    onDragStart = { pos ->
                        brushPointerPos = pos
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val nx = ((pos.x / w) - q.left) / max(0.01f, q.right - q.left)
                        val ny = ((pos.y / h) - q.top) / max(0.01f, q.bottom - q.top)
                        onBrushStart(nx, ny)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        brushPointerPos = pos
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val nx = ((pos.x / w) - q.left) / max(0.01f, q.right - q.left)
                        val ny = ((pos.y / h) - q.top) / max(0.01f, q.bottom - q.top)
                        onBrushMove(nx, ny)
                    },
                    onDragEnd = {
                        brushPointerPos = null
                        onBrushEnd()
                    },
                    onDragCancel = {
                        brushPointerPos = null
                        onBrushEnd()
                    }
                )
            }
        }

        MaskToolType.COLOR_RANGE -> {
            Modifier.pointerInput(component.id) {
                detectTapGestures { pos ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val q = latestQuad
                    val nx = ((pos.x / w) - q.left) / max(0.01f, q.right - q.left)
                    val ny = ((pos.y / h) - q.top) / max(0.01f, q.bottom - q.top)
                    if (nx in 0f..1f && ny in 0f..1f) {
                        onPickColorAt(nx, ny)
                    }
                }
            }
        }

        MaskToolType.LINEAR_GRADIENT, MaskToolType.RADIAL_GRADIENT -> {
            Modifier.pointerInput(component.id) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val imgL = q.left * w
                        val imgT = q.top * h
                        val imgW = ((q.right - q.left) * w).coerceAtLeast(1f)
                        val imgH = ((q.bottom - q.top) * h).coerceAtLeast(1f)
                        val c = latestComp
                        val tol = 36.dp.toPx()

                        if (c.type == MaskToolType.LINEAR_GRADIENT) {
                            val (svx, svy) = orientedToViewport(c.linearStartX, c.linearStartY)
                            val (evx, evy) = orientedToViewport(c.linearEndX, c.linearEndY)
                            val sx = imgL + svx * imgW
                            val sy = imgT + svy * imgH
                            val ex = imgL + evx * imgW
                            val ey = imgT + evy * imgH
                            val mx = (sx + ex) * 0.5f
                            val my = (sy + ey) * 0.5f
                            activeHandle = when {
                                hypot(start.x - sx, start.y - sy) <= tol -> GradHandle.START
                                hypot(start.x - ex, start.y - ey) <= tol -> GradHandle.END
                                hypot(start.x - mx, start.y - my) <= tol * 1.3f -> GradHandle.CENTER
                                else -> null
                            }
                        } else {
                            val (cvx, cvy) = orientedToViewport(c.radialCenterX, c.radialCenterY)
                            val cx = imgL + cvx * imgW
                            val cy = imgT + cvy * imgH
                            val rxPx = c.radialRadiusX * imgW
                            val ryPx = c.radialRadiusY * imgH
                            activeHandle = when {
                                hypot(start.x - (cx + rxPx), start.y - cy) <= tol -> GradHandle.RADIAL_RX
                                hypot(start.x - cx, start.y - (cy + ryPx)) <= tol -> GradHandle.RADIAL_RY
                                hypot(start.x - cx, start.y - cy) <= max(tol, min(rxPx, ryPx) * 0.55f) -> GradHandle.CENTER
                                else -> null
                            }
                        }
                    },
                    onDrag = { change, dragAmount ->
                        val hdl = activeHandle ?: return@detectDragGestures
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val imgL = q.left * w
                        val imgT = q.top * h
                        val imgW = ((q.right - q.left) * w).coerceAtLeast(1f)
                        val imgH = ((q.bottom - q.top) * h).coerceAtLeast(1f)

                        val nx = ((change.position.x - imgL) / imgW).coerceIn(0f, 1f)
                        val ny = ((change.position.y - imgT) / imgH).coerceIn(0f, 1f)
                        val (ox, oy) = viewportToOriented(nx, ny)
                        val dx = dragAmount.x / imgW
                        val dy = dragAmount.y / imgH

                        val c = latestComp
                        if (c.type == MaskToolType.LINEAR_GRADIENT) {
                            when (hdl) {
                                GradHandle.START -> onUpdateComponentLive {
                                    it.copy(linearStartX = ox, linearStartY = oy)
                                }
                                GradHandle.END -> onUpdateComponentLive {
                                    it.copy(linearEndX = ox, linearEndY = oy)
                                }
                                GradHandle.CENTER -> onUpdateComponentLive {
                                    it.copy(
                                        linearStartX = (it.linearStartX + dx).coerceIn(0f, 1f),
                                        linearStartY = (it.linearStartY + dy).coerceIn(0f, 1f),
                                        linearEndX = (it.linearEndX + dx).coerceIn(0f, 1f),
                                        linearEndY = (it.linearEndY + dy).coerceIn(0f, 1f)
                                    )
                                }
                                else -> Unit
                            }
                        } else {
                            when (hdl) {
                                GradHandle.CENTER -> onUpdateComponentLive {
                                    it.copy(radialCenterX = ox, radialCenterY = oy)
                                }
                                GradHandle.RADIAL_RX -> onUpdateComponentLive {
                                    it.copy(radialRadiusX = abs(ox - it.radialCenterX).coerceIn(0.05f, 0.95f))
                                }
                                GradHandle.RADIAL_RY -> onUpdateComponentLive {
                                    it.copy(radialRadiusY = abs(oy - it.radialCenterY).coerceIn(0.05f, 0.95f))
                                }
                                else -> Unit
                            }
                        }
                    },
                    onDragEnd = {
                        activeHandle = null
                        onChangeFinished()
                    },
                    onDragCancel = {
                        activeHandle = null
                        onChangeFinished()
                    }
                )
            }
        }

        else -> Modifier
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(pointerMod)
    ) {
        val w = size.width
        val h = size.height
        val imgL = quadBounds.left * w
        val imgT = quadBounds.top * h
        val imgW = (quadBounds.right - quadBounds.left) * w
        val imgH = (quadBounds.bottom - quadBounds.top) * h
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)

        when (component.type) {
            MaskToolType.LINEAR_GRADIENT -> {
                val (svx, svy) = orientedToViewport(component.linearStartX, component.linearStartY)
                val (evx, evy) = orientedToViewport(component.linearEndX, component.linearEndY)
                val sx = imgL + svx * imgW
                val sy = imgT + svy * imgH
                val ex = imgL + evx * imgW
                val ey = imgT + evy * imgH
                val mx = (sx + ex) * 0.5f
                val my = (sy + ey) * 0.5f

                val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                val perpX = (-sin(angle) * max(w, h)).toFloat()
                val perpY = (cos(angle) * max(w, h)).toFloat()

                // Start line, center line, end line
                drawLine(Color.White.copy(alpha = 0.8f), Offset(sx - perpX, sy - perpY), Offset(sx + perpX, sy + perpY), strokeWidth = 1.5.dp.toPx())
                drawLine(Color(0xFFF5901E).copy(alpha = 0.7f), Offset(mx - perpX, my - perpY), Offset(mx + perpX, my + perpY), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)
                drawLine(Color.White.copy(alpha = 0.55f), Offset(ex - perpX, ey - perpY), Offset(ex + perpX, ey + perpY), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)

                drawLine(Color(0xFFF5901E), Offset(sx, sy), Offset(ex, ey), strokeWidth = 1.8.dp.toPx())

                // Handles
                drawCircle(Color.Black.copy(alpha = 0.55f), 11.dp.toPx(), Offset(sx, sy))
                drawCircle(Color(0xFFF5901E), 8.dp.toPx(), Offset(sx, sy))
                drawCircle(Color.White, 6.dp.toPx(), Offset(mx, my))
                drawCircle(Color.Black.copy(alpha = 0.55f), 11.dp.toPx(), Offset(ex, ey))
                drawCircle(Color.White, 8.dp.toPx(), Offset(ex, ey))
            }

            MaskToolType.RADIAL_GRADIENT -> {
                val (cvx, cvy) = orientedToViewport(component.radialCenterX, component.radialCenterY)
                val cx = imgL + cvx * imgW
                val cy = imgT + cvy * imgH
                val rx = component.radialRadiusX * imgW
                val ry = component.radialRadiusY * imgH

                drawOval(
                    color = Color(0xFFF5901E),
                    topLeft = Offset(cx - rx, cy - ry),
                    size = Size(rx * 2f, ry * 2f),
                    style = Stroke(width = 1.8.dp.toPx())
                )

                val innerScale = (1f - component.radialFeather).coerceIn(0.05f, 0.95f)
                drawOval(
                    color = Color.White.copy(alpha = 0.65f),
                    topLeft = Offset(cx - rx * innerScale, cy - ry * innerScale),
                    size = Size(rx * 2f * innerScale, ry * 2f * innerScale),
                    style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash)
                )

                // Center, rx, ry handles
                drawCircle(Color(0xFFF5901E), 8.dp.toPx(), Offset(cx, cy))
                drawCircle(Color.White, 7.dp.toPx(), Offset(cx + rx, cy))
                drawCircle(Color.White, 7.dp.toPx(), Offset(cx, cy + ry))
            }

            MaskToolType.BRUSH -> {
                val pos = brushPointerPos
                if (pos != null) {
                    val radiusPx = (brushSize * min(imgW, imgH)).coerceAtLeast(10f)
                    drawCircle(
                        color = if (brushIsEraser) Color.White else Color(0xFFF5901E),
                        radius = radiusPx,
                        center = pos,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            else -> Unit
        }
    }
}
