package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.domain.model.CropAspectRatio
import com.example.domain.model.EditParams
import com.example.engine.ExposureGLRenderer
import com.example.ui.theme.ApertureGold
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class CropHandle {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT,
    LEFT, RIGHT, TOP, BOTTOM, MOVE
}

@Composable
fun CropOverlay(
    editParams: EditParams,
    quadBounds: ExposureGLRenderer.QuadBounds,
    rotatedImageAspect: Float,
    onCropChangeLive: (Float, Float, Float, Float) -> Unit,
    onCropChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestParams by rememberUpdatedState(editParams)
    val latestQuad by rememberUpdatedState(quadBounds)
    val latestAspect by rememberUpdatedState(rotatedImageAspect)
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val imgL = q.left * w
                        val imgT = q.top * h
                        val imgW = ((q.right - q.left) * w).coerceAtLeast(1f)
                        val imgH = ((q.bottom - q.top) * h).coerceAtLeast(1f)

                        val p = latestParams
                        val cl = imgL + p.cropLeft * imgW
                        val ct = imgT + p.cropTop * imgH
                        val cr = imgL + p.cropRight * imgW
                        val cb = imgT + p.cropBottom * imgH

                        val tol = 44.dp.toPx()
                        activeHandle = when {
                            hypot(start.x - cl, start.y - ct) <= tol -> CropHandle.TOP_LEFT
                            hypot(start.x - cr, start.y - ct) <= tol -> CropHandle.TOP_RIGHT
                            hypot(start.x - cl, start.y - cb) <= tol -> CropHandle.BOTTOM_LEFT
                            hypot(start.x - cr, start.y - cb) <= tol -> CropHandle.BOTTOM_RIGHT
                            abs(start.x - cl) <= tol && start.y in ct..cb -> CropHandle.LEFT
                            abs(start.x - cr) <= tol && start.y in ct..cb -> CropHandle.RIGHT
                            abs(start.y - ct) <= tol && start.x in cl..cr -> CropHandle.TOP
                            abs(start.y - cb) <= tol && start.x in cl..cr -> CropHandle.BOTTOM
                            start.x in cl..cr && start.y in ct..cb -> CropHandle.MOVE
                            else -> null
                        }
                    },
                    onDrag = { change, dragAmount ->
                        val handle = activeHandle ?: return@detectDragGestures
                        change.consume()

                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val imgW = ((q.right - q.left) * w).coerceAtLeast(1f)
                        val imgH = ((q.bottom - q.top) * h).coerceAtLeast(1f)

                        val dx = dragAmount.x / imgW
                        val dy = dragAmount.y / imgH
                        val p = latestParams
                        val minSpan = 0.08f

                        var l = p.cropLeft
                        var t = p.cropTop
                        var r = p.cropRight
                        var b = p.cropBottom

                        when (handle) {
                            CropHandle.MOVE -> {
                                val cw = r - l
                                val ch = b - t
                                l = (l + dx).coerceIn(0f, 1f - cw)
                                t = (t + dy).coerceIn(0f, 1f - ch)
                                r = l + cw
                                b = t + ch
                            }
                            CropHandle.LEFT -> l = (l + dx).coerceIn(0f, r - minSpan)
                            CropHandle.RIGHT -> r = (r + dx).coerceIn(l + minSpan, 1f)
                            CropHandle.TOP -> t = (t + dy).coerceIn(0f, b - minSpan)
                            CropHandle.BOTTOM -> b = (b + dy).coerceIn(t + minSpan, 1f)
                            CropHandle.TOP_LEFT -> {
                                l = (l + dx).coerceIn(0f, r - minSpan)
                                t = (t + dy).coerceIn(0f, b - minSpan)
                            }
                            CropHandle.TOP_RIGHT -> {
                                r = (r + dx).coerceIn(l + minSpan, 1f)
                                t = (t + dy).coerceIn(0f, b - minSpan)
                            }
                            CropHandle.BOTTOM_LEFT -> {
                                l = (l + dx).coerceIn(0f, r - minSpan)
                                b = (b + dy).coerceIn(t + minSpan, 1f)
                            }
                            CropHandle.BOTTOM_RIGHT -> {
                                r = (r + dx).coerceIn(l + minSpan, 1f)
                                b = (b + dy).coerceIn(t + minSpan, 1f)
                            }
                        }

                        // Enforce locked aspect ratio if preset is active (except FREE)
                        val lockedRatio = when (p.aspectRatioPreset) {
                            CropAspectRatio.FREE -> null
                            CropAspectRatio.ORIGINAL -> latestAspect
                            else -> p.aspectRatioPreset.ratio
                        }
                        if (lockedRatio != null && handle != CropHandle.MOVE) {
                            // normRatio = (r - l) * imgAspect / (b - t) => b - t = (r - l) * imgAspect / lockedRatio
                            val targetNormRatio = lockedRatio / max(0.05f, latestAspect)
                            val curW = (r - l).coerceAtLeast(minSpan)
                            val curH = (b - t).coerceAtLeast(minSpan)
                            when (handle) {
                                CropHandle.LEFT, CropHandle.RIGHT -> {
                                    val newH = (curW / targetNormRatio).coerceIn(minSpan, 1f)
                                    val cy = (t + b) * 0.5f
                                    t = (cy - newH * 0.5f).coerceIn(0f, 1f - newH)
                                    b = t + newH
                                    val maxW = (b - t) * targetNormRatio
                                    if (handle == CropHandle.LEFT) l = r - min(curW, maxW) else r = l + min(curW, maxW)
                                }
                                CropHandle.TOP, CropHandle.BOTTOM -> {
                                    val newW = (curH * targetNormRatio).coerceIn(minSpan, 1f)
                                    val cx = (l + r) * 0.5f
                                    l = (cx - newW * 0.5f).coerceIn(0f, 1f - newW)
                                    r = l + newW
                                    val maxH = (r - l) / targetNormRatio
                                    if (handle == CropHandle.TOP) t = b - min(curH, maxH) else b = t + min(curH, maxH)
                                }
                                else -> {
                                    val newH = (curW / targetNormRatio)
                                    if (handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT) {
                                        t = (b - newH).coerceAtLeast(0f)
                                    } else {
                                        b = (t + newH).coerceAtMost(1f)
                                    }
                                    val clampedH = (b - t).coerceAtLeast(minSpan)
                                    val clampedW = (clampedH * targetNormRatio).coerceIn(minSpan, 1f)
                                    if (handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT) {
                                        l = (r - clampedW).coerceAtLeast(0f)
                                    } else {
                                        r = (l + clampedW).coerceAtMost(1f)
                                    }
                                }
                            }
                        }

                        onCropChangeLive(l, t, r, b)
                    },
                    onDragEnd = {
                        activeHandle = null
                        onCropChangeFinished()
                    },
                    onDragCancel = {
                        activeHandle = null
                        onCropChangeFinished()
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val imgL = quadBounds.left * w
        val imgT = quadBounds.top * h
        val imgW = (quadBounds.right - quadBounds.left) * w
        val imgH = (quadBounds.bottom - quadBounds.top) * h

        val cl = imgL + editParams.cropLeft * imgW
        val ct = imgT + editParams.cropTop * imgH
        val cr = imgL + editParams.cropRight * imgW
        val cb = imgT + editParams.cropBottom * imgH
        val cw = (cr - cl).coerceAtLeast(1f)
        val ch = (cb - ct).coerceAtLeast(1f)

        // Dimmed outside scrim (retro warm dark scrim rgba(30,24,16,.55))
        val scrim = Color(0x8C1E1810)
        drawRect(scrim, topLeft = Offset.Zero, size = Size(w, ct))
        drawRect(scrim, topLeft = Offset(0f, cb), size = Size(w, h - cb))
        drawRect(scrim, topLeft = Offset(0f, ct), size = Size(cl, ch))
        drawRect(scrim, topLeft = Offset(cr, ct), size = Size(w - cr, ch))

        // Rule of thirds grid
        val gridColor = Color.White.copy(alpha = 0.55f)
        val gridStroke = 1.dp.toPx()
        for (i in 1..2) {
            val gx = cl + cw * (i / 3f)
            val gy = ct + ch * (i / 3f)
            drawLine(gridColor, Offset(gx, ct), Offset(gx, cb), strokeWidth = gridStroke)
            drawLine(gridColor, Offset(cl, gy), Offset(cr, gy), strokeWidth = gridStroke)
        }

        // Outer border
        drawRect(
            color = Color.White.copy(alpha = 0.92f),
            topLeft = Offset(cl, ct),
            size = Size(cw, ch),
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Corner L-brackets
        val bracketLen = min(22.dp.toPx(), min(cw, ch) * 0.3f)
        val bracketStroke = 3.5.dp.toPx()
        val bracketColor = Color(0xFFF5901E)

        fun drawCorner(x: Float, y: Float, dx: Float, dy: Float) {
            val path = Path().apply {
                moveTo(x + dx * bracketLen, y)
                lineTo(x, y)
                lineTo(x, y + dy * bracketLen)
            }
            drawPath(path, color = bracketColor, style = Stroke(width = bracketStroke))
        }

        drawCorner(cl, ct, 1f, 1f)
        drawCorner(cr, ct, -1f, 1f)
        drawCorner(cl, cb, 1f, -1f)
        drawCorner(cr, cb, -1f, -1f)
    }
}
