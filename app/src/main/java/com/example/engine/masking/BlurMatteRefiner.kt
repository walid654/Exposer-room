package com.example.engine.masking

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.BlurRefineBrushMode
import com.example.domain.model.BlurRefineStroke
import com.example.domain.model.BrushPoint
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deterministic CPU rasterizer for manual "Refine edge" brush strokes (Add, Erase, Feather)
 * applied identically to the Portrait Lens Blur guide bitmap (R=matte, G=depth, B=hasDepth)
 * in both live Preview and full-res Export.
 */
object BlurMatteRefiner {

    fun applyRefineStrokes(
        baseGuide: Bitmap,
        strokes: List<BlurRefineStroke>,
        focalDepth: Float
    ): Bitmap {
        if (strokes.isEmpty()) return baseGuide
        val out = baseGuide.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)

        for (stroke in strokes) {
            applyStrokeToPixels(pixels, w, h, stroke, focalDepth)
        }

        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    fun applyStrokeSegmentInPlace(
        bitmap: Bitmap,
        prevPoint: BrushPoint?,
        newPoint: BrushPoint,
        mode: BlurRefineBrushMode,
        size: Float,
        feather: Float,
        focalDepth: Float
    ) {
        val points = if (prevPoint != null) listOf(prevPoint, newPoint) else listOf(newPoint)
        val w = bitmap.width
        val h = bitmap.height
        val minDim = min(w, h).toFloat()
        val radiusPx = max(2f, size * minDim)
        val pad = ceil(radiusPx).toInt() + 6

        val minX = points.minOf { (it.x * (w - 1)).toInt() } - pad
        val maxX = points.maxOf { (it.x * (w - 1)).toInt() } + pad
        val minY = points.minOf { (it.y * (h - 1)).toInt() } - pad
        val maxY = points.maxOf { (it.y * (h - 1)).toInt() } + pad

        val bx0 = minX.coerceIn(0, w - 1)
        val by0 = minY.coerceIn(0, h - 1)
        val bx1 = maxX.coerceIn(bx0, w - 1)
        val by1 = maxY.coerceIn(by0, h - 1)
        val rw = bx1 - bx0 + 1
        val rh = by1 - by0 + 1
        if (rw <= 0 || rh <= 0) return

        val sub = IntArray(rw * rh)
        bitmap.getPixels(sub, 0, rw, bx0, by0, rw, rh)
        applySegmentToRegion(
            pixels = sub,
            regionW = rw,
            regionH = rh,
            originX = bx0,
            originY = by0,
            fullW = w,
            fullH = h,
            points = points,
            mode = mode,
            size = size,
            feather = feather,
            focalDepth = focalDepth
        )
        bitmap.setPixels(sub, 0, rw, bx0, by0, rw, rh)
    }

    /**
     * Deterministic preview helper for full active stroke replay against a snapshot captured at stroke start.
     * Guarantees live preview is 100% bit-exact with Export for all modes including FEATHER.
     */
    fun applyStrokeFromStartInPlace(
        startSnapshot: Bitmap,
        destBitmap: Bitmap,
        points: List<BrushPoint>,
        mode: BlurRefineBrushMode,
        size: Float,
        feather: Float,
        focalDepth: Float
    ) {
        if (points.isEmpty()) return
        val w = destBitmap.width
        val h = destBitmap.height
        val minDim = min(w, h).toFloat()
        val radiusPx = max(2f, size * minDim)
        val pad = ceil(radiusPx).toInt() + 12

        val bx0 = (points.minOf { (it.x * (w - 1)).toInt() } - pad).coerceIn(0, w - 1)
        val by0 = (points.minOf { (it.y * (h - 1)).toInt() } - pad).coerceIn(0, h - 1)
        val bx1 = (points.maxOf { (it.x * (w - 1)).toInt() } + pad).coerceIn(bx0, w - 1)
        val by1 = (points.maxOf { (it.y * (h - 1)).toInt() } + pad).coerceIn(by0, h - 1)
        val rw = bx1 - bx0 + 1
        val rh = by1 - by0 + 1
        if (rw <= 0 || rh <= 0) return

        val sub = IntArray(rw * rh)
        startSnapshot.getPixels(sub, 0, rw, bx0, by0, rw, rh)
        applySegmentToRegion(
            pixels = sub,
            regionW = rw,
            regionH = rh,
            originX = bx0,
            originY = by0,
            fullW = w,
            fullH = h,
            points = points,
            mode = mode,
            size = size,
            feather = feather,
            focalDepth = focalDepth
        )
        destBitmap.setPixels(sub, 0, rw, bx0, by0, rw, rh)
    }

    private fun applyStrokeToPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        stroke: BlurRefineStroke,
        focalDepth: Float
    ) {
        if (stroke.points.isEmpty()) return
        applySegmentToRegion(
            pixels = pixels,
            regionW = w,
            regionH = h,
            originX = 0,
            originY = 0,
            fullW = w,
            fullH = h,
            points = stroke.points,
            mode = stroke.mode,
            size = stroke.size,
            feather = stroke.feather,
            focalDepth = focalDepth
        )
    }

    private fun applySegmentToRegion(
        pixels: IntArray,
        regionW: Int,
        regionH: Int,
        originX: Int,
        originY: Int,
        fullW: Int,
        fullH: Int,
        points: List<BrushPoint>,
        mode: BlurRefineBrushMode,
        size: Float,
        feather: Float,
        focalDepth: Float
    ) {
        val minDim = min(fullW, fullH).toFloat()
        val radiusPx = max(2f, size * minDim)
        val f = feather.coerceIn(0.05f, 1f)
        val innerR = radiusPx * (1f - f).coerceIn(0f, 0.92f)
        val featherSpan = max(1f, radiusPx - innerR)
        val focalByte = (focalDepth.coerceIn(0.05f, 0.98f) * 255f).roundToInt()

        // Snapshot matte R channel when feathering so box/Gaussian smoothing doesn't smear in scan order
        val srcRed = if (mode == BlurRefineBrushMode.FEATHER) {
            IntArray(pixels.size) { Color.red(pixels[it]) }
        } else null
        val blurRad = max(2, (radiusPx * 0.28f * (0.35f + 0.65f * f)).roundToInt().coerceIn(2, 10))

        val dabMap = FloatArray(regionW * regionH)
        for (i in points.indices) {
            val p0 = points[i]
            val p1 = if (i + 1 < points.size) points[i + 1] else p0
            val x0 = p0.x * (fullW - 1)
            val y0 = p0.y * (fullH - 1)
            val x1 = p1.x * (fullW - 1)
            val y1 = p1.y * (fullH - 1)

            val segLen = hypot(x1 - x0, y1 - y0)
            val steps = max(1, ceil(segLen / max(1f, radiusPx * 0.25f)).toInt())
            for (s in 0..steps) {
                val t = if (steps == 0) 0f else s.toFloat() / steps
                val cx = x0 + (x1 - x0) * t - originX
                val cy = y0 + (y1 - y0) * t - originY

                val sx0 = floor(cx - radiusPx).toInt().coerceIn(0, regionW - 1)
                val sx1 = ceil(cx + radiusPx).toInt().coerceIn(0, regionW - 1)
                val sy0 = floor(cy - radiusPx).toInt().coerceIn(0, regionH - 1)
                val sy1 = ceil(cy + radiusPx).toInt().coerceIn(0, regionH - 1)

                for (py in sy0..sy1) {
                    val dy = py - cy
                    for (px in sx0..sx1) {
                        val dx = px - cx
                        val dist = hypot(dx, dy)
                        if (dist <= radiusPx) {
                            val wFalloff = if (dist <= innerR) {
                                1f
                            } else {
                                val u = ((radiusPx - dist) / featherSpan).coerceIn(0f, 1f)
                                u * u * (3f - 2f * u)
                            }
                            val idx = py * regionW + px
                            if (wFalloff > dabMap[idx]) {
                                dabMap[idx] = wFalloff
                            }
                        }
                    }
                }
            }
        }

        for (y in 0 until regionH) {
            for (x in 0 until regionW) {
                val idx = y * regionW + x
                val wDab = dabMap[idx]
                if (wDab <= 0.001f) continue

                val pxVal = pixels[idx]
                val curR = Color.red(pxVal) / 255f
                val curG = Color.green(pxVal)
                val curB = Color.blue(pxVal)

                when (mode) {
                    BlurRefineBrushMode.ADD -> {
                        val nextR = max(curR, wDab).coerceIn(0f, 1f)
                        val rByte = (nextR * 255f).roundToInt()
                        val gByte = (curG + ((focalByte - curG) * wDab).roundToInt()).coerceIn(0, 255)
                        pixels[idx] = Color.argb(255, rByte, gByte, curB)
                    }

                    BlurRefineBrushMode.ERASE -> {
                        val nextR = min(curR, 1f - wDab).coerceIn(0f, 1f)
                        val rByte = (nextR * 255f).roundToInt()
                        pixels[idx] = Color.argb(255, rByte, curG, curB)
                    }

                    BlurRefineBrushMode.FEATHER -> {
                        val src = srcRed!!
                        var sum = 0f
                        var wSum = 0f
                        val step = max(1, blurRad / 2)
                        val sigma2 = 2f * (blurRad * 0.65f) * (blurRad * 0.65f)
                        for (oy in -2..2) {
                            val sy = (y + oy * step).coerceIn(0, regionH - 1)
                            for (ox in -2..2) {
                                val sx = (x + ox * step).coerceIn(0, regionW - 1)
                                val d2 = (oy * step) * (oy * step) + (ox * step) * (ox * step)
                                val gw = exp(-d2 / max(1f, sigma2))
                                sum += (src[sy * regionW + sx] / 255f) * gw
                                wSum += gw
                            }
                        }
                        val smoothed = (sum / max(1e-5f, wSum)).coerceIn(0f, 1f)
                        val nextR = curR + (smoothed - curR) * wDab
                        val rByte = (nextR * 255f).roundToInt()
                        pixels[idx] = Color.argb(255, rByte, curG, curB)
                    }
                }
            }
        }
    }
}
