package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.EditParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Analyzes image tonal distribution, color balance, and dominant horizon gradients
 * to compute natural, non-clipped Auto Tone and Auto Geometry parameters.
 */
object AutoEnhanceEngine {

    suspend fun computeAutoTone(bitmap: Bitmap, current: EditParams): EditParams = withContext(Dispatchers.Default) {
        val sample = Bitmap.createScaledBitmap(bitmap, min(160, bitmap.width), min(160, bitmap.height), true)
        val w = sample.width
        val h = sample.height
        val px = IntArray(w * h)
        sample.getPixels(px, 0, w, 0, 0, w, h)
        if (sample !== bitmap) sample.recycle()

        val lumaHist = IntArray(256)
        var sumLuma = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var satSum = 0.0

        for (c in px) {
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val l = (0.2126 * r + 0.7152 * g + 0.0722 * b).roundToInt().coerceIn(0, 255)
            lumaHist[l]++
            sumLuma += l / 255.0
            sumR += r
            sumG += g
            sumB += b
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            satSum += (mx - mn) / 255.0
        }

        val n = px.size.coerceAtLeast(1)
        val meanLuma = (sumLuma / n).toFloat()
        val p02 = percentileBin(lumaHist, n, 0.02f) / 255f
        val p98 = percentileBin(lumaHist, n, 0.98f) / 255f
        val highRatio = countRange(lumaHist, 225, 255).toFloat() / n
        val shadowRatio = countRange(lumaHist, 0, 35).toFloat() / n

        // Target midtone luminance ~0.48 with conservative EV clamping
        val expEv = if (meanLuma > 0.04f) {
            (ln(0.48f / meanLuma) / ln(2f) * 0.65f).coerceIn(-1.25f, 1.35f)
        } else 0.75f

        val dynamicRange = (p98 - p02).coerceIn(0.15f, 1f)
        val contrastDelta = ((0.76f - dynamicRange) * 55f).coerceIn(-18f, 32f)
        val highlightsDelta = if (highRatio > 0.08f) (-highRatio * 140f).coerceIn(-55f, -10f) else (-12f)
        val shadowsDelta = if (shadowRatio > 0.10f) (shadowRatio * 130f).coerceIn(12f, 52f) else 18f
        val whitesDelta = ((0.96f - p98) * 110f).coerceIn(-25f, 32f)
        val blacksDelta = ((0.03f - p02) * 120f).coerceIn(-28f, 20f)

        val avgSat = (satSum / n).toFloat()
        val vibranceDelta = ((0.34f - avgSat) * 70f).coerceIn(6f, 28f)

        // Subtle gray-world WB nudge (kept very gentle so intentional warm/cool lighting stays natural)
        val avgR = (sumR / n).toFloat().coerceAtLeast(1f)
        val avgG = (sumG / n).toFloat().coerceAtLeast(1f)
        val avgB = (sumB / n).toFloat().coerceAtLeast(1f)
        val tempCorrection = (((avgB - avgR) / 255f) * 32f).coerceIn(-14f, 14f)
        val tintCorrection = ((((avgR + avgB) * 0.5f - avgG) / 255f) * 24f).coerceIn(-10f, 10f)

        current.copy(
            exposure = (expEv * 100f).roundToInt() / 100f,
            contrast = contrastDelta.roundToInt().toFloat(),
            highlights = highlightsDelta.roundToInt().toFloat(),
            shadows = shadowsDelta.roundToInt().toFloat(),
            whites = whitesDelta.roundToInt().toFloat(),
            blacks = blacksDelta.roundToInt().toFloat(),
            vibrance = vibranceDelta.roundToInt().toFloat(),
            temperature = tempCorrection.roundToInt().toFloat(),
            tint = tintCorrection.roundToInt().toFloat()
        )
    }

    /**
     * Analyzes dominant near-horizontal and near-vertical architectural/horizon gradients via Sobel
     * to recommend a clean straighten angle.
     */
    suspend fun computeAutoGeometry(bitmap: Bitmap, current: EditParams): EditParams = withContext(Dispatchers.Default) {
        val w = min(192, bitmap.width)
        val h = max(1, (bitmap.height * (w.toFloat() / bitmap.width)).roundToInt())
        val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        val lum = FloatArray(w * h) {
            val c = px[it]
            (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        }

        // Bin angles in [-12.0, +12.0] degrees at 0.5-deg resolution (49 bins)
        val bins = FloatArray(49)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val gx = -lum[(y - 1) * w + (x - 1)] + lum[(y - 1) * w + (x + 1)] -
                    2f * lum[y * w + (x - 1)] + 2f * lum[y * w + (x + 1)] -
                    lum[(y + 1) * w + (x - 1)] + lum[(y + 1) * w + (x + 1)]
                val gy = -lum[(y - 1) * w + (x - 1)] - 2f * lum[(y - 1) * w + x] - lum[(y - 1) * w + (x + 1)] +
                    lum[(y + 1) * w + (x - 1)] + 2f * lum[(y + 1) * w + x] + lum[(y + 1) * w + (x + 1)]
                val mag = hypot(gx.toDouble(), gy.toDouble()).toFloat()
                if (mag < 0.14f) continue

                // Tangent direction of edge
                var deg = (atan2(gy.toDouble(), gx.toDouble()) * 180.0 / PI).toFloat()
                // Wrap into [-45, 45] around either 0/180 (vertical gradient -> horizontal line) or +/-90 (vertical line)
                while (deg > 45f) deg -= 90f
                while (deg < -45f) deg += 90f
                if (abs(deg) <= 12f) {
                    val idx = ((deg + 12f) * 2f).roundToInt().coerceIn(0, 48)
                    bins[idx] += mag
                }
            }
        }

        var bestIdx = 24
        var bestScore = -1f
        for (i in bins.indices) {
            val smoothed = bins[i] +
                (if (i > 0) bins[i - 1] * 0.5f else 0f) +
                (if (i + 1 < bins.size) bins[i + 1] * 0.5f else 0f)
            if (smoothed > bestScore) {
                bestScore = smoothed
                bestIdx = i
            }
        }

        val suggestedDeg = ((bestIdx / 2f) - 12f).coerceIn(-12f, 12f)
        val finalDeg = if (abs(suggestedDeg) < 0.35f) 0f else ((suggestedDeg * 10f).roundToInt() / 10f)
        current.copy(straightenDegrees = -finalDeg)
    }

    private fun percentileBin(hist: IntArray, total: Int, p: Float): Int {
        val target = (total * p).roundToInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }

    private fun countRange(hist: IntArray, start: Int, end: Int): Int {
        var c = 0
        for (i in start..end) c += hist[i]
        return c
    }
}
