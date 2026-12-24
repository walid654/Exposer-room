package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.EditParams
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class HistogramData(
    val red: IntArray,
    val green: IntArray,
    val blue: IntArray,
    val luma: IntArray
)

object HistogramCalculator {

    private const val BINS = 64

    /**
     * Computes a fast 64-bin RGB + Luminance histogram on a small proxy sample
     * using identical math to the 32-bit float GLSL shader.
     */
    fun compute(sampleBitmap: Bitmap?, params: EditParams): HistogramData? {
        if (sampleBitmap == null || sampleBitmap.isRecycled) return null
        val w = sampleBitmap.width
        val h = sampleBitmap.height
        if (w <= 0 || h <= 0) return null

        val pixels = IntArray(w * h)
        sampleBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val rBins = IntArray(BINS)
        val gBins = IntArray(BINS)
        val bBins = IntArray(BINS)
        val lBins = IntArray(BINS)

        val temp = params.temperature / 100f
        val tint = params.tint / 100f
        val rGain = exp(temp * 0.34f + tint * 0.14f)
        val gGain = exp(-tint * 0.24f)
        val bGain = exp(-temp * 0.36f + tint * 0.14f)
        val wbLuma = max(0.001f, 0.2126f * rGain + 0.7152f * gGain + 0.0722f * bGain)
        val rg = rGain / wbLuma
        val gg = gGain / wbLuma
        val bg = bGain / wbLuma

        val expMul = 2f.pow(params.exposure)
        val contrast = params.contrast / 100f
        val hi = params.highlights / 100f
        val sh = params.shadows / 100f
        val wh = params.whites / 100f
        val bl = params.blacks / 100f
        val vib = params.vibrance / 100f
        val sat = params.saturation / 100f

        val startX = (params.cropLeft * w).toInt().coerceIn(0, w - 1)
        val endX = (params.cropRight * w).toInt().coerceIn(startX + 1, w)
        val startY = (params.cropTop * h).toInt().coerceIn(0, h - 1)
        val endY = (params.cropBottom * h).toInt().coerceIn(startY + 1, h)

        for (y in startY until endY) {
            val rowOffset = y * w
            for (x in startX until endX) {
                val px = pixels[rowOffset + x]
                var r = srgbToLinear(Color.red(px) / 255f) * rg * expMul
                var g = srgbToLinear(Color.green(px) / 255f) * gg * expMul
                var b = srgbToLinear(Color.blue(px) / 255f) * bg * expMul

                if (r > 0.85f) r /= (1f + (r - 0.85f) * 0.35f)
                if (g > 0.85f) g /= (1f + (g - 0.85f) * 0.35f)
                if (b > 0.85f) b /= (1f + (b - 0.85f) * 0.35f)

                var cr = linearToSrgb(r)
                var cg = linearToSrgb(g)
                var cb = linearToSrgb(b)

                val luma = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
                val delta = hi * 0.34f * smoothstep(0.35f, 0.95f, luma) +
                    sh * 0.38f * (1f - smoothstep(0.05f, 0.65f, luma)) +
                    wh * 0.28f * smoothstep(0.65f, 1.0f, luma) +
                    bl * 0.28f * (1f - smoothstep(0.0f, 0.35f, luma))

                val targetLuma = (luma + delta).coerceIn(0f, 1f)
                if (luma > 0.0005f) {
                    val sc = targetLuma / luma
                    val d = targetLuma - luma
                    cr = (cr * sc * 0.78f + (cr + d) * 0.22f).coerceIn(0f, 1f)
                    cg = (cg * sc * 0.78f + (cg + d) * 0.22f).coerceIn(0f, 1f)
                    cb = (cb * sc * 0.78f + (cb + d) * 0.22f).coerceIn(0f, 1f)
                } else {
                    cr = targetLuma
                    cg = targetLuma
                    cb = targetLuma
                }

                if (contrast >= 0f) {
                    val t = contrast * 0.85f
                    cr = lerp(cr, cr * cr * (3f - 2f * cr), t)
                    cg = lerp(cg, cg * cg * (3f - 2f * cg), t)
                    cb = lerp(cb, cb * cb * (3f - 2f * cb), t)
                } else {
                    val t = -contrast * 0.55f
                    cr = lerp(cr, 0.5f, t)
                    cg = lerp(cg, 0.5f, t)
                    cb = lerp(cb, 0.5f, t)
                }

                val l1 = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
                val maxC = max(cr, max(cg, cb))
                val minC = min(cr, min(cg, cb))
                val vibAmount = vib * (1f - (maxC - minC)) * 0.90f
                val vibFactor = 1f + vibAmount
                cr = lerp(l1, cr, vibFactor).coerceIn(0f, 1f)
                cg = lerp(l1, cg, vibFactor).coerceIn(0f, 1f)
                cb = lerp(l1, cb, vibFactor).coerceIn(0f, 1f)

                val l2 = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
                val satFactor = 1f + sat
                cr = lerp(l2, cr, satFactor).coerceIn(0f, 1f)
                cg = lerp(l2, cg, satFactor).coerceIn(0f, 1f)
                cb = lerp(l2, cb, satFactor).coerceIn(0f, 1f)

                val lumOut = (0.2126f * cr + 0.7152f * cg + 0.0722f * cb).coerceIn(0f, 1f)
                rBins[(cr * (BINS - 1)).toInt()]++
                gBins[(cg * (BINS - 1)).toInt()]++
                bBins[(cb * (BINS - 1)).toInt()]++
                lBins[(lumOut * (BINS - 1)).toInt()]++
            }
        }

        return HistogramData(rBins, gBins, bBins, lBins)
    }

    /**
     * Computes Temperature (-100..100) and Tint (-100..100) from a sampled neutral pixel RGB.
     */
    fun computeWhiteBalanceFromRgb(rByte: Int, gByte: Int, bByte: Int): Pair<Float, Float> {
        val r = max(0.01f, srgbToLinear(rByte / 255f))
        val g = max(0.01f, srgbToLinear(gByte / 255f))
        val b = max(0.01f, srgbToLinear(bByte / 255f))

        // We want r * exp(temp*0.34 + tint*0.14) == g * exp(-tint*0.24) == b * exp(-temp*0.36 + tint*0.14)
        // Solving log ratio:
        // ln(b/r) = 0.70 * temp  => temp = ln(b/r) / 0.70
        val temp = (ln(b / r) / 0.70f * 100f).coerceIn(-100f, 100f)
        // avg(ln(r), ln(b)) -> gGain/rbGain = exp(-0.38 * tint)
        val avgRB = (ln(r) + ln(b)) * 0.5f
        val tint = ((ln(g) - avgRB) / 0.38f * 100f).coerceIn(-100f, 100f)
        return temp to tint
    }

    private fun srgbToLinear(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun linearToSrgb(c: Float): Float {
        val cl = max(0f, c)
        val out = if (cl <= 0.0031308f) cl * 12.92f else 1.055f * cl.pow(1f / 2.4f) - 0.055f
        return out.coerceIn(0f, 1f)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
