package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.CurvePoint
import com.example.domain.model.ToneCurveParams
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Generates a 256x1 ARGB_8888 Tone Curve LUT Bitmap (A=255) using Fritsch-Carlson
 * monotone cubic Hermite interpolation for smooth Lightroom-style RGB & per-channel curves.
 */
object CurveLutGenerator {

    fun generateLutBitmap(curve: ToneCurveParams): Bitmap {
        val rgbLut = evaluateCurve(curve.rgb)
        val rLut = evaluateCurve(curve.red)
        val gLut = evaluateCurve(curve.green)
        val bLut = evaluateCurve(curve.blue)

        val pixels = IntArray(256)
        for (i in 0 until 256) {
            val master = (rgbLut[i] * 255f).roundToInt().coerceIn(0, 255)
            val r = (rLut[master] * 255f).roundToInt().coerceIn(0, 255)
            val g = (gLut[master] * 255f).roundToInt().coerceIn(0, 255)
            val b = (bLut[master] * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = Color.argb(255, r, g, b)
        }
        return Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, 256, 0, 0, 256, 1)
        }
    }

    fun evaluateCurve(rawPoints: List<CurvePoint>): FloatArray {
        val pts = rawPoints
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
            .distinctBy { (it.x * 1000f).roundToInt() }

        val out = FloatArray(256)
        if (pts.isEmpty()) {
            for (i in 0 until 256) out[i] = i / 255f
            return out
        }
        if (pts.size == 1) {
            for (i in 0 until 256) out[i] = pts[0].y
            return out
        }
        if (pts.size == 2) {
            val p0 = pts[0]
            val p1 = pts[1]
            for (i in 0 until 256) {
                val x = i / 255f
                out[i] = when {
                    x <= p0.x -> p0.y
                    x >= p1.x -> p1.y
                    else -> {
                        val t = (x - p0.x) / max(0.0001f, p1.x - p0.x)
                        (p0.y + (p1.y - p0.y) * t).coerceIn(0f, 1f)
                    }
                }
            }
            return out
        }

        val n = pts.size
        val dx = FloatArray(n - 1)
        val dy = FloatArray(n - 1)
        val secant = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            dx[i] = max(0.0001f, pts[i + 1].x - pts[i].x)
            dy[i] = pts[i + 1].y - pts[i].y
            secant[i] = dy[i] / dx[i]
        }

        val tangent = FloatArray(n)
        tangent[0] = secant[0]
        tangent[n - 1] = secant[n - 2]
        for (i in 1 until n - 1) {
            tangent[i] = if (secant[i - 1] * secant[i] <= 0f) {
                0f
            } else {
                (secant[i - 1] + secant[i]) * 0.5f
            }
        }

        // Fritsch-Carlson overshoot clamping
        for (i in 0 until n - 1) {
            if (abs(secant[i]) < 1e-5f) {
                tangent[i] = 0f
                tangent[i + 1] = 0f
            } else {
                val a = tangent[i] / secant[i]
                val b = tangent[i + 1] / secant[i]
                val norm = hypot(a.toDouble(), b.toDouble()).toFloat()
                if (norm > 3f) {
                    val tau = 3f / norm
                    tangent[i] = tau * a * secant[i]
                    tangent[i + 1] = tau * b * secant[i]
                }
            }
        }

        var seg = 0
        for (i in 0 until 256) {
            val x = i / 255f
            if (x <= pts[0].x) {
                out[i] = pts[0].y
                continue
            }
            if (x >= pts[n - 1].x) {
                out[i] = pts[n - 1].y
                continue
            }
            while (seg < n - 2 && x > pts[seg + 1].x) seg++
            val h = dx[seg]
            val t = ((x - pts[seg].x) / h).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            val y = h00 * pts[seg].y + h10 * h * tangent[seg] + h01 * pts[seg + 1].y + h11 * h * tangent[seg + 1]
            out[i] = y.coerceIn(0f, 1f)
        }
        return out
    }
}
