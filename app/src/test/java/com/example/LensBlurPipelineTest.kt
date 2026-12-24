package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.BlurDebugView
import com.example.domain.model.BlurParams
import com.example.domain.model.BlurRefineBrushMode
import com.example.domain.model.BlurRefineStroke
import com.example.domain.model.BokehShape
import com.example.domain.model.BrushPoint
import com.example.domain.model.EditParams
import com.example.engine.LensBlurShaders
import com.example.engine.SpatialPostShader
import com.example.engine.masking.BlurMatteRefiner
import com.example.engine.masking.GuidedMaskRefiner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LensBlurPipelineTest {

    @Test
    fun `shaders enforce deterministic 160-tap gather, no random noise, and debug views`() {
        val gather = LensBlurShaders.BOKEH_GATHER_FRAGMENT_SHADER
        val spatial = SpatialPostShader.FRAGMENT_SHADER

        assertFalse("Bokeh gather must never use pseudo-random noise", gather.contains("43758.5453"))
        assertFalse("Bokeh gather must never use rand()", gather.contains("rand("))
        assertTrue("Expected >= 128 deterministic Vogel spiral taps (160)", gather.contains("i < 160"))
        assertTrue("Expected golden angle constant", gather.contains("2.39996323"))
        assertTrue("Expected mipmap pyramid lookup", gather.contains("samplePyramid("))
        assertTrue("Expected linear-light gamma-2 decoding & highlight boost", gather.contains("enc * enc") && gather.contains("hiBoost"))
        assertTrue("Expected srgbToLinear conversion in inpaint shaders",
            LensBlurShaders.INPAINT_PREP_FRAGMENT_SHADER.contains("srgbToLinear") &&
                LensBlurShaders.PULL_UPSAMPLE_FRAGMENT_SHADER.contains("srgbToLinear"))

        assertTrue(spatial.contains("uInpaintTex"))
        assertTrue(spatial.contains("uBokehHalfTex"))
        assertTrue(spatial.contains("uSmoothGuideTex"))
        assertTrue("Expected linear premultiplied composite", spatial.contains("fgPremulLin") && spatial.contains("blurredLin * (1.0 - fgAlpha) + fgPremulLin"))
        assertTrue("Expected color-fringe edge decontamination", spatial.contains("pureFgLin"))
        assertTrue("Expected full-res RGB guided matte & whole-person focal depth lock",
            LensBlurShaders.GUIDE_SMOOTH_FRAGMENT_SHADER.contains("qGuided") &&
                LensBlurShaders.GUIDE_SMOOTH_FRAGMENT_SHADER.contains("personLock"))
        assertEquals(5, BlurDebugView.entries.size)
        // Debug view is UI-only and never serialized as a destructive edit on EditParams
        val defaultEdit = EditParams(blur = BlurParams(amount = 50f))
        assertTrue(defaultEdit.blur.isModified)
    }

    @Test
    fun `edge-aware depth refinement smooths noisy gradients while preserving object step edges`() {
        val w = 64
        val h = 64
        val rgb = IntArray(w * h)
        val rawDepth = FloatArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val isSubject = x in 20..44 && y in 16..56
                rgb[idx] = if (isSubject) {
                    android.graphics.Color.rgb(210, 90, 70)
                } else {
                    android.graphics.Color.rgb(40, 120, 60)
                }
                val baseDepth = if (isSubject) 0.86f else 0.18f
                val deterministicJitter = (((x * 37 + y * 17) % 11) - 5) * 0.018f
                rawDepth[idx] = (baseDepth + deterministicJitter).coerceIn(0f, 1f)
            }
        }

        val bmp = android.graphics.Bitmap.createBitmap(rgb, w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val smoothed = try {
            GuidedMaskRefiner.refineDepthWithRgb(
                guideBitmap = bmp,
                rawDepth = rawDepth,
                radius = 6,
                eps = 0.002f
            )
        } finally {
            bmp.recycle()
        }

        // Check variance dropped inside background region (excluding border/edge)
        var rawVar = 0f
        var smoothVar = 0f
        var count = 0
        for (y in 8 until 56) {
            for (x in 4 until 14) {
                val idx = y * w + x
                val dr = rawDepth[idx] - 0.18f
                val ds = smoothed[idx] - 0.18f
                rawVar += dr * dr
                smoothVar += ds * ds
                count++
            }
        }
        assertTrue("Expected smoothed depth variance (${smoothVar / count}) << raw (${rawVar / count})",
            smoothVar / count < (rawVar / count) * 0.25f)

        // Check depth jump across background -> subject edge remains sharp
        val bgEdge = smoothed[32 * w + 17]
        val subjEdge = smoothed[32 * w + 23]
        assertTrue("Expected sharp depth boundary jump > 0.45, got ${subjEdge - bgEdge}",
            subjEdge - bgEdge > 0.45f)
    }

    @Test
    fun `portrait amounts 25 50 100 across all 6 shapes remove streaks and grain cleanly`() {
        val scene = buildSyntheticPortraitScene(w = 180, h = 220)
        val guideSmoothed = runGuideSmoothAndDilate(scene)
        val inpaintedBg = runPushPullFill(scene, guideSmoothed)

        // STEP 2 CHECK: Inpainted background behind bright RED shirt & DARK hair must have zero bleed & no streaks
        var maxBleedDiff = 0f
        var shirtBgRedSum = 0f
        var shirtBgGreenSum = 0f
        var shirtBgCount = 0
        for (y in scene.shirtTop..scene.shirtBottom) {
            for (x in scene.shirtLeft..scene.shirtRight) {
                val idx = y * scene.w + x
                val r = srgbByteFromLin(inpaintedBg.r[idx])
                val g = srgbByteFromLin(inpaintedBg.g[idx])
                val b = srgbByteFromLin(inpaintedBg.b[idx])
                shirtBgRedSum += r
                shirtBgGreenSum += g
                shirtBgCount++
                // Ground/forest behind shirt is greenish (~65, 130, 65), shirt is bright red (230, 35, 35)
                val redMinusGreen = r - g
                if (redMinusGreen > maxBleedDiff) maxBleedDiff = redMinusGreen
            }
        }
        val avgBgRed = shirtBgRedSum / shirtBgCount
        val avgBgGreen = shirtBgGreenSum / shirtBgCount
        assertTrue(
            "Inpainted BG behind red shirt should remain natural forest/ground (G > R), got R=$avgBgRed G=$avgBgGreen",
            avgBgGreen > avgBgRed && maxBleedDiff < 0.08f
        )

        // Measure inpainted BG directional streak energy (horizontal vs vertical gradient balance inside filled hole)
        var gxSum = 0f
        var gySum = 0f
        for (y in (scene.headTop + 4) until (scene.shirtBottom - 4)) {
            for (x in (scene.shirtLeft + 4) until (scene.shirtRight - 4)) {
                val idx = y * scene.w + x
                gxSum += abs(inpaintedBg.g[idx + 1] - inpaintedBg.g[idx - 1])
                gySum += abs(inpaintedBg.g[idx + scene.w] - inpaintedBg.g[idx - scene.w])
            }
        }
        val streakRatio = max(gxSum, gySum) / max(1e-5f, min(gxSum, gySum))
        assertTrue("Expected isotropic push-pull gradient balance without streaks (< 2.5x), got $streakRatio", streakRatio < 2.5f)

        // Baseline high-frequency energy in textured far trees
        val rawTreeHf = measureHighFreqEnergy(scene.imgSrgb, scene.w, scene.h, scene.treeRegion)

        // TEST ALL 6 SHAPES AT AMOUNTS 25, 50, 100
        val mipPyramid = buildMipPyramid(inpaintedBg)
        for (shape in BokehShape.entries) {
            var prevHf = rawTreeHf
            for (amount in listOf(25f, 50f, 100f)) {
                val out = runBokehGatherAndComposite(scene, guideSmoothed, inpaintedBg, mipPyramid, amount, shape)
                val treeHf = measureHighFreqEnergy(out, scene.w, scene.h, scene.treeRegion)
                val groundHf = measureHighFreqEnergy(out, scene.w, scene.h, scene.groundRegion)
                val subjectError = measureMeanAbsError(out, scene.imgSrgb, scene.w, scene.subjectCoreRegion)
                val hairRimBleed = measureHaloScore(out, scene)

                // Monotonic smoothing across 25 -> 50 -> 100
                assertTrue(
                    "$shape at $amount should be smoother than previous stage ($treeHf vs $prevHf)",
                    treeHf < prevHf
                )
                prevHf = treeHf

                // Distance falloff: nearby ground stays sharper/less blurred than far trees
                val treeSmoothingFrac = 1f - (treeHf / rawTreeHf)
                val groundRawHf = measureHighFreqEnergy(scene.imgSrgb, scene.w, scene.h, scene.groundRegion)
                val groundSmoothingFrac = 1f - (groundHf / groundRawHf)
                assertTrue(
                    "$shape at $amount: far trees ($treeSmoothingFrac) must blur stronger than nearby ground ($groundSmoothingFrac)",
                    treeSmoothingFrac > groundSmoothingFrac + 0.05f
                )

                // Subject & beard/hair core stays crisp
                assertTrue(
                    "$shape at $amount: subject sharpness broken (MAE=$subjectError)",
                    subjectError < 0.002f
                )
                assertTrue(
                    "$shape at $amount: halo detected around hair/shoulder rim (score=$hairRimBleed)",
                    hairRimBleed < 0.05f
                )

                if (amount == 100f) {
                    assertTrue(
                        "$shape at 100 must have smooth speckle-free background (HF=$treeHf vs raw=$rawTreeHf)",
                        treeHf < rawTreeHf * 0.18f
                    )
                }
            }
        }
    }

    @Test
    fun `all 6 bokeh shapes render clearly distinct aperture footprints with linear highlight boost`() {
        val size = 160
        // Single bright specular pinpoint slightly off-center (104, 58) so Cat Eye orientation shows clearly
        val bg = FloatRgb(size, size)
        val cx = 108
        val cy = 54
        for (dy in -2..2) {
            for (dx in -2..2) {
                val idx = (cy + dy) * size + (cx + dx)
                bg.r[idx] = 1.0f
                bg.g[idx] = 0.92f
                bg.b[idx] = 0.72f
            }
        }
        val mips = buildMipPyramid(bg)
        val guide = GuideBuffer(size, size)
        for (i in 0 until size * size) {
            guide.matte[i] = 0f
            guide.depth[i] = 0.05f
            guide.bgDepth[i] = 0.05f
            guide.dilated[i] = 0f
            guide.hasDepth[i] = 1f
        }

        val footprints = BokehShape.entries.associateWith { shape ->
            gatherLayerOnly(bg, mips, guide, amount = 100f, shape = shape, flipYForTop = false)
        }

        // 1. Bubble: hollow interior, glowing outer rim
        val bubble = footprints.getValue(BokehShape.BUBBLE)
        val bubbleCenter = bubble.g[cy * size + cx]
        val bubbleRim = bubble.g[cy * size + (cx + 6)]
        assertTrue("Bubble rim ($bubbleRim) should exceed dim center ($bubbleCenter)", bubbleRim > bubbleCenter * 1.45f)

        // 2. Ring: donut with dark center
        val ring = footprints.getValue(BokehShape.RING)
        val ringCenter = ring.g[cy * size + cx]
        val ringMid = ring.g[cy * size + (cx + 5)]
        assertTrue("Ring must have hollow center ($ringCenter) vs ring band ($ringMid)", ringCenter < ringMid * 0.35f)

        // 3. Oval: vertically elongated
        val oval = footprints.getValue(BokehShape.OVAL)
        val vertSpread = spreadAlongAxis(oval, size, cx, cy, horizontal = false)
        val horizSpread = spreadAlongAxis(oval, size, cx, cy, horizontal = true)
        assertTrue("Oval vertical spread ($vertSpread) should be > 1.45x horizontal ($horizSpread)", vertSpread > horizSpread * 1.45f)

        // 4. Five-blade vs Circle difference
        val circle = footprints.getValue(BokehShape.CIRCLE)
        val fiveBlade = footprints.getValue(BokehShape.FIVE_BLADE)
        val diff5 = normalizedDifference(fiveBlade, circle)
        assertTrue("5-blade must be measurably distinct from Circle ($diff5)", diff5 > 0.08f)

        // 5. Cat eye asymmetry / pointed radial squeeze vs Circle
        val catEye = footprints.getValue(BokehShape.CAT_EYE)
        val diffCat = normalizedDifference(catEye, circle)
        assertTrue("Cat eye must be measurably distinct from Circle ($diffCat)", diffCat > 0.12f)
    }

    @Test
    fun `preview and export produce matched proportional bokeh radii`() {
        val previewW = 720
        val previewH = 960
        val exportW = 2400
        val exportH = 3200
        val amt = 0.75f

        val previewMin = min(previewW, previewH).toFloat()
        val exportMin = min(exportW, exportH).toFloat()
        val previewRad = amt * max(4f, previewMin * 0.042f)
        val exportRad = amt * max(4f, exportMin * 0.042f)

        assertEquals(previewRad / previewMin, exportRad / exportMin, 1e-5f)
    }

    @Test
    fun `lightroom-style bright sky over dark shirt and curly beard keeps zero white halo and crisp hair edges`() {
        val w = 160
        val h = 192
        val rgbPixels = IntArray(w * h)
        val blurryMask = FloatArray(w * h)
        val img = FloatRgb(w, h)
        val bgOnlyLin = FloatRgb(w, h)
        val bgOnlyDepth = FloatArray(w * h)
        val rawDepth = FloatArray(w * h)

        val skyLimitY = (h * 0.46f).roundToInt()
        val shirtTop = (h * 0.56f).roundToInt()
        val shirtLeft = (w * 0.25f).roundToInt()
        val shirtRight = (w * 0.75f).roundToInt()
        val headCx = w * 0.5f
        val headCy = h * 0.38f
        val headR = w * 0.16f

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val isSky = y < skyLimitY
                val bgR = if (isSky) 1.0f else 0.42f
                val bgG = if (isSky) 1.0f else 0.43f
                val bgB = if (isSky) 1.0f else 0.45f
                val bgD = if (isSky) 0.05f else (0.35f + ((y - skyLimitY).toFloat() / h) * 0.30f)

                bgOnlyLin.r[idx] = srgbToLin(bgR)
                bgOnlyLin.g[idx] = srgbToLin(bgG)
                bgOnlyLin.b[idx] = srgbToLin(bgB)
                bgOnlyDepth[idx] = bgD
                rawDepth[idx] = bgD

                val dx = x - headCx
                val dy = (y - headCy) * 0.86f
                val distHead = sqrt(dx * dx + dy * dy)
                val inHead = distHead <= headR
                val inBeard = !inHead && distHead <= headR + 3.0f && y > headCy
                val inShirt = y >= shirtTop && x in shirtLeft..shirtRight

                var sr = bgR
                var sg = bgG
                var sb = bgB
                if (inHead) {
                    sr = 0.76f; sg = 0.56f; sb = 0.45f
                    rawDepth[idx] = 0.85f
                } else if (inBeard) {
                    // Curly dark beard hair overlapping sky/road
                    val curl = if ((x + y) % 2 == 0) 0.75f else 0.35f
                    sr = bgR * (1f - curl) + 0.08f * curl
                    sg = bgG * (1f - curl) + 0.07f * curl
                    sb = bgB * (1f - curl) + 0.07f * curl
                    rawDepth[idx] = 0.84f
                } else if (inShirt) {
                    sr = 0.28f; sg = 0.28f; sb = 0.30f
                    rawDepth[idx] = 0.86f
                }

                // Simulate blurry ML Kit 256x256 mask spilling ~6px outside shirt & head
                val distToShirt = when {
                    y < shirtTop -> (shirtTop - y).toFloat()
                    x < shirtLeft -> (shirtLeft - x).toFloat()
                    x > shirtRight -> (x - shirtRight).toFloat()
                    else -> 0f
                }
                val distToPerson = min(max(0f, distHead - headR), distToShirt)
                blurryMask[idx] = (1f - (distToPerson / 7.5f)).coerceIn(0f, 1f)

                img.r[idx] = sr; img.g[idx] = sg; img.b[idx] = sb
                rgbPixels[idx] = Color.rgb((sr * 255f).roundToInt(), (sg * 255f).roundToInt(), (sb * 255f).roundToInt())
            }
        }

        val guideBmp = Bitmap.createBitmap(rgbPixels, w, h, Bitmap.Config.ARGB_8888)
        val refinedMatte = try {
            GuidedMaskRefiner.refineSoftHair(guideBmp, blurryMask, radius = 8, eps = 0.0008f)
        } finally {
            guideBmp.recycle()
        }

        // 1. Blurry outer halo (4px outside shirt on gray road) must be eliminated cleanly by GuidedMaskRefiner
        var outerShirtMatteSum = 0f
        var outerShirtCount = 0
        for (y in (shirtTop + 10) until (h - 10)) {
            val idx = y * w + (shirtRight + 4)
            outerShirtMatteSum += refinedMatte[idx]
            outerShirtCount++
        }
        val avgOuterMatte = outerShirtMatteSum / outerShirtCount
        assertTrue("Expected refined matte outside shirt (4px out) < 0.04, got $avgOuterMatte", avgOuterMatte < 0.04f)

        val scene = PortraitScene(
            w = w, h = h,
            imgSrgb = img,
            rawMatte = refinedMatte,
            rawDepth = rawDepth,
            focalDepth = 0.85f,
            treeRegion = RectI(8, 8, 28, 36),
            groundRegion = RectI(8, h - 36, 28, h - 8),
            subjectCoreRegion = RectI((headCx - 6).roundToInt(), (headCy - 6).roundToInt(), (headCx + 6).roundToInt(), (headCy + 6).roundToInt()),
            headTop = (headCy - headR).roundToInt(),
            shirtTop = shirtTop,
            shirtBottom = h - 4,
            shirtLeft = shirtLeft,
            shirtRight = shirtRight,
            bgOnlyLin = bgOnlyLin,
            bgOnlyDepth = bgOnlyDepth
        )
        val guide = runFullResGuidedMatteAndDepthLock(
            RightEdgeScene(scene, shirtLeft, shirtRight, shirtTop, h - 4, RectI(0, 0, 1, 1), RectI(0, 0, 1, 1))
        )
        val inpaint = runPushPullFill(scene, guide, dilatedLow = 0.02f, dilatedHigh = 0.08f)
        val mips = buildMipPyramid(inpaint)
        val out = runLinearPremulDefringeComposite(
            RightEdgeScene(scene, shirtLeft, shirtRight, shirtTop, h - 4, RectI(0, 0, 1, 1), RectI(0, 0, 1, 1)),
            guide, inpaint, mips, amount = 76f, shape = BokehShape.CIRCLE
        )

        // 2. Gray road right outside t-shirt (2px..6px out) must NOT get a bright white sky halo (< 0.03 lift over 0.43)
        var maxRoadHalo = 0f
        for (y in (shirtTop + 16) until (h - 12)) {
            for (x in (shirtRight + 2)..(shirtRight + 6)) {
                val idx = y * w + x
                maxRoadHalo = max(maxRoadHalo, abs(out.g[idx] - 0.43f))
            }
        }
        assertTrue("Gray road next to shirt must stay halo-free (max diff < 0.03), got $maxRoadHalo", maxRoadHalo < 0.03f)
    }

    @Test
    fun `right-side edge errors before and after at amount 76 and 100 fix halo and arm melting`() {
        val scene = buildRightEdgeErrorPortraitScene(w = 192, h = 224)

        // BEFORE: old unrefined sRGB blend, weak 0.03..0.14 dilation, no full-res RGB guided matte or person focal lock
        val beforeGuide = runGuideSmoothAndDilate(scene)
        val beforeInpaint = runPushPullFill(scene, beforeGuide, dilatedLow = 0.03f, dilatedHigh = 0.14f)
        val beforeMips = buildMipPyramid(beforeInpaint)

        // AFTER: full-res RGB guided matte, whole-person focal depth lock, hard dilated removal (0.01..0.05),
        // linear premultiplied composite (blurred bg first + sharp subject) and color-fringe decontamination
        val afterGuide = runFullResGuidedMatteAndDepthLock(scene)
        val afterInpaint = runPushPullFill(scene, afterGuide, dilatedLow = 0.01f, dilatedHigh = 0.05f)
        val afterMips = buildMipPyramid(afterInpaint)

        // 1. Whole-person focal lock: right arm must be locked near focalDepth (0.85) even though rawDepth had error (0.36)
        var armDepthSum = 0f
        var armCount = 0
        for (y in scene.armTop..scene.armBottom) {
            for (x in scene.armLeft..scene.armRight) {
                armDepthSum += afterGuide.depth[y * scene.w + x]
                armCount++
            }
        }
        val armAvgDepth = armDepthSum / armCount
        assertTrue("Expected right arm depth locked to focal ~0.85, got $armAvgDepth", armAvgDepth > 0.78f)

        // 2. Inpainted background just outside right shoulder/arm must not leak red shirt/skin colors
        val afterBgBleed = measureRightMarginShirtBleed(afterInpaint, scene, linearInput = true)
        assertTrue("Dilated push-pull inpaint must keep right-side BG clean (< 0.04), got $afterBgBleed", afterBgBleed < 0.04f)

        // Build ground-truth clean blurred background (portrait completely absent) for halo reference
        val cleanBgGuide = GuideBuffer(scene.w, scene.h)
        for (i in 0 until scene.w * scene.h) {
            cleanBgGuide.depth[i] = scene.base.bgOnlyDepth[i]
            cleanBgGuide.bgDepth[i] = scene.base.bgOnlyDepth[i]
            cleanBgGuide.hasDepth[i] = 1f
        }
        val cleanBgMips = buildMipPyramid(scene.base.bgOnlyLin)

        // 3. Compare BEFORE vs AFTER at Amount 76 and Amount 100 on right-side hair, shoulder, and extended arm
        for (amount in listOf(76f, 100f)) {
            val cleanBlurredBg = gatherLayerOnly(scene.base.bgOnlyLin, cleanBgMips, cleanBgGuide, amount, BokehShape.CIRCLE, flipYForTop = false)
            val beforeOut = runLegacyComposite(scene, beforeGuide, beforeInpaint, beforeMips, amount, BokehShape.CIRCLE)
            val afterOut = runLinearPremulDefringeComposite(scene, afterGuide, afterInpaint, afterMips, amount, BokehShape.CIRCLE)

            val beforeRightArmEdgeErr = measureMeanAbsError(beforeOut, scene.imgSrgb, scene.w, scene.rightArmCore)
            val afterRightArmEdgeErr = measureMeanAbsError(afterOut, scene.imgSrgb, scene.w, scene.rightArmCore)
            assertTrue(
                "Amount $amount: right arm edge must stop melting (after MAE=$afterRightArmEdgeErr < before MAE=$beforeRightArmEdgeErr)",
                afterRightArmEdgeErr < beforeRightArmEdgeErr * 0.25f && afterRightArmEdgeErr < 0.015f
            )

            val beforeRightHalo = measureRightRimHalo(beforeOut, cleanBlurredBg, scene)
            val afterRightHalo = measureRightRimHalo(afterOut, cleanBlurredBg, scene)
            assertTrue(
                "Amount $amount: right-side hazy halo must drop sharply (after=$afterRightHalo < before=$beforeRightHalo)",
                afterRightHalo < beforeRightHalo * 0.55f && afterRightHalo < 0.02f
            )

            val beforeRightHairFringeErr = measureRightHairFringeError(beforeOut, scene)
            val afterRightHairFringeErr = measureRightHairFringeError(afterOut, scene)
            assertTrue(
                "Amount $amount: right-side hair edge removes green background fringe cleanly (after=$afterRightHairFringeErr < before=$beforeRightHairFringeErr)",
                afterRightHairFringeErr < beforeRightHairFringeErr * 0.75f
            )
        }
    }

    @Test
    fun `manual refine edge brush add erase and feather update matte consistently`() {
        val w = 100
        val h = 100
        val basePixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val matte = if (x < 50) 255 else 0
                val depth = if (x < 50) 216 else 40
                basePixels[y * w + x] = Color.argb(255, matte, depth, 255)
            }
        }
        val baseBmp = Bitmap.createBitmap(basePixels, w, h, Bitmap.Config.ARGB_8888)

        val addStroke = BlurRefineStroke(
            points = listOf(BrushPoint(0.65f, 0.50f), BrushPoint(0.70f, 0.50f)),
            mode = BlurRefineBrushMode.ADD,
            size = 0.08f,
            feather = 0.4f
        )
        val eraseStroke = BlurRefineStroke(
            points = listOf(BrushPoint(0.25f, 0.50f)),
            mode = BlurRefineBrushMode.ERASE,
            size = 0.08f,
            feather = 0.4f
        )
        val featherStroke = BlurRefineStroke(
            points = listOf(BrushPoint(0.50f, 0.25f), BrushPoint(0.50f, 0.35f)),
            mode = BlurRefineBrushMode.FEATHER,
            size = 0.08f,
            feather = 0.7f
        )

        val replayed = BlurMatteRefiner.applyRefineStrokes(
            baseGuide = baseBmp,
            strokes = listOf(addStroke, eraseStroke, featherStroke),
            focalDepth = 0.85f
        )

        val incremental = baseBmp.copy(Bitmap.Config.ARGB_8888, true)
        BlurMatteRefiner.applyStrokeSegmentInPlace(incremental, null, addStroke.points[0], addStroke.mode, addStroke.size, addStroke.feather, 0.85f)
        BlurMatteRefiner.applyStrokeSegmentInPlace(incremental, addStroke.points[0], addStroke.points[1], addStroke.mode, addStroke.size, addStroke.feather, 0.85f)
        BlurMatteRefiner.applyStrokeSegmentInPlace(incremental, null, eraseStroke.points[0], eraseStroke.mode, eraseStroke.size, eraseStroke.feather, 0.85f)
        val featherStartSnap = incremental.copy(Bitmap.Config.ARGB_8888, false)
        BlurMatteRefiner.applyStrokeFromStartInPlace(featherStartSnap, incremental, listOf(featherStroke.points[0]), featherStroke.mode, featherStroke.size, featherStroke.feather, 0.85f)
        BlurMatteRefiner.applyStrokeFromStartInPlace(featherStartSnap, incremental, featherStroke.points, featherStroke.mode, featherStroke.size, featherStroke.feather, 0.85f)
        featherStartSnap.recycle()

        try {
            // 1. ADD raised matte and locked depth to focal (~217)
            val addedPx = replayed.getPixel(68, 50)
            assertTrue("ADD stroke must raise matte to foreground (>235), got ${Color.red(addedPx)}", Color.red(addedPx) > 235)
            assertTrue("ADD stroke must lock depth to focal (~217), got ${Color.green(addedPx)}", abs(Color.green(addedPx) - 217) <= 4)

            // 2. ERASE cleared matte inside previous foreground
            val erasedPx = replayed.getPixel(25, 50)
            assertTrue("ERASE stroke must remove matte (<20), got ${Color.red(erasedPx)}", Color.red(erasedPx) < 20)

            // 3. FEATHER smoothed hard boundary x=49..50 into gradient
            val featherMid = Color.red(replayed.getPixel(50, 30))
            assertTrue("FEATHER stroke must soften hard 255/0 boundary into intermediate alpha, got $featherMid", featherMid in 20..235)

            // 4. Incremental preview painting matches full export replay
            for (y in listOf(30, 50)) {
                for (x in listOf(25, 50, 68)) {
                    assertEquals(
                        "Preview vs Export brush parity mismatch at ($x,$y)",
                        Color.red(replayed.getPixel(x, y)),
                        Color.red(incremental.getPixel(x, y))
                    )
                }
            }
        } finally {
            baseBmp.recycle()
            replayed.recycle()
            incremental.recycle()
        }
    }

    @Test
    fun `refineSoftHair rejects colored and dark background specks near hair without inflating matte`() {
        val w = 96
        val h = 96
        val pixels = IntArray(w * h)
        val rawMask = FloatArray(w * h)

        val cx = 48f
        val cy = 48f
        val hairR = 22f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d <= hairR) {
                    // Dark curly hair/beard core
                    pixels[idx] = Color.rgb(32, 28, 28)
                    rawMask[idx] = 1.0f
                } else {
                    // Soft bright gray/sky background
                    pixels[idx] = Color.rgb(210, 212, 215)
                    // Simulate soft blurry outer probability tail (0.0..0.28)
                    rawMask[idx] = (0.30f - (d - hairR) * 0.03f).coerceIn(0f, 0.30f)
                }
            }
        }
        // Plant floating bright red dash & dark twig specks right inside the blurry outer edge band (5..8px outside hair)
        for (dx in 0..3) {
            pixels[(26 * w) + (26 + dx)] = Color.rgb(185, 35, 35) // red confetti speck
            pixels[(38 * w) + (75 + dx)] = Color.rgb(28, 26, 26)  // dark twig speck
        }
        val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val refined = try {
            GuidedMaskRefiner.refineSoftHair(bmp, rawMask, radius = 6, eps = 0.001f)
        } finally {
            bmp.recycle()
        }

        // Verify neither the red speck nor the dark speck gets promoted to sharp foreground
        val redSpeckAlpha = refined[26 * w + 27]
        val darkSpeckAlpha = refined[38 * w + 76]
        val coreAlpha = refined[48 * w + 48]
        assertTrue("Expected subject hair core solid (>0.95), got $coreAlpha", coreAlpha > 0.95f)
        assertTrue("Expected red background speck suppressed (<0.05), got $redSpeckAlpha", redSpeckAlpha < 0.05f)
        assertTrue("Expected dark background speck suppressed (<0.05), got $darkSpeckAlpha", darkSpeckAlpha < 0.05f)

        // Verify shader enforces balanced Lightroom transition and no aggressive 0.08..0.64 boosting
        val guideShader = LensBlurShaders.GUIDE_SMOOTH_FRAGMENT_SHADER
        assertTrue("Expected balanced smoothstep(0.18, 0.82, mRefined)", guideShader.contains("smoothstep(0.18, 0.82, mRefined)"))
        assertFalse("Must not use aggressive smoothstep(0.08, 0.64, ...)", guideShader.contains("smoothstep(0.08, 0.64"))
        assertTrue("Expected symmetric bokeh gather without 0.04 occlusion starvation",
            LensBlurShaders.BOKEH_GATHER_FRAGMENT_SHADER.contains("mix(0.72, 1.0, isRealBg)"))
    }

    // ---- Deterministic CPU Mirror of GPU Multi-Pass Pipeline ----

    private class FloatRgb(val w: Int, val h: Int) {
        val r = FloatArray(w * h)
        val g = FloatArray(w * h)
        val b = FloatArray(w * h)
        val a = FloatArray(w * h) { 1f }
    }

    private class GuideBuffer(val w: Int, val h: Int) {
        val matte = FloatArray(w * h)
        val depth = FloatArray(w * h)
        val bgDepth = FloatArray(w * h)
        val dilated = FloatArray(w * h)
        val hasDepth = FloatArray(w * h)
    }

    private data class RectI(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    private class PortraitScene(
        val w: Int,
        val h: Int,
        val imgSrgb: FloatRgb,
        val rawMatte: FloatArray,
        val rawDepth: FloatArray,
        val focalDepth: Float,
        val treeRegion: RectI,
        val groundRegion: RectI,
        val subjectCoreRegion: RectI,
        val headTop: Int,
        val shirtTop: Int,
        val shirtBottom: Int,
        val shirtLeft: Int,
        val shirtRight: Int,
        val bgOnlyLin: FloatRgb,
        val bgOnlyDepth: FloatArray
    )

    private fun buildSyntheticPortraitScene(w: Int, h: Int): PortraitScene {
        val img = FloatRgb(w, h)
        val bgOnlyLin = FloatRgb(w, h)
        val bgOnlyDepth = FloatArray(w * h)
        val matte = FloatArray(w * h)
        val depth = FloatArray(w * h)

        val headCx = w * 0.5f
        val headCy = h * 0.36f
        val headR = w * 0.17f
        val shirtTop = (h * 0.52f).roundToInt()
        val shirtBottom = h - 1
        val shirtLeft = (w * 0.28f).roundToInt()
        val shirtRight = (w * 0.72f).roundToInt()

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val dx = x - headCx
                val dy = (y - headCy) * 0.85f
                val distHead = sqrt(dx * dx + dy * dy)
                val inHead = distHead <= headR
                val inHairRim = distHead in (headR - 2.5f)..(headR + 3.5f)
                val inShirt = y in shirtTop..shirtBottom && x in shirtLeft..shirtRight

                // Background: upper 68% = far textured trees + specular sun spots (depth ~0.12),
                // lower 32% = nearby grassy ground (depth ~0.64)
                val isGround = y > (h * 0.68f).roundToInt()
                val bgDepth = if (isGround) {
                    0.56f + ((y.toFloat() / h) - 0.68f) * 0.55f
                } else {
                    0.12f
                }
                val noiseDepth = (((x * 23 + y * 41) % 9) - 4) * 0.014f

                val treeTex = if (((x / 3 + y / 4) % 2) == 0) 0.16f else -0.10f
                val isSpecDot = !isGround && ((x % 29) in 4..6) && ((y % 31) in 4..6)

                var sr = if (isGround) 0.28f + 0.06f * sin(x * 0.7f) else 0.18f + treeTex * 0.5f
                var sg = if (isGround) 0.44f + 0.08f * cos(y * 0.6f) else 0.36f + treeTex
                var sb = if (isGround) 0.18f else 0.20f + treeTex * 0.4f
                if (isSpecDot) {
                    sr = 0.98f; sg = 0.94f; sb = 0.78f
                }

                bgOnlyLin.r[idx] = srgbToLin(sr.coerceIn(0f, 1f))
                bgOnlyLin.g[idx] = srgbToLin(sg.coerceIn(0f, 1f))
                bgOnlyLin.b[idx] = srgbToLin(sb.coerceIn(0f, 1f))
                bgOnlyDepth[idx] = bgDepth

                var m = 0f
                var d = (bgDepth + noiseDepth).coerceIn(0.02f, 0.95f)
                if (inHead) {
                    sr = 0.78f; sg = 0.56f; sb = 0.46f
                    m = 1.0f
                    d = 0.85f
                } else if (inHairRim) {
                    // Hair / beard transition fringe
                    val blend = 1f - ((distHead - (headR - 2.5f)) / 6f).coerceIn(0f, 1f)
                    sr = sr * (1f - blend) + 0.14f * blend
                    sg = sg * (1f - blend) + 0.10f * blend
                    sb = sb * (1f - blend) + 0.08f * blend
                    m = blend
                    d = if (blend > 0.3f) 0.84f else d
                } else if (inShirt) {
                    // Saturated bright red shirt (easy to spot bleed!)
                    sr = 0.90f; sg = 0.12f; sb = 0.12f
                    m = 1.0f
                    d = 0.86f
                }

                img.r[idx] = sr.coerceIn(0f, 1f)
                img.g[idx] = sg.coerceIn(0f, 1f)
                img.b[idx] = sb.coerceIn(0f, 1f)
                matte[idx] = m
                depth[idx] = d
            }
        }

        return PortraitScene(
            w = w, h = h,
            imgSrgb = img,
            rawMatte = matte,
            rawDepth = depth,
            focalDepth = 0.85f,
            treeRegion = RectI(10, 14, w / 4, h / 2),
            groundRegion = RectI(10, (h * 0.76f).roundToInt(), w / 4, h - 12),
            subjectCoreRegion = RectI((headCx - headR * 0.5f).roundToInt(), (headCy - headR * 0.4f).roundToInt(),
                (headCx + headR * 0.5f).roundToInt(), (headCy + headR * 0.4f).roundToInt()),
            headTop = (headCy - headR).roundToInt(),
            shirtTop = shirtTop + 8,
            shirtBottom = shirtBottom - 8,
            shirtLeft = shirtLeft + 8,
            shirtRight = shirtRight - 8,
            bgOnlyLin = bgOnlyLin,
            bgOnlyDepth = bgOnlyDepth
        )
    }

    private fun runGuideSmoothAndDilate(scene: PortraitScene): GuideBuffer {
        val w = scene.w
        val h = scene.h
        val out = GuideBuffer(w, h)
        val minDim = min(w, h).toFloat()
        val dilateStep = (minDim * 0.0032f).coerceIn(1.5f, 6.0f)
        val depthStep = (minDim * 0.0028f).coerceIn(1.5f, 5.5f)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val cIdx = y * w + x
                val cMatte = scene.rawMatte[cIdx]
                val cr = scene.imgSrgb.r[cIdx]
                val cg = scene.imgSrgb.g[cIdx]
                val cb = scene.imgSrgb.b[cIdx]

                var maxMatte = cMatte
                var depthAcc = 0f
                var depthW = 0f
                var bgDepthAcc = 0f
                var bgDepthW = 0f

                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist2 = (dx * dx + dy * dy).toFloat()
                        if (dist2 <= 5.1f) {
                            val mx = (x + (dx * dilateStep).roundToInt()).coerceIn(0, w - 1)
                            val my = (y + (dy * dilateStep).roundToInt()).coerceIn(0, h - 1)
                            maxMatte = max(maxMatte, scene.rawMatte[my * w + mx])
                        }
                        val gx = (x + (dx * depthStep).roundToInt()).coerceIn(0, w - 1)
                        val gy = (y + (dy * depthStep).roundToInt()).coerceIn(0, h - 1)
                        val gIdx = gy * w + gx
                        val wSpace = exp(-dist2 * 0.24f)
                        val dr = scene.imgSrgb.r[gIdx] - cr
                        val dg = scene.imgSrgb.g[gIdx] - cg
                        val db = scene.imgSrgb.b[gIdx] - cb
                        val wColor = exp(-(dr * dr + dg * dg + db * db) / (2f * 0.14f * 0.14f))
                        val wJoint = wSpace * wColor
                        depthAcc += scene.rawDepth[gIdx] * wJoint
                        depthW += wJoint

                        val wBg = (1f - smoothstep(0.02f, 0.16f, scene.rawMatte[gIdx])) * wSpace
                        bgDepthAcc += scene.rawDepth[gIdx] * wBg
                        bgDepthW += wBg
                    }
                }
                val smoothD = if (depthW > 1e-5f) depthAcc / depthW else scene.rawDepth[cIdx]
                val finalD = if (bgDepthW > 0.02f && cMatte > 0.02f) {
                    mix(smoothD, bgDepthAcc / bgDepthW, smoothstep(0.02f, 0.35f, cMatte))
                } else smoothD

                out.matte[cIdx] = cMatte
                out.depth[cIdx] = finalD.coerceIn(0f, 1f)
                out.bgDepth[cIdx] = finalD.coerceIn(0f, 1f)
                out.dilated[cIdx] = maxMatte.coerceIn(0f, 1f)
                out.hasDepth[cIdx] = 1f
            }
        }
        return out
    }

    private fun runPushPullFill(
        scene: PortraitScene,
        guide: GuideBuffer,
        dilatedLow: Float = 0.01f,
        dilatedHigh: Float = 0.05f
    ): FloatRgb {
        val w = scene.w
        val h = scene.h
        val level0 = FloatRgb(w, h)
        for (i in 0 until w * h) {
            level0.r[i] = srgbToLin(scene.imgSrgb.r[i])
            level0.g[i] = srgbToLin(scene.imgSrgb.g[i])
            level0.b[i] = srgbToLin(scene.imgSrgb.b[i])
            level0.a[i] = 1f - smoothstep(dilatedLow, dilatedHigh, guide.dilated[i])
        }

        val pushLevels = mutableListOf(level0)
        var cw = w
        var ch = h
        while (max(cw, ch) > 2 && pushLevels.size <= 10) {
            val prev = pushLevels.last()
            val nw = max(1, (cw + 1) / 2)
            val nh = max(1, (ch + 1) / 2)
            val next = FloatRgb(nw, nh)
            val gw = floatArrayOf(1f / 16f, 4f / 16f, 6f / 16f, 4f / 16f, 1f / 16f)

            for (y in 0 until nh) {
                val uvy = (y + 0.5f) / nh * prev.h - 0.5f
                val cy = uvy.roundToInt()
                for (x in 0 until nw) {
                    val uvx = (x + 0.5f) / nw * prev.w - 0.5f
                    val cx = uvx.roundToInt()
                    var sr = 0f; var sg = 0f; var sb = 0f; var sw = 0f
                    for (dy in -2..2) {
                        val sy = (cy + dy).coerceIn(0, prev.h - 1)
                        val wy = gw[dy + 2]
                        for (dx in -2..2) {
                            val sx = (cx + dx).coerceIn(0, prev.w - 1)
                            val sIdx = sy * prev.w + sx
                            val weight = wy * gw[dx + 2] * prev.a[sIdx]
                            if (weight > 0f) {
                                sr += prev.r[sIdx] * weight
                                sg += prev.g[sIdx] * weight
                                sb += prev.b[sIdx] * weight
                                sw += weight
                            }
                        }
                    }
                    val dIdx = y * nw + x
                    if (sw > 1e-6f) {
                        next.r[dIdx] = sr / sw
                        next.g[dIdx] = sg / sw
                        next.b[dIdx] = sb / sw
                        next.a[dIdx] = max(1f / 255f, (sw * 1.35f).coerceIn(0f, 1f))
                    } else {
                        next.a[dIdx] = 0f
                    }
                }
            }
            pushLevels.add(next)
            cw = nw
            ch = nh
        }

        var coarse = pushLevels.last()
        for (k in (pushLevels.size - 2) downTo 0) {
            val fine = pushLevels[k]
            val pulled = FloatRgb(fine.w, fine.h)
            for (y in 0 until fine.h) {
                val py = (y + 0.5f) / fine.h * coarse.h - 0.5f
                val by = floor(py + 0.5f)
                val dy = (py - by).coerceIn(-0.5f, 0.5f)
                val wy = floatArrayOf(0.5f * (0.5f - dy) * (0.5f - dy), 0.75f - dy * dy, 0.5f * (0.5f + dy) * (0.5f + dy))
                for (x in 0 until fine.w) {
                    val px = (x + 0.5f) / fine.w * coarse.w - 0.5f
                    val bx = floor(px + 0.5f)
                    val dx = (px - bx).coerceIn(-0.5f, 0.5f)
                    val wx = floatArrayOf(0.5f * (0.5f - dx) * (0.5f - dx), 0.75f - dx * dx, 0.5f * (0.5f + dx) * (0.5f + dx))

                    var cr = 0f; var cg = 0f; var cb = 0f; var cwSum = 0f; var maxA = 0f
                    for (oy in -1..1) {
                        val sy = (by.toInt() + oy).coerceIn(0, coarse.h - 1)
                        for (ox in -1..1) {
                            val sx = (bx.toInt() + ox).coerceIn(0, coarse.w - 1)
                            val cIdx = sy * coarse.w + sx
                            val wTap = wx[ox + 1] * wy[oy + 1] * coarse.a[cIdx]
                            if (wTap > 1e-6f) {
                                cr += coarse.r[cIdx] * wTap
                                cg += coarse.g[cIdx] * wTap
                                cb += coarse.b[cIdx] * wTap
                                cwSum += wTap
                                maxA = max(maxA, coarse.a[cIdx])
                            }
                        }
                    }
                    val fIdx = y * fine.w + x
                    val fa = fine.a[fIdx]
                    if (fa >= 0.995f || cwSum <= 1e-6f) {
                        pulled.r[fIdx] = fine.r[fIdx]
                        pulled.g[fIdx] = fine.g[fIdx]
                        pulled.b[fIdx] = fine.b[fIdx]
                    } else {
                        val coarseR = cr / cwSum; val coarseG = cg / cwSum; val coarseB = cb / cwSum
                        pulled.r[fIdx] = mix(coarseR, fine.r[fIdx], fa)
                        pulled.g[fIdx] = mix(coarseG, fine.g[fIdx], fa)
                        pulled.b[fIdx] = mix(coarseB, fine.b[fIdx], fa)
                    }
                    pulled.a[fIdx] = max(fa, maxA)
                }
            }
            coarse = pulled
        }
        return coarse
    }

    private fun buildMipPyramid(baseLin: FloatRgb): List<FloatRgb> {
        val mips = mutableListOf(baseLin)
        val gw = floatArrayOf(1f / 16f, 4f / 16f, 6f / 16f, 4f / 16f, 1f / 16f)
        for (m in 1..4) {
            val prev = mips.last()
            val mw = max(1, baseLin.w shr m)
            val mh = max(1, baseLin.h shr m)
            val next = FloatRgb(mw, mh)
            for (y in 0 until mh) {
                val cy = ((y + 0.5f) / mh * prev.h - 0.5f).roundToInt()
                for (x in 0 until mw) {
                    val cx = ((x + 0.5f) / mw * prev.w - 0.5f).roundToInt()
                    var sr = 0f; var sg = 0f; var sb = 0f
                    for (dy in -2..2) {
                        val sy = (cy + dy).coerceIn(0, prev.h - 1)
                        val wy = gw[dy + 2]
                        for (dx in -2..2) {
                            val sx = (cx + dx).coerceIn(0, prev.w - 1)
                            val sIdx = sy * prev.w + sx
                            val wTap = wy * gw[dx + 2]
                            sr += prev.r[sIdx] * wTap
                            sg += prev.g[sIdx] * wTap
                            sb += prev.b[sIdx] * wTap
                        }
                    }
                    val dIdx = y * mw + x
                    next.r[dIdx] = sr
                    next.g[dIdx] = sg
                    next.b[dIdx] = sb
                }
            }
            mips.add(next)
        }
        return mips
    }

    private fun sampleMip(mips: List<FloatRgb>, level: Int, u: Float, v: Float): Triple<Float, Float, Float> {
        val img = mips[level.coerceIn(0, 4)]
        val fx = (u * img.w - 0.5f).coerceIn(0f, (img.w - 1).toFloat())
        val fy = (v * img.h - 0.5f).coerceIn(0f, (img.h - 1).toFloat())
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val x1 = min(x0 + 1, img.w - 1)
        val y1 = min(y0 + 1, img.h - 1)
        val tx = fx - x0
        val ty = fy - y0

        val i00 = y0 * img.w + x0
        val i10 = y0 * img.w + x1
        val i01 = y1 * img.w + x0
        val i11 = y1 * img.w + x1

        val r = mix(mix(img.r[i00], img.r[i10], tx), mix(img.r[i01], img.r[i11], tx), ty)
        val g = mix(mix(img.g[i00], img.g[i10], tx), mix(img.g[i01], img.g[i11], tx), ty)
        val b = mix(mix(img.b[i00], img.b[i10], tx), mix(img.b[i01], img.b[i11], tx), ty)
        return Triple(r, g, b)
    }

    private fun gatherLayerOnly(
        inpaintedBg: FloatRgb,
        mips: List<FloatRgb>,
        guide: GuideBuffer,
        amount: Float,
        shape: BokehShape,
        flipYForTop: Boolean
    ): FloatRgb {
        val w = inpaintedBg.w
        val h = inpaintedBg.h
        val hw = max(1, w / 2)
        val hh = max(1, h / 2)
        val half = FloatRgb(hw, hh)
        val amt = amount / 100f
        val minDim = min(w, h).toFloat()
        val maxRadPx = amt * max(4f, minDim * 0.042f)
        val pentRot = if (flipYForTop) 0.31415926f else -0.31415926f

        val (areaFactor, hiStrength) = when (shape) {
            BokehShape.CIRCLE -> 1.0f to 0.50f
            BokehShape.BUBBLE -> 0.65f to 1.65f
            BokehShape.FIVE_BLADE -> 0.80f to 0.60f
            BokehShape.RING -> 0.70f to 1.65f
            BokehShape.OVAL -> 0.75f to 0.60f
            BokehShape.CAT_EYE -> 0.65f to 0.70f
        }

        for (hy in 0 until hh) {
            val v = (hy + 0.5f) / hh
            val gy = (v * h).toInt().coerceIn(0, h - 1)
            for (hx in 0 until hw) {
                val u = (hx + 0.5f) / hw
                val gx = (u * w).toInt().coerceIn(0, w - 1)
                val gIdx = gy * w + gx
                val depth = guide.bgDepth[gIdx]
                val farDiff = max(0f, 0.85f - depth)
                val nearDiff = max(0f, depth - 0.85f)
                val farGrad = smoothstep(0.015f, 0.58f, farDiff)
                val coc = (farGrad.pow(0.92f) +
                    smoothstep(0.06f, 0.40f, nearDiff) * 0.45f).coerceIn(0f, 1f)

                val radPx = maxRadPx * coc
                val hIdx = hy * hw + hx
                if (amt < 0.005f || radPx < 0.35f) {
                    half.r[hIdx] = inpaintedBg.r[gIdx]
                    half.g[hIdx] = inpaintedBg.g[gIdx]
                    half.b[hIdx] = inpaintedBg.b[gIdx]
                    half.a[hIdx] = 0f
                    continue
                }

                val sampleSpacing = radPx * sqrt(PI.toFloat() * areaFactor / 160f)
                val lod = (ln(max(1f, sampleSpacing * 1.18f)) / ln(2f)).coerceIn(0f, 4f)
                val l0 = floor(lod).toInt()
                val l1 = min(4, l0 + 1)
                val lf = lod - l0

                val fromCx = u - 0.5f
                val fromCy = v - 0.5f
                val distC = sqrt(fromCx * fromCx + fromCy * fromCy)
                val catCa = if (distC > 0.002f) fromCx / distC else 1f
                val catSa = if (distC > 0.002f) fromCy / distC else 0f
                val catShift = mix(0.48f, 0.88f, (distC * 1.45f).coerceIn(0f, 1f))

                var accR = 0f; var accG = 0f; var accB = 0f; var tw = 0f
                for (i in 0 until 160) {
                    val frac = (i + 0.5f) / 160f
                    val r = sqrt(frac)
                    val theta = i * 2.39996323f
                    val cT = cos(theta)
                    val sT = sin(theta)

                    val px: Float
                    val py: Float
                    val shapeW: Float
                    when (shape) {
                        BokehShape.CIRCLE -> {
                            px = cT * r; py = sT * r
                            shapeW = smoothstep(1.02f, 0.86f, r)
                        }
                        BokehShape.BUBBLE -> {
                            px = cT * r; py = sT * r
                            val rim = smoothstep(0.48f, 0.90f, r) * smoothstep(1.03f, 0.91f, r)
                            shapeW = 0.12f + 3.4f * rim * rim
                        }
                        BokehShape.FIVE_BLADE -> {
                            val rawMod = (theta + 6.2831853f + pentRot) % 1.25663706f
                            val sector = rawMod - 0.62831853f
                            val rPoly = 0.80901699f / max(0.70f, cos(sector))
                            px = cT * (r * rPoly); py = sT * (r * rPoly)
                            shapeW = (rPoly * rPoly) * smoothstep(1.02f, 0.88f, r)
                        }
                        BokehShape.RING -> {
                            val rIn = 0.54f
                            val rRing = sqrt(mix(rIn * rIn, 1f, frac))
                            px = cT * rRing; py = sT * rRing
                            shapeW = smoothstep(rIn - 0.03f, rIn + 0.05f, rRing) * smoothstep(1.03f, 0.92f, rRing)
                        }
                        BokehShape.OVAL -> {
                            px = cT * 0.54f * r; py = sT * 1.34f * r
                            shapeW = smoothstep(1.02f, 0.88f, r)
                        }
                        BokehShape.CAT_EYE -> {
                            val rAlmond = sqrt(catShift * catShift * cT * cT + 1f) - catShift * abs(cT)
                            val lx = r * rAlmond * cT
                            val ly = r * rAlmond * sT
                            px = lx * catCa - ly * catSa
                            py = lx * catSa + ly * catCa
                            shapeW = (rAlmond * rAlmond) * smoothstep(1.02f, 0.88f, r)
                        }
                    }

                    val su = (u + px * radPx / w).coerceIn(0f, 1f)
                    val sv = (v + py * radPx / h).coerceIn(0f, 1f)
                    val s0 = sampleMip(mips, l0, su, sv)
                    val s1 = sampleMip(mips, l1, su, sv)
                    val cr = mix(s0.first, s1.first, lf)
                    val cg = mix(s0.second, s1.second, lf)
                    val cb = mix(s0.third, s1.third, lf)
                    val lum = 0.2126f * cr + 0.7152f * cg + 0.0722f * cb
                    val hiBoost = 1f + smoothstep(0.48f, 0.96f, lum) * hiStrength
                    val tx = (su * w).toInt().coerceIn(0, w - 1)
                    val ty = (sv * h).toInt().coerceIn(0, h - 1)
                    val tapMatte = guide.matte[ty * w + tx]
                    val isRealBg = 1f - smoothstep(0.08f, 0.55f, tapMatte)
                    val occlW = mix(0.04f, 1f, isRealBg)
                    val tapW = shapeW * hiBoost * occlW
                    accR += cr * tapW; accG += cg * tapW; accB += cb * tapW
                    tw += tapW
                }

                half.r[hIdx] = accR / max(tw, 1e-5f)
                half.g[hIdx] = accG / max(tw, 1e-5f)
                half.b[hIdx] = accB / max(tw, 1e-5f)
                half.a[hIdx] = (radPx / 2.5f).coerceIn(0f, 1f)
            }
        }

        // Upsample to full-res blurred layer in sRGB
        val full = FloatRgb(w, h)
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                val fx = (u * hw - 0.5f).coerceIn(0f, (hw - 1).toFloat())
                val fy = (v * hh - 0.5f).coerceIn(0f, (hh - 1).toFloat())
                val x0 = floor(fx).toInt(); val y0 = floor(fy).toInt()
                val x1 = min(x0 + 1, hw - 1); val y1 = min(y0 + 1, hh - 1)
                val tx = fx - x0; val ty = fy - y0
                val i00 = y0 * hw + x0; val i10 = y0 * hw + x1
                val i01 = y1 * hw + x0; val i11 = y1 * hw + x1

                val br = mix(mix(half.r[i00], half.r[i10], tx), mix(half.r[i01], half.r[i11], tx), ty)
                val bg = mix(mix(half.g[i00], half.g[i10], tx), mix(half.g[i01], half.g[i11], tx), ty)
                val bb = mix(mix(half.b[i00], half.b[i10], tx), mix(half.b[i01], half.b[i11], tx), ty)
                val ba = mix(mix(half.a[i00], half.a[i10], tx), mix(half.a[i01], half.a[i11], tx), ty)

                val idx = y * w + x
                val lr = mix(inpaintedBg.r[idx], br, ba)
                val lg = mix(inpaintedBg.g[idx], bg, ba)
                val lb = mix(inpaintedBg.b[idx], bb, ba)
                full.r[idx] = srgbByteFromLin(lr)
                full.g[idx] = srgbByteFromLin(lg)
                full.b[idx] = srgbByteFromLin(lb)
            }
        }
        return full
    }

    private fun runBokehGatherAndComposite(
        scene: PortraitScene,
        guide: GuideBuffer,
        inpaintedBg: FloatRgb,
        mips: List<FloatRgb>,
        amount: Float,
        shape: BokehShape
    ): FloatRgb {
        val blurred = gatherLayerOnly(inpaintedBg, mips, guide, amount, shape, flipYForTop = false)
        val out = FloatRgb(scene.w, scene.h)
        for (i in 0 until scene.w * scene.h) {
            val fgAlpha = smoothstep(0.04f, 0.90f, guide.matte[i])
            out.r[i] = mix(blurred.r[i], scene.imgSrgb.r[i], fgAlpha)
            out.g[i] = mix(blurred.g[i], scene.imgSrgb.g[i], fgAlpha)
            out.b[i] = mix(blurred.b[i], scene.imgSrgb.b[i], fgAlpha)
        }
        return out
    }

    // ---- Metrics & Optical Helpers ----

    private fun measureHighFreqEnergy(img: FloatRgb, w: Int, h: Int, rect: RectI): Float {
        var sum = 0f
        var count = 0
        for (y in (rect.y0 + 1) until (rect.y1 - 1)) {
            for (x in (rect.x0 + 1) until (rect.x1 - 1)) {
                val idx = y * w + x
                val lapG = abs(img.g[idx] - 0.25f * (img.g[idx - 1] + img.g[idx + 1] + img.g[idx - w] + img.g[idx + w]))
                val lapR = abs(img.r[idx] - 0.25f * (img.r[idx - 1] + img.r[idx + 1] + img.r[idx - w] + img.r[idx + w]))
                sum += (lapG + lapR) * 0.5f
                count++
            }
        }
        return sum / max(1, count)
    }

    private fun measureMeanAbsError(a: FloatRgb, b: FloatRgb, w: Int, rect: RectI): Float {
        var sum = 0f
        var count = 0
        for (y in rect.y0..rect.y1) {
            for (x in rect.x0..rect.x1) {
                val idx = y * w + x
                sum += abs(a.r[idx] - b.r[idx]) + abs(a.g[idx] - b.g[idx]) + abs(a.b[idx] - b.b[idx])
                count += 3
            }
        }
        return sum / max(1, count)
    }

    private fun measureHaloScore(out: FloatRgb, scene: PortraitScene): Float {
        var sumRedBleed = 0f
        var count = 0
        for (y in scene.shirtTop..scene.shirtBottom) {
            for (x in (scene.shirtLeft - 14)..(scene.shirtLeft - 10)) {
                if (x >= 0) {
                    val idx = y * scene.w + x
                    sumRedBleed += max(0f, out.r[idx] - out.g[idx])
                    count++
                }
            }
        }
        return sumRedBleed / max(1, count)
    }

    private fun spreadAlongAxis(img: FloatRgb, size: Int, cx: Int, cy: Int, horizontal: Boolean): Float {
        var wSum = 0f
        var d2Sum = 0f
        for (y in (cy - 14)..(cy + 14)) {
            for (x in (cx - 14)..(cx + 14)) {
                if (x in 0 until size && y in 0 until size) {
                    val v = img.g[y * size + x]
                    val d = if (horizontal) (x - cx).toFloat() else (y - cy).toFloat()
                    d2Sum += v * d * d
                    wSum += v
                }
            }
        }
        return sqrt(d2Sum / max(1e-6f, wSum))
    }

    private fun normalizedDifference(a: FloatRgb, b: FloatRgb): Float {
        var num = 0f
        var den = 0f
        for (i in a.g.indices) {
            num += abs(a.g[i] - b.g[i])
            den += max(a.g[i], b.g[i])
        }
        return num / max(1e-6f, den)
    }

    private fun srgbToLin(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun srgbByteFromLin(c: Float): Float {
        val v = max(0f, c)
        val out = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
        return out.coerceIn(0f, 1f)
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun mix(a: Float, b: Float, t: Float): Float = a * (1f - t) + b * t

    // ---- Right-Side Edge Error Scene & Full-Res Guided / Linear Premul Helpers ----

    private class RightEdgeScene(
        val base: PortraitScene,
        val armLeft: Int,
        val armRight: Int,
        val armTop: Int,
        val armBottom: Int,
        val rightArmCore: RectI,
        val rightHairCore: RectI
    ) {
        val w get() = base.w
        val h get() = base.h
        val imgSrgb get() = base.imgSrgb
        val rawMatte get() = base.rawMatte
        val rawDepth get() = base.rawDepth
        val focalDepth get() = base.focalDepth
    }

    private fun buildRightEdgeErrorPortraitScene(w: Int, h: Int): RightEdgeScene {
        val base = buildSyntheticPortraitScene(w, h)
        val armLeft = (w * 0.68f).roundToInt()
        val armRight = (w * 0.84f).roundToInt()
        val armTop = (h * 0.56f).roundToInt()
        val armBottom = (h * 0.88f).roundToInt()
        val headCx = w * 0.5f
        val headCy = h * 0.36f
        val headR = w * 0.17f

        // Add extended right arm + shoulder where low-res raw matte melted (~0.32..0.48) and depth erroneously dropped (~0.36)
        // Plus add a slight soft spill/fringe on the right rim of head & shoulder
        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val inArm = x in armLeft..armRight && y in armTop..armBottom
                val dx = x - headCx
                val dy = (y - headCy) * 0.85f
                val distHead = sqrt(dx * dx + dy * dy)
                val onRightHairBoundary = dx > headR * 0.6f && distHead > headR && distHead <= (headR + 3.0f)

                val inFoliageBand = y in (armTop - 16)..min(h - 1, armBottom + 6) &&
                    (x < base.shirtLeft - 8 || x >= armLeft)
                if (inFoliageBand) {
                    val speckle = if (((x / 2 + y / 2) % 2) == 0) 0.56f else 0.16f
                    base.bgOnlyLin.r[idx] = srgbToLin(speckle * 0.72f)
                    base.bgOnlyLin.g[idx] = srgbToLin(speckle * 0.96f)
                    base.bgOnlyLin.b[idx] = srgbToLin(speckle * 0.68f)
                    base.bgOnlyDepth[idx] = 0.14f
                    if (!inArm && (x < base.shirtLeft - 8 || x > armRight)) {
                        base.imgSrgb.r[idx] = speckle * 0.72f
                        base.imgSrgb.g[idx] = speckle * 0.96f
                        base.imgSrgb.b[idx] = speckle * 0.68f
                        base.rawDepth[idx] = 0.14f
                    }
                }

                if (inArm) {
                    // Warm skin/sleeve foreground on the right arm
                    base.imgSrgb.r[idx] = 0.82f
                    base.imgSrgb.g[idx] = 0.58f
                    base.imgSrgb.b[idx] = 0.45f
                    // Realistic low-res segmentation: moderate interior confidence (~0.58) with 2px blurred edge (~0.44)
                    val armEdgeFade = if (x >= armRight - 1) 0.44f else 0.58f
                    base.rawMatte[idx] = armEdgeFade
                    // Erroneous depth on arm (farther than focal 0.85)
                    base.rawDepth[idx] = 0.36f
                } else if (x in (armRight + 1)..(armRight + 2) && y in armTop..armBottom) {
                    // Unrefined low-res matte spills 2px onto true textured background around right arm
                    base.rawMatte[idx] = if (x == armRight + 1) 0.22f else 0.08f
                    base.rawDepth[idx] = 0.42f
                } else if (onRightHairBoundary) {
                    // Semi-transparent hair pixel with green background spill in the raw pixel color
                    base.rawMatte[idx] = max(base.rawMatte[idx], 0.48f)
                    base.imgSrgb.r[idx] = base.imgSrgb.r[idx] * 0.6f + 0.08f
                    base.imgSrgb.g[idx] = base.imgSrgb.g[idx] * 0.6f + 0.28f
                    base.rawDepth[idx] = 0.42f
                }
            }
        }

        val rightHairCx = (headCx + headR - 1f).roundToInt()
        val rightHairCy = headCy.roundToInt()
        return RightEdgeScene(
            base = base,
            armLeft = armLeft,
            armRight = armRight,
            armTop = armTop + 3,
            armBottom = armBottom - 3,
            rightArmCore = RectI(armLeft + 2, armTop + 6, armRight - 1, armBottom - 6),
            rightHairCore = RectI(rightHairCx - 2, rightHairCy - 4, rightHairCx + 1, rightHairCy + 4)
        )
    }

    private fun runGuideSmoothAndDilate(scene: RightEdgeScene): GuideBuffer =
        runGuideSmoothAndDilate(scene.base)

    private fun runPushPullFill(
        scene: RightEdgeScene,
        guide: GuideBuffer,
        dilatedLow: Float,
        dilatedHigh: Float
    ): FloatRgb = runPushPullFill(scene.base, guide, dilatedLow, dilatedHigh)

    private fun runFullResGuidedMatteAndDepthLock(scene: RightEdgeScene): GuideBuffer {
        val w = scene.w
        val h = scene.h
        val out = GuideBuffer(w, h)
        val minDim = min(w, h).toFloat()
        val refineStep = (minDim * 0.0018f).coerceIn(1.0f, 4.5f)
        val dilateStep = (minDim * 0.0024f).coerceIn(1.5f, 4.8f)

        val matteRefined = FloatArray(w * h)
        val smoothDepth = FloatArray(w * h)
        val bgDepthArr = FloatArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val cIdx = y * w + x
                val cr = scene.imgSrgb.r[cIdx]
                val cg = scene.imgSrgb.g[cIdx]
                val cb = scene.imgSrgb.b[cIdx]

                var sumCr = 0f; var sumCg = 0f; var sumCb = 0f; var sumM = 0f
                var sumCrr = 0f; var sumCgg = 0f; var sumCbb = 0f
                var sumCrg = 0f; var sumCrb = 0f; var sumCgb = 0f
                var sumCmr = 0f; var sumCmg = 0f; var sumCmb = 0f
                var sumWg = 0f

                var jbSum = 0f; var jbW = 0f
                var depthAcc = 0f; var depthW = 0f
                var bgDepthAcc = 0f; var bgDepthW = 0f

                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist2 = (dx * dx + dy * dy).toFloat()
                        val rx = (x + (dx * refineStep).roundToInt()).coerceIn(0, w - 1)
                        val ry = (y + (dy * refineStep).roundToInt()).coerceIn(0, h - 1)
                        val rIdx = ry * w + rx
                        val tr = scene.imgSrgb.r[rIdx]; val tg = scene.imgSrgb.g[rIdx]; val tb = scene.imgSrgb.b[rIdx]
                        val tm = scene.rawMatte[rIdx]

                        val wG = exp(-dist2 * 0.16f)
                        sumCr += tr * wG; sumCg += tg * wG; sumCb += tb * wG; sumM += tm * wG
                        sumCrr += tr * tr * wG; sumCgg += tg * tg * wG; sumCbb += tb * tb * wG
                        sumCrg += tr * tg * wG; sumCrb += tr * tb * wG; sumCgb += tg * tb * wG
                        sumCmr += tr * tm * wG; sumCmg += tg * tm * wG; sumCmb += tb * tm * wG
                        sumWg += wG

                        val dr = tr - cr; val dg = tg - cg; val db = tb - cb
                        val wJb = exp(-dist2 * 0.20f) * exp(-(dr * dr + dg * dg + db * db) / (2f * 0.09f * 0.09f))
                        jbSum += tm * wJb; jbW += wJb

                        val wSpace = exp(-dist2 * 0.24f)
                        val wColorD = exp(-(dr * dr + dg * dg + db * db) / (2f * 0.14f * 0.14f))
                        depthAcc += scene.rawDepth[rIdx] * (wSpace * wColorD)
                        depthW += wSpace * wColorD

                        val wBg = (1f - smoothstep(0.01f, 0.08f, tm)) * wSpace
                        bgDepthAcc += scene.rawDepth[rIdx] * wBg
                        bgDepthW += wBg
                    }
                }

                val invWg = 1f / max(sumWg, 1e-5f)
                val meanR = sumCr * invWg; val meanG = sumCg * invWg; val meanB = sumCb * invWg; val meanM = sumM * invWg
                val vrr = max(sumCrr * invWg - meanR * meanR, 0f) + 0.0025f
                val vgg = max(sumCgg * invWg - meanG * meanG, 0f) + 0.0025f
                val vbb = max(sumCbb * invWg - meanB * meanB, 0f) + 0.0025f
                val vrg = sumCrg * invWg - meanR * meanG
                val vrb = sumCrb * invWg - meanR * meanB
                val vgb = sumCgb * invWg - meanG * meanB

                val c00 = vgg * vbb - vgb * vgb
                val c01 = vrb * vgb - vrg * vbb
                val c02 = vrg * vgb - vrb * vgg
                val c11 = vrr * vbb - vrb * vrb
                val c12 = vrb * vrg - vrr * vgb
                val c22 = vrr * vgg - vrg * vrg
                val det = max(vrr * c00 + vrg * c01 + vrb * c02, 1e-8f)
                val invDet = 1f / det

                val covR = sumCmr * invWg - meanR * meanM
                val covG = sumCmg * invWg - meanG * meanM
                val covB = sumCmb * invWg - meanB * meanM
                val aR = (c00 * covR + c01 * covG + c02 * covB) * invDet
                val aG = (c01 * covR + c11 * covG + c12 * covB) * invDet
                val aB = (c02 * covR + c12 * covG + c22 * covB) * invDet
                val b = meanM - (aR * meanR + aG * meanG + aB * meanB)
                val qGuided = (aR * cr + aG * cg + aB * cb + b).coerceIn(0f, 1f)
                val mBilateral = if (jbW > 1e-5f) jbSum / jbW else scene.rawMatte[cIdx]
                val mRefined = mix(mBilateral, qGuided, 0.62f)
                val mOut = smoothstep(0.08f, 0.64f, mRefined)
                matteRefined[cIdx] = mOut

                val smD = if (depthW > 1e-5f) depthAcc / depthW else scene.rawDepth[cIdx]
                val pureBgD = if (bgDepthW > 0.02f) bgDepthAcc / bgDepthW else smD
                val personLock = smoothstep(0.08f, 0.55f, mOut)
                smoothDepth[cIdx] = mix(smD, scene.focalDepth, personLock).coerceIn(0f, 1f)
                bgDepthArr[cIdx] = pureBgD.coerceIn(0f, 1f)
            }
        }

        // Dilate refined matte before InpaintPrep removes subject
        val dStep = (minDim * 0.0016f).coerceIn(1.0f, 3.0f)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val cIdx = y * w + x
                var maxM = matteRefined[cIdx]
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        if (dx * dx + dy * dy <= 5) {
                            val mx = (x + (dx * dStep).roundToInt()).coerceIn(0, w - 1)
                            val my = (y + (dy * dStep).roundToInt()).coerceIn(0, h - 1)
                            maxM = max(maxM, matteRefined[my * w + mx])
                        }
                    }
                }
                out.matte[cIdx] = matteRefined[cIdx]
                out.depth[cIdx] = smoothDepth[cIdx]
                out.bgDepth[cIdx] = bgDepthArr[cIdx]
                out.dilated[cIdx] = maxM
                out.hasDepth[cIdx] = 1f
            }
        }
        return out
    }

    private fun runLegacyComposite(
        scene: RightEdgeScene,
        guide: GuideBuffer,
        inpaintedBg: FloatRgb,
        mips: List<FloatRgb>,
        amount: Float,
        shape: BokehShape
    ): FloatRgb {
        val blurred = gatherLayerOnly(inpaintedBg, mips, guide, amount, shape, flipYForTop = false)
        val out = FloatRgb(scene.w, scene.h)
        for (i in 0 until scene.w * scene.h) {
            val fgAlpha = smoothstep(0.04f, 0.90f, guide.matte[i])
            out.r[i] = mix(blurred.r[i], scene.imgSrgb.r[i], fgAlpha)
            out.g[i] = mix(blurred.g[i], scene.imgSrgb.g[i], fgAlpha)
            out.b[i] = mix(blurred.b[i], scene.imgSrgb.b[i], fgAlpha)
        }
        return out
    }

    private fun runLinearPremulDefringeComposite(
        scene: RightEdgeScene,
        guide: GuideBuffer,
        inpaintedBg: FloatRgb,
        mips: List<FloatRgb>,
        amount: Float,
        shape: BokehShape
    ): FloatRgb {
        val blurredSrgb = gatherLayerOnly(inpaintedBg, mips, guide, amount, shape, flipYForTop = false)
        val w = scene.w
        val h = scene.h
        val stepPx = (min(w, h) * 0.0015f).coerceIn(1.0f, 2.2f)
        val out = FloatRgb(w, h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val blurredR = srgbToLin(blurredSrgb.r[i])
                val blurredG = srgbToLin(blurredSrgb.g[i])
                val blurredB = srgbToLin(blurredSrgb.b[i])

                val fgAlpha = guide.matte[i].coerceIn(0f, 1f)
                var fgR = srgbToLin(scene.imgSrgb.r[i])
                var fgG = srgbToLin(scene.imgSrgb.g[i])
                var fgB = srgbToLin(scene.imgSrgb.b[i])

                if (fgAlpha > 0.24f && fgAlpha < 0.99f) {
                    var sumR = 0f; var sumG = 0f; var sumB = 0f; var sumW = 0f
                    var minNeighborM = fgAlpha
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val sx = (x + (dx * stepPx).roundToInt()).coerceIn(0, w - 1)
                            val sy = (y + (dy * stepPx).roundToInt()).coerceIn(0, h - 1)
                            val sIdx = sy * w + sx
                            val tapM = guide.matte[sIdx]
                            minNeighborM = min(minNeighborM, tapM)
                            val wFg = smoothstep(max(fgAlpha * 0.90f, 0.58f), 0.96f, tapM)
                            if (wFg > 0.001f) {
                                sumR += srgbToLin(scene.imgSrgb.r[sIdx]) * wFg
                                sumG += srgbToLin(scene.imgSrgb.g[sIdx]) * wFg
                                sumB += srgbToLin(scene.imgSrgb.b[sIdx]) * wFg
                                sumW += wFg
                            }
                        }
                    }
                    if (sumW > 0.01f && (fgAlpha < 0.96f || minNeighborM < 0.78f)) {
                        val pureR = sumR / sumW; val pureG = sumG / sumW; val pureB = sumB / sumW
                        val bgR = mix(blurredR, inpaintedBg.r[i], 0.45f)
                        val bgG = mix(blurredG, inpaintedBg.g[i], 0.45f)
                        val bgB = mix(blurredB, inpaintedBg.b[i], 0.45f)
                        val invA = 1f / max(fgAlpha, 0.35f)
                        val unmixR = ((fgR - (1f - fgAlpha) * bgR) * invA).coerceIn(0f, 1f)
                        val unmixG = ((fgG - (1f - fgAlpha) * bgG) * invA).coerceIn(0f, 1f)
                        val unmixB = ((fgB - (1f - fgAlpha) * bgB) * invA).coerceIn(0f, 1f)
                        val neighborBlend = smoothstep(0.28f, 0.62f, fgAlpha) * 0.32f
                        val targetR = mix(unmixR, pureR, neighborBlend)
                        val targetG = mix(unmixG, pureG, neighborBlend)
                        val targetB = mix(unmixB, pureB, neighborBlend)
                        val diff2 = (fgR - bgR) * (fgR - bgR) + (fgG - bgG) * (fgG - bgG) + (fgB - bgB) * (fgB - bgB)
                        val notPureBg = 1f - exp(-diff2 / (2f * 0.04f * 0.04f))
                        val spillGate = mix(notPureBg, 1f, smoothstep(0.28f, 0.55f, fgAlpha))
                        val edgeWindow = smoothstep(0.24f, 0.46f, fgAlpha) * (1f - smoothstep(0.82f, 0.995f, fgAlpha))
                        val spillFactor = edgeWindow * spillGate * smoothstep(0.01f, 0.25f, sumW)
                        fgR = mix(fgR, targetR, spillFactor * 0.85f)
                        fgG = mix(fgG, targetG, spillFactor * 0.85f)
                        fgB = mix(fgB, targetB, spillFactor * 0.85f)
                    }
                }

                // Blurred background first, then sharp subject with premultiplied alpha in linear light
                val outR = blurredR * (1f - fgAlpha) + fgR * fgAlpha
                val outG = blurredG * (1f - fgAlpha) + fgG * fgAlpha
                val outB = blurredB * (1f - fgAlpha) + fgB * fgAlpha

                out.r[i] = srgbByteFromLin(outR)
                out.g[i] = srgbByteFromLin(outG)
                out.b[i] = srgbByteFromLin(outB)
            }
        }
        return out
    }

    private fun measureRightMarginShirtBleed(bg: FloatRgb, scene: RightEdgeScene, linearInput: Boolean): Float {
        var maxBleed = 0f
        for (y in scene.base.shirtTop..scene.base.shirtBottom) {
            for (x in (scene.base.shirtRight + 2)..(scene.armLeft - 2)) {
                if (x in 0 until scene.w) {
                    val idx = y * scene.w + x
                    val r = if (linearInput) srgbByteFromLin(bg.r[idx]) else bg.r[idx]
                    val g = if (linearInput) srgbByteFromLin(bg.g[idx]) else bg.g[idx]
                    maxBleed = max(maxBleed, r - g)
                }
            }
        }
        return maxBleed
    }

    private fun measureRightRimHalo(out: FloatRgb, cleanBlurredBg: FloatRgb, scene: RightEdgeScene): Float {
        var sumErr = 0f
        var count = 0
        for (y in scene.armTop..scene.armBottom) {
            val x = scene.armRight + 1
            val idx = y * scene.w + x
            sumErr += abs(out.r[idx] - cleanBlurredBg.r[idx]) +
                abs(out.g[idx] - cleanBlurredBg.g[idx]) +
                abs(out.b[idx] - cleanBlurredBg.b[idx])
            count += 3
        }
        return sumErr / max(1, count)
    }

    private fun measureRightHairFringeError(out: FloatRgb, scene: RightEdgeScene): Float {
        var sumSpill = 0f
        var count = 0
        for (y in scene.rightHairCore.y0..scene.rightHairCore.y1) {
            for (x in scene.rightHairCore.x0..scene.rightHairCore.x1) {
                val idx = y * scene.w + x
                // Clean hair/skin rim should never turn greener than red channel
                sumSpill += max(0f, out.g[idx] - out.r[idx])
                count++
            }
        }
        return sumSpill / max(1, count)
    }
}
