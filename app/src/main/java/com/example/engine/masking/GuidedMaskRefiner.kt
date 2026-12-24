package com.example.engine.masking

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min

/**
 * Fast O(N) Guided Image Filter + S-curve edge snapping.
 * Snaps coarse AI / saliency confidence masks onto sharp RGB image boundaries
 * so Subject and Background selections align cleanly without halo or bleed.
 */
object GuidedMaskRefiner {

    fun refine(
        guideBitmap: Bitmap,
        rawMask: FloatArray,
        radius: Int = 6,
        eps: Float = 0.004f,
        edgeShift: Float = 0f // -1..+1 contract/expand bias
    ): FloatArray {
        val w = guideBitmap.width
        val h = guideBitmap.height
        val n = w * h
        if (rawMask.size != n || w <= 2 || h <= 2) return rawMask

        val pixels = IntArray(n)
        guideBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val guide = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            guide[i] = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
        }

        val guideSq = FloatArray(n) { guide[it] * guide[it] }
        val guideP = FloatArray(n) { guide[it] * rawMask[it] }

        val meanI = boxFilter(guide, w, h, radius)
        val meanP = boxFilter(rawMask, w, h, radius)
        val corrI = boxFilter(guideSq, w, h, radius)
        val corrIP = boxFilter(guideP, w, h, radius)

        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val varI = corrI[i] - meanI[i] * meanI[i]
            val covIP = corrIP[i] - meanI[i] * meanP[i]
            val ai = covIP / (varI + eps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanI[i]
        }

        val meanA = boxFilter(a, w, h, radius)
        val meanB = boxFilter(b, w, h, radius)

        val out = FloatArray(n)
        val shift = edgeShift * 0.25f
        val lo = (0.28f - shift).coerceIn(0.05f, 0.70f)
        val hi = (0.72f - shift).coerceIn(lo + 0.08f, 0.96f)

        for (i in 0 until n) {
            val q = (meanA[i] * guide[i] + meanB[i]).coerceIn(0f, 1f)
            // Crisp S-curve tightening to eliminate semi-transparent bleed while keeping smooth anti-aliased edges
            val t = ((q - lo) / (hi - lo)).coerceIn(0f, 1f)
            out[i] = t * t * (3f - 2f * t)
        }
        return out
    }

    /**
     * Soft alpha-matting variant of Guided Filter designed specifically for Lens Blur around hair.
     * Preserves partial alpha coverage (0.15..0.85) on hair tips so background blur never forms a hard halo
     * or cuts off curly hair strands.
     */
    fun refineSoftHair(
        guideBitmap: Bitmap,
        rawMask: FloatArray,
        radius: Int = 8,
        eps: Float = 0.0018f
    ): FloatArray {
        val w = guideBitmap.width
        val h = guideBitmap.height
        val n = w * h
        if (rawMask.size != n || w <= 2 || h <= 2) return rawMask

        val pixels = IntArray(n)
        guideBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val guide = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            guide[i] = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
        }

        val guideSq = FloatArray(n) { guide[it] * guide[it] }
        val guideP = FloatArray(n) { guide[it] * rawMask[it] }

        val meanI = boxFilter(guide, w, h, radius)
        val meanP = boxFilter(rawMask, w, h, radius)
        val corrI = boxFilter(guideSq, w, h, radius)
        val corrIP = boxFilter(guideP, w, h, radius)

        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val varI = corrI[i] - meanI[i] * meanI[i]
            val covIP = corrIP[i] - meanI[i] * meanP[i]
            val ai = covIP / (varI + eps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanI[i]
        }

        val meanA = boxFilter(a, w, h, radius)
        val meanB = boxFilter(b, w, h, radius)

        val out = FloatArray(n)
        for (i in 0 until n) {
            val q = (meanA[i] * guide[i] + meanB[i]).coerceIn(0f, 1f)
            // Keep solid interior (q > 0.82 -> 1.0) and clean exterior (q < 0.08 -> 0.0) while keeping wide soft alpha in hair fringe
            val mapped = ((q - 0.08f) / 0.74f).coerceIn(0f, 1f)
            out[i] = mapped * mapped * (3f - 2f * mapped)
        }
        return out
    }

    /**
     * Edge-preserving Guided Image Filter for depth maps (no harsh binary S-curve),
     * keeping smooth depth gradients across planes while snapping depth edges cleanly
     * onto hair/object boundaries so bokeh never produces halos.
     */
    fun refineDepthWithRgb(
        guideBitmap: Bitmap,
        rawDepth: FloatArray,
        radius: Int = 6,
        eps: Float = 0.0025f
    ): FloatArray {
        val w = guideBitmap.width
        val h = guideBitmap.height
        val n = w * h
        if (rawDepth.size != n || w <= 2 || h <= 2) return rawDepth

        val pixels = IntArray(n)
        guideBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val guide = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            guide[i] = (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
        }

        val guideSq = FloatArray(n) { guide[it] * guide[it] }
        val guideP = FloatArray(n) { guide[it] * rawDepth[it] }

        val meanI = boxFilter(guide, w, h, radius)
        val meanP = boxFilter(rawDepth, w, h, radius)
        val corrI = boxFilter(guideSq, w, h, radius)
        val corrIP = boxFilter(guideP, w, h, radius)

        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val varI = corrI[i] - meanI[i] * meanI[i]
            val covIP = corrIP[i] - meanI[i] * meanP[i]
            val ai = covIP / (varI + eps)
            a[i] = ai
            b[i] = meanP[i] - ai * meanI[i]
        }

        val meanA = boxFilter(a, w, h, radius)
        val meanB = boxFilter(b, w, h, radius)

        val out = FloatArray(n)
        for (i in 0 until n) {
            out[i] = (meanA[i] * guide[i] + meanB[i]).coerceIn(0f, 1f)
        }
        return out
    }

    private fun boxFilter(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val integral = DoubleArray((w + 1) * (h + 1))
        val stride = w + 1
        for (y in 0 until h) {
            var rowSum = 0.0
            val srcRow = y * w
            val dstRow = (y + 1) * stride
            val prevRow = y * stride
            for (x in 0 until w) {
                rowSum += src[srcRow + x]
                integral[dstRow + x + 1] = integral[prevRow + x + 1] + rowSum
            }
        }

        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r)
            val y1 = min(h - 1, y + r)
            val topOff = y0 * stride
            val botOff = (y1 + 1) * stride
            val outRow = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - r)
                val x1 = min(w - 1, x + r)
                val count = ((x1 - x0 + 1) * (y1 - y0 + 1)).toDouble()
                val sum = integral[botOff + x1 + 1] -
                    integral[topOff + x1 + 1] -
                    integral[botOff + x0] +
                    integral[topOff + x0]
                out[outRow + x] = (sum / count).toFloat()
            }
        }
        return out
    }
}
