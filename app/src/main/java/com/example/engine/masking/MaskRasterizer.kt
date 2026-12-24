package com.example.engine.masking

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.example.domain.model.EditMask
import com.example.domain.model.MaskCombineOp
import com.example.domain.model.MaskComponent
import com.example.domain.model.MaskToolType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Composites up to 6 active EditMasks into two RGB-packed Bitmaps (3 masks per texture, alpha = 255
 * to avoid Android premultiplied-alpha corruption in GLUtils.texImage2D).
 */
class MaskRasterizer {

    data class PackedMasks(
        val tex0: Bitmap, // R=mask0, G=mask1, B=mask2, A=255
        val tex1: Bitmap, // R=mask3, G=mask4, B=mask5, A=255
        val activeCount: Int
    )

    private val cachedAiMasks = HashMap<String, FloatArray>()

    fun clearCache() {
        cachedAiMasks.clear()
    }

    fun rasterizeAll(
        proxyBitmap: Bitmap?,
        masks: List<EditMask>,
        workMaxEdge: Int = 512
    ): PackedMasks? {
        if (proxyBitmap == null || proxyBitmap.isRecycled || masks.isEmpty()) return null

        val w: Int
        val h: Int
        if (proxyBitmap.width >= proxyBitmap.height) {
            w = min(workMaxEdge, proxyBitmap.width)
            h = max(1, (proxyBitmap.height * (w.toFloat() / proxyBitmap.width)).roundToInt())
        } else {
            h = min(workMaxEdge, proxyBitmap.height)
            w = max(1, (proxyBitmap.width * (h.toFloat() / proxyBitmap.height)).roundToInt())
        }

        val workGuide = Bitmap.createScaledBitmap(proxyBitmap, w, h, true)
        val guidePixels = IntArray(w * h)
        workGuide.getPixels(guidePixels, 0, w, 0, 0, w, h)
        workGuide.recycle()

        val activeMasks = masks.take(6)
        val buffers = Array(6) { FloatArray(w * h) }

        for (mIdx in activeMasks.indices) {
            val mask = activeMasks[mIdx]
            if (!mask.visible || mask.components.isEmpty()) continue
            val acc = buffers[mIdx]

            for (cIdx in mask.components.indices) {
                val comp = mask.components[cIdx]
                val compAlpha = rasterizeComponent(comp, guidePixels, w, h)
                if (comp.inverted) {
                    for (i in compAlpha.indices) compAlpha[i] = 1f - compAlpha[i]
                }

                if (cIdx == 0) {
                    System.arraycopy(compAlpha, 0, acc, 0, acc.size)
                } else {
                    when (comp.operation) {
                        MaskCombineOp.ADD -> {
                            for (i in acc.indices) acc[i] = max(acc[i], compAlpha[i])
                        }
                        MaskCombineOp.SUBTRACT -> {
                            for (i in acc.indices) acc[i] = (acc[i] * (1f - compAlpha[i])).coerceIn(0f, 1f)
                        }
                        MaskCombineOp.INTERSECT -> {
                            for (i in acc.indices) acc[i] = min(acc[i], compAlpha[i])
                        }
                    }
                }
            }

            if (mask.inverted) {
                for (i in acc.indices) acc[i] = 1f - acc[i]
            }
        }

        val tex0Pixels = IntArray(w * h)
        val tex1Pixels = IntArray(w * h)
        for (i in 0 until w * h) {
            val m0 = (buffers[0][i].coerceIn(0f, 1f) * 255f).roundToInt()
            val m1 = (buffers[1][i].coerceIn(0f, 1f) * 255f).roundToInt()
            val m2 = (buffers[2][i].coerceIn(0f, 1f) * 255f).roundToInt()
            val m3 = (buffers[3][i].coerceIn(0f, 1f) * 255f).roundToInt()
            val m4 = (buffers[4][i].coerceIn(0f, 1f) * 255f).roundToInt()
            val m5 = (buffers[5][i].coerceIn(0f, 1f) * 255f).roundToInt()
            tex0Pixels[i] = Color.argb(255, m0, m1, m2)
            tex1Pixels[i] = Color.argb(255, m3, m4, m5)
        }

        val tex0 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(tex0Pixels, 0, w, 0, 0, w, h)
        }
        val tex1 = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(tex1Pixels, 0, w, 0, 0, w, h)
        }
        return PackedMasks(tex0, tex1, activeMasks.size)
    }

    private fun rasterizeComponent(
        comp: MaskComponent,
        guidePixels: IntArray,
        w: Int,
        h: Int
    ): FloatArray {
        return when (comp.type) {
            MaskToolType.PEOPLE,
            MaskToolType.SELECT_SUBJECT,
            MaskToolType.SELECT_SKY,
            MaskToolType.SELECT_BACKGROUND -> rasterizeAiMask(comp, w, h)

            MaskToolType.BRUSH -> rasterizeBrush(comp, w, h)
            MaskToolType.LINEAR_GRADIENT -> rasterizeLinearGradient(comp, w, h)
            MaskToolType.RADIAL_GRADIENT -> rasterizeRadialGradient(comp, w, h)
            MaskToolType.COLOR_RANGE -> rasterizeColorRange(comp, guidePixels, w, h)
            MaskToolType.LUMINANCE_RANGE -> rasterizeLuminanceRange(comp, guidePixels, w, h)
        }
    }

    private fun rasterizeAiMask(comp: MaskComponent, w: Int, h: Int): FloatArray {
        val path = comp.cachedMaskPath ?: return FloatArray(w * h)
        val cacheKey = "${path}_${w}x${h}"
        val base = cachedAiMasks[cacheKey] ?: run {
            val bmp = BitmapFactory.decodeFile(path) ?: return FloatArray(w * h)
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            val px = IntArray(w * h)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            FloatArray(w * h) { Color.red(px[it]) / 255f }.also {
                cachedAiMasks[cacheKey] = it
            }
        }

        if (abs(comp.aiRefineFeather) < 0.01f) return base.copyOf()
        val shift = comp.aiRefineFeather * 0.32f
        return FloatArray(base.size) { i ->
            (base[i] + shift).coerceIn(0f, 1f)
        }
    }

    private fun rasterizeBrush(comp: MaskComponent, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        val minDim = min(w, h).toFloat()
        for (stroke in comp.brushStrokes) {
            if (stroke.points.isEmpty()) continue
            val radiusPx = (stroke.size * minDim).coerceAtLeast(3f)
            val innerR = radiusPx * (1f - stroke.feather.coerceIn(0.05f, 0.98f))
            val flow = stroke.flow.coerceIn(0.05f, 1f)
            val r2 = radiusPx * radiusPx

            // Walk polyline segments with small step for smooth continuous brush stroke
            for (pIdx in stroke.points.indices) {
                val p0 = stroke.points[pIdx]
                val p1 = if (pIdx + 1 < stroke.points.size) stroke.points[pIdx + 1] else p0
                val x0 = p0.x * w
                val y0 = p0.y * h
                val x1 = p1.x * w
                val y1 = p1.y * h
                val segLen = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat()
                val steps = max(1, (segLen / max(1f, radiusPx * 0.25f)).roundToInt())

                for (s in 0..steps) {
                    val t = if (steps == 0) 0f else s.toFloat() / steps
                    val cx = x0 + (x1 - x0) * t
                    val cy = y0 + (y1 - y0) * t
                    val minX = max(0, (cx - radiusPx).toInt())
                    val maxX = min(w - 1, (cx + radiusPx).toInt())
                    val minY = max(0, (cy - radiusPx).toInt())
                    val maxY = min(h - 1, (cy + radiusPx).toInt())

                    for (y in minY..maxY) {
                        val dy = y - cy
                        val row = y * w
                        for (x in minX..maxX) {
                            val dx = x - cx
                            val d2 = dx * dx + dy * dy
                            if (d2 <= r2) {
                                val d = sqrt(d2)
                                val falloff = if (d <= innerR) {
                                    1f
                                } else {
                                    val u = ((d - innerR) / max(0.001f, radiusPx - innerR)).coerceIn(0f, 1f)
                                    val smooth = 1f - u * u * (3f - 2f * u)
                                    smooth
                                }
                                val strength = falloff * flow
                                val idx = row + x
                                if (stroke.isEraser) {
                                    out[idx] = (out[idx] * (1f - strength)).coerceIn(0f, 1f)
                                } else {
                                    out[idx] = max(out[idx], strength)
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun rasterizeLinearGradient(comp: MaskComponent, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        val x0 = comp.linearStartX
        val y0 = comp.linearStartY
        val x1 = comp.linearEndX
        val y1 = comp.linearEndY
        val vx = x1 - x0
        val vy = y1 - y0
        val lenSq = max(0.0001f, vx * vx + vy * vy)

        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val row = y * w
            for (x in 0 until w) {
                val nx = x.toFloat() / max(1, w - 1)
                val t = (((nx - x0) * vx + (ny - y0) * vy) / lenSq).coerceIn(0f, 1f)
                // 1.0 at start (x0,y0) tapering smoothly to 0.0 at end (x1,y1)
                val u = 1f - t
                out[row + x] = u * u * (3f - 2f * u)
            }
        }
        return out
    }

    private fun rasterizeRadialGradient(comp: MaskComponent, w: Int, h: Int): FloatArray {
        val out = FloatArray(w * h)
        val cx = comp.radialCenterX
        val cy = comp.radialCenterY
        val rx = max(0.02f, comp.radialRadiusX)
        val ry = max(0.02f, comp.radialRadiusY)
        val feather = comp.radialFeather.coerceIn(0.02f, 1.0f)
        val inner = (1f - feather).coerceIn(0f, 0.98f)

        for (y in 0 until h) {
            val ny = y.toFloat() / max(1, h - 1)
            val dy = (ny - cy) / ry
            val row = y * w
            for (x in 0 until w) {
                val nx = x.toFloat() / max(1, w - 1)
                val dx = (nx - cx) / rx
                val d = sqrt(dx * dx + dy * dy)
                out[row + x] = when {
                    d <= inner -> 1f
                    d >= 1f -> 0f
                    else -> {
                        val u = (d - inner) / (1f - inner)
                        1f - u * u * (3f - 2f * u)
                    }
                }
            }
        }
        return out
    }

    private fun rasterizeColorRange(
        comp: MaskComponent,
        guidePixels: IntArray,
        w: Int,
        h: Int
    ): FloatArray {
        val out = FloatArray(w * h)
        if (!comp.colorSampled) return out

        val sr = comp.colorSampleR
        val sg = comp.colorSampleG
        val sb = comp.colorSampleB
        val tol = (comp.colorTolerance * 0.65f).coerceIn(0.03f, 0.75f)
        val edge = tol * 0.45f

        for (i in guidePixels.indices) {
            val px = guidePixels[i]
            val r = Color.red(px) / 255f
            val g = Color.green(px) / 255f
            val b = Color.blue(px) / 255f
            // Perceptually weighted color distance
            val dr = r - sr
            val dg = g - sg
            val db = b - sb
            val dist = sqrt(0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db)
            out[i] = when {
                dist <= tol - edge -> 1f
                dist >= tol + edge -> 0f
                else -> {
                    val u = (dist - (tol - edge)) / max(0.001f, 2f * edge)
                    1f - u * u * (3f - 2f * u)
                }
            }
        }
        return out
    }

    private fun rasterizeLuminanceRange(
        comp: MaskComponent,
        guidePixels: IntArray,
        w: Int,
        h: Int
    ): FloatArray {
        val out = FloatArray(w * h)
        val lo = min(comp.lumaMin, comp.lumaMax)
        val hi = max(comp.lumaMin, comp.lumaMax)
        val falloff = comp.lumaFalloff.coerceIn(0.01f, 0.45f)

        for (i in guidePixels.indices) {
            val px = guidePixels[i]
            val luma = (0.2126f * Color.red(px) + 0.7152f * Color.green(px) + 0.0722f * Color.blue(px)) / 255f
            val lowRamp = smoothstep(lo - falloff, lo + 0.005f, luma)
            val highRamp = 1f - smoothstep(hi - 0.005f, hi + falloff, luma)
            out[i] = (lowRamp * highRamp).coerceIn(0f, 1f)
        }
        return out
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / max(0.0001f, e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
