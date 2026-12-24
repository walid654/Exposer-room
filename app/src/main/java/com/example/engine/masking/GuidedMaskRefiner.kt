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
     * Two-stage regularized 3-channel RGB Color Guided Filter + outlier-rejected Color-Line Alpha
     * refinement tuned for curly hair, beard edges, ear contours, and clothing:
     * 1) Coarse regularized RGB guided pass aligns low-res ML Kit boundaries onto true contours
     *    without amplifying background texture/noise into detached islands.
     * 2) Fine RGB guided pass tightens hair/beard edges cleanly.
     * 3) Bounded, residual-gated color-line refinement only adjusts pixels inside a tight edge band
     *    whose RGB truly lies on the local F-B segment (rejecting colored background specks/debris).
     */
    fun refineSoftHair(
        guideBitmap: Bitmap,
        rawMask: FloatArray,
        radius: Int = 8,
        eps: Float = 0.0008f
    ): FloatArray {
        val w = guideBitmap.width
        val h = guideBitmap.height
        val n = w * h
        if (rawMask.size != n || w <= 2 || h <= 2) return rawMask

        val pixels = IntArray(n)
        guideBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            r[i] = Color.red(px) / 255f
            g[i] = Color.green(px) / 255f
            b[i] = Color.blue(px) / 255f
        }

        // Stage 1 & 2: Crisp two-scale RGB guided filter so shirt/shoulder/hair edges snap tightly
        // with zero outer halo leakage (matching Lightroom edge tightness).
        val coarseRadius = max(3, min(5, radius))
        val coarseEps = max(0.0005f, eps)
        val coarseGuided = runColorGuidedDepthPass(r, g, b, rawMask, w, h, coarseRadius, coarseEps)
        val fineGuided = runColorGuidedDepthPass(r, g, b, coarseGuided, w, h, 2, max(0.0003f, eps * 0.5f))

        // Stage 3: Residual-gated, prior-bounded local color-line matting strictly on the narrow edge band
        val out = FloatArray(n)
        val sampleDists = intArrayOf(3, 6, 9)
        val dx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
        val dy = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val gVal = fineGuided[i]
                val rVal = rawMask[i]

                // Suppress low-confidence haze & detached probability tails cleanly to 0
                if (gVal <= 0.14f || (gVal < 0.22f && rVal < 0.08f)) {
                    out[i] = 0f
                    continue
                }
                if (gVal >= 0.88f && rVal >= 0.82f) {
                    out[i] = 1f
                    continue
                }

                var alpha = gVal
                // Only run color-line refinement inside a tight edge band supported by the raw mask
                if (gVal in 0.16f..0.84f && rVal > 0.05f) {
                    var fR = 0f; var fG = 0f; var fB = 0f; var fW = 0f
                    var bR = 0f; var bG = 0f; var bB = 0f; var bW = 0f
                    for (dist in sampleDists) {
                        val spatialW = when (dist) {
                            3 -> 1.0f
                            6 -> 0.65f
                            else -> 0.35f
                        }
                        for (k in 0 until 8) {
                            val nx = (x + dx[k] * dist).coerceIn(0, w - 1)
                            val ny = (y + dy[k] * dist).coerceIn(0, h - 1)
                            val nIdx = ny * w + nx
                            val nm = fineGuided[nIdx]
                            val rm = rawMask[nIdx]
                            if (nm > 0.85f && rm > 0.70f) {
                                val wTap = spatialW * ((nm - 0.85f) / 0.15f).coerceIn(0.15f, 1f)
                                fR += r[nIdx] * wTap; fG += g[nIdx] * wTap; fB += b[nIdx] * wTap
                                fW += wTap
                            } else if (nm < 0.12f && rm < 0.15f) {
                                val wTap = spatialW * ((0.12f - nm) / 0.12f).coerceIn(0.15f, 1f)
                                bR += r[nIdx] * wTap; bG += g[nIdx] * wTap; bB += b[nIdx] * wTap
                                bW += wTap
                            }
                        }
                    }

                    if (fW > 0.45f && bW > 0.45f) {
                        val fgR = fR / fW; val fgG = fG / fW; val fgB = fB / fW
                        val bgR = bR / bW; val bgG = bG / bW; val bgB = bB / bW
                        val dR = fgR - bgR; val dG = fgG - bgG; val dB = fgB - bgB
                        val dist2 = dR * dR + dG * dG + dB * dB
                        if (dist2 > 0.0225f) { // ||F - B|| > 0.15
                            val pR = r[i] - bgR; val pG = g[i] - bgG; val pB = b[i] - bgB
                            val tProj = (pR * dR + pG * dG + pB * dB) / dist2
                            val alphaLine = tProj.coerceIn(0f, 1f)

                            // Reject background confetti/colored specks that do NOT lie on the F-B line segment
                            val resR = pR - dR * alphaLine
                            val resG = pG - dG * alphaLine
                            val resB = pB - dB * alphaLine
                            val perpDist2 = resR * resR + resG * resG + resB * resB
                            val lineFit = (1f - (perpDist2 / max(0.015f, dist2 * 0.28f))).coerceIn(0f, 1f)

                            val sep = kotlin.math.sqrt(dist2)
                            val sepT = ((sep - 0.12f) / 0.20f).coerceIn(0f, 1f)
                            val sepW = sepT * sepT * (3f - 2f * sepT) * lineFit * 0.55f

                            // Clamp relative to guided prior so a single speck can never jump 0.18 -> 1.0
                            val boundedLine = alphaLine.coerceIn(
                                (gVal - 0.22f).coerceAtLeast(0f),
                                (gVal + 0.22f).coerceAtMost(1f)
                            )
                            alpha = gVal * (1f - sepW) + boundedLine * sepW
                        }
                    }
                }

                // Balanced Lightroom-style transition centered around 0.50:
                // snaps outer gray halo cleanly to 0 while keeping hair/beard curls soft & natural.
                val t = ((alpha - 0.18f) / 0.64f).coerceIn(0f, 1f)
                out[i] = t * t * (3f - 2f * t)
            }
        }

        // Stage 4: Full-resolution 8-connected pruning seeded from confident subject core (rawMask >= 0.65).
        // Completely erases detached dark/red/gray confetti specks even 1-2px outside hair silhouette,
        // while preserving every real hair strand and beard curl connected to the head/body.
        val connected = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        for (i in 0 until n) {
            if (rawMask[i] >= 0.65f && out[i] >= 0.25f) {
                connected[i] = true
                queue[tail++] = i
            }
        }
        if (tail > 0) {
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % w
                val cy = cur / w
                for (oy in -1..1) {
                    val ny = cy + oy
                    if (ny !in 0 until h) continue
                    val rowOff = ny * w
                    for (ox in -1..1) {
                        if (ox == 0 && oy == 0) continue
                        val nx = cx + ox
                        if (nx !in 0 until w) continue
                        val ni = rowOff + nx
                        if (!connected[ni] && out[ni] >= 0.12f) {
                            connected[ni] = true
                            queue[tail++] = ni
                        }
                    }
                }
            }
            for (i in 0 until n) {
                if (!connected[i]) out[i] = 0f
            }
        }
        return out
    }

    /**
     * Multi-scale 3-channel RGB Color Guided Image Filter for depth maps (He et al. 2013):
     * smooths away texture-induced depth noise across continuous regions while snapping
     * depth boundaries cleanly onto color/hair/shirt contours (even isoluminant edges)
     * so bokeh strength never jumps locally across flat regions or bleeds across silhouettes.
     */
    fun refineDepthWithRgb(
        guideBitmap: Bitmap,
        rawDepth: FloatArray,
        radius: Int = 10,
        eps: Float = 0.002f
    ): FloatArray {
        val w = guideBitmap.width
        val h = guideBitmap.height
        val n = w * h
        if (rawDepth.size != n || w <= 2 || h <= 2) return rawDepth

        val pixels = IntArray(n)
        guideBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val px = pixels[i]
            r[i] = Color.red(px) / 255f
            g[i] = Color.green(px) / 255f
            b[i] = Color.blue(px) / 255f
        }

        // Stage 1: Coarse edge-aware smoothing to flatten intra-plane depth jumps (e.g. grass/trees)
        val stage1 = runColorGuidedDepthPass(r, g, b, rawDepth, w, h, max(4, radius), max(0.0008f, eps))
        // Stage 2: Fine edge-snapping pass to tighten hair/shoulder depth transitions
        return runColorGuidedDepthPass(r, g, b, stage1, w, h, max(2, radius / 2), max(0.0005f, eps * 0.5f))
    }

    private fun runColorGuidedDepthPass(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        srcDepth: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        eps: Float
    ): FloatArray {
        val n = w * h
        val meanR = boxFilter(r, w, h, radius)
        val meanG = boxFilter(g, w, h, radius)
        val meanB = boxFilter(b, w, h, radius)
        val meanP = boxFilter(srcDepth, w, h, radius)

        val rr = FloatArray(n) { r[it] * r[it] }
        val gg = FloatArray(n) { g[it] * g[it] }
        val bb = FloatArray(n) { b[it] * b[it] }
        val rg = FloatArray(n) { r[it] * g[it] }
        val rb = FloatArray(n) { r[it] * b[it] }
        val gb = FloatArray(n) { g[it] * b[it] }

        val rp = FloatArray(n) { r[it] * srcDepth[it] }
        val gp = FloatArray(n) { g[it] * srcDepth[it] }
        val bp = FloatArray(n) { b[it] * srcDepth[it] }

        val corrRR = boxFilter(rr, w, h, radius)
        val corrGG = boxFilter(gg, w, h, radius)
        val corrBB = boxFilter(bb, w, h, radius)
        val corrRG = boxFilter(rg, w, h, radius)
        val corrRB = boxFilter(rb, w, h, radius)
        val corrGB = boxFilter(gb, w, h, radius)

        val corrRP = boxFilter(rp, w, h, radius)
        val corrGP = boxFilter(gp, w, h, radius)
        val corrBP = boxFilter(bp, w, h, radius)

        val aR = FloatArray(n)
        val aG = FloatArray(n)
        val aB = FloatArray(n)
        val bias = FloatArray(n)

        for (i in 0 until n) {
            val mr = meanR[i]
            val mg = meanG[i]
            val mb = meanB[i]
            val mp = meanP[i]

            val vrr = corrRR[i] - mr * mr + eps
            val vgg = corrGG[i] - mg * mg + eps
            val vbb = corrBB[i] - mb * mb + eps
            val vrg = corrRG[i] - mr * mg
            val vrb = corrRB[i] - mr * mb
            val vgb = corrGB[i] - mg * mb

            val c00 = vgg * vbb - vgb * vgb
            val c01 = vrb * vgb - vrg * vbb
            val c02 = vrg * vgb - vrb * vgg
            val c11 = vrr * vbb - vrb * vrb
            val c12 = vrb * vrg - vrr * vgb
            val c22 = vrr * vgg - vrg * vrg

            val det = vrr * c00 + vrg * c01 + vrb * c02
            val invDet = 1f / max(det, 1e-12f)

            val covR = corrRP[i] - mr * mp
            val covG = corrGP[i] - mg * mp
            val covB = corrBP[i] - mb * mp

            val ar = (c00 * covR + c01 * covG + c02 * covB) * invDet
            val ag = (c01 * covR + c11 * covG + c12 * covB) * invDet
            val ab = (c02 * covR + c12 * covG + c22 * covB) * invDet

            aR[i] = ar
            aG[i] = ag
            aB[i] = ab
            bias[i] = mp - ar * mr - ag * mg - ab * mb
        }

        val meanAR = boxFilter(aR, w, h, radius)
        val meanAG = boxFilter(aG, w, h, radius)
        val meanAB = boxFilter(aB, w, h, radius)
        val meanBias = boxFilter(bias, w, h, radius)

        val out = FloatArray(n)
        for (i in 0 until n) {
            out[i] = (meanAR[i] * r[i] + meanAG[i] * g[i] + meanAB[i] * b[i] + meanBias[i]).coerceIn(0f, 1f)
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
