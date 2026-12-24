package com.example.engine.masking

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.model.MaskToolType
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.PriorityQueue
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class BlurFallbackReason {
    OFFLINE,
    LIMIT_9422,
    NOT_CONFIGURED,
    CONSENT_DECLINED,
    ONLINE_ERROR
}

data class LensBlurGuideResult(
    val maskFilePath: String,
    val focalDepth: Float,
    val hasDepthMap: Boolean,
    val matteSource: String, // "cloudflare" or "on_device"
    val fallbackReason: BlurFallbackReason? = null,
    val depthUnavailableOffline: Boolean = false
)

/**
 * High-accuracy segmentation & depth orchestration engine:
 * - Local Masking: PEOPLE, SELECT_SUBJECT, SELECT_BACKGROUND, SELECT_SKY (ML Kit + Guided Filter)
 * - Hybrid Lens Blur:
 *   1) Online Subject & Hair Matte via Cloudflare Images (`segment=foreground`) when consented & online
 *      with automatic fallback to On-Device ML Kit Selfie+Subject on offline / quota (9422) / decline
 *   2) On-Device Depth Anything V2 Small (ONNX Runtime) combined with Matte into RGBA (R=matte, G=depth, B=hasDepth)
 */
class SubjectSegmentationEngine(
    context: Context,
    private val cloudflareMatteClient: CloudflareMatteClient = CloudflareMatteClient(context),
    private val depthAnythingEngine: DepthAnythingEngine = DepthAnythingEngine(context)
) {

    private val appContext = context.applicationContext
    private val masksDir = File(context.filesDir, "masks").apply { mkdirs() }

    suspend fun generateAndSaveMask(
        photoId: String,
        componentId: String,
        proxyBitmap: Bitmap,
        type: MaskToolType
    ): String = withContext(Dispatchers.Default) {
        val workW: Int
        val workH: Int
        val maxEdge = 512
        if (proxyBitmap.width >= proxyBitmap.height) {
            workW = min(maxEdge, proxyBitmap.width)
            workH = max(1, (proxyBitmap.height * (workW.toFloat() / proxyBitmap.width)).roundToInt())
        } else {
            workH = min(maxEdge, proxyBitmap.height)
            workW = max(1, (proxyBitmap.width * (workH.toFloat() / proxyBitmap.height)).roundToInt())
        }
        val workBmp = Bitmap.createScaledBitmap(proxyBitmap, workW, workH, true)

        val maskFloats = when (type) {
            MaskToolType.PEOPLE -> computePersonOrSubjectMask(workBmp, preferPeople = true)
            MaskToolType.SELECT_SUBJECT -> computePersonOrSubjectMask(workBmp, preferPeople = false)
            MaskToolType.SELECT_BACKGROUND -> {
                val subj = computePersonOrSubjectMask(workBmp, preferPeople = false)
                FloatArray(subj.size) { 1f - subj[it] }
            }
            MaskToolType.SELECT_SKY -> computeSkyMask(workBmp)
            else -> FloatArray(workW * workH) { 1f }
        }

        val outFile = File(masksDir, "${photoId}_${componentId}.png")
        saveFloatMaskAsPng(maskFloats, workW, workH, outFile)
        if (workBmp !== proxyBitmap) workBmp.recycle()
        outFile.absolutePath
    }

    /**
     * Generates a combined high-precision Lens Blur guide PNG (`R=matte, G=depth, B=hasDepth, A=255`):
     * - Subject/Hair Matte: Cloudflare BiRefNet (`segment=foreground`) when online & consented,
     *   auto-switching to On-Device ML Kit Selfie + Subject Segmentation on offline / 9422 / decline.
     * - Depth Map: On-Device Depth Anything V2 Small (ONNX Runtime 518x518 + RGB Guided Refiner).
     */
    suspend fun generateLensBlurGuide(
        photoId: String,
        proxyBitmap: Bitmap,
        useOnlineAi: Boolean,
        consentGranted: Boolean?,
        workerUrl: String
    ): LensBlurGuideResult = withContext(Dispatchers.Default) {
        val outFile = File(masksDir, "${photoId}_blur_matte_v2.png")
        val maxEdge = 1024
        val workW: Int
        val workH: Int
        if (proxyBitmap.width >= proxyBitmap.height) {
            workW = min(maxEdge, proxyBitmap.width)
            workH = max(1, (proxyBitmap.height * (workW.toFloat() / proxyBitmap.width)).roundToInt())
        } else {
            workH = min(maxEdge, proxyBitmap.height)
            workW = max(1, (proxyBitmap.width * (workH.toFloat() / proxyBitmap.height)).roundToInt())
        }
        val workBmp = Bitmap.createScaledBitmap(proxyBitmap, workW, workH, true)

        var fallbackReason: BlurFallbackReason? = null
        var matteSource = "on_device"
        var subjectMatte: FloatArray? = null

        val onlinePossible = useOnlineAi && consentGranted == true
        if (onlinePossible) {
            when (val cfResult = cloudflareMatteClient.fetchForegroundMatte(
                proxyBitmap = proxyBitmap,
                workerBaseUrl = workerUrl,
                targetWidth = workW,
                targetHeight = workH
            )) {
                is CloudflareMatteResult.Success -> {
                    subjectMatte = cfResult.alphaMatte
                    matteSource = "cloudflare"
                }
                CloudflareMatteResult.Offline -> {
                    fallbackReason = BlurFallbackReason.OFFLINE
                }
                CloudflareMatteResult.FreeLimitReached9422 -> {
                    fallbackReason = BlurFallbackReason.LIMIT_9422
                }
                CloudflareMatteResult.NotConfigured -> {
                    fallbackReason = BlurFallbackReason.NOT_CONFIGURED
                }
                is CloudflareMatteResult.Error -> {
                    fallbackReason = BlurFallbackReason.ONLINE_ERROR
                }
            }
        } else if (useOnlineAi && consentGranted == false) {
            fallbackReason = BlurFallbackReason.CONSENT_DECLINED
        } else if (!NetworkStatusHelper.isOnline(appContext)) {
            fallbackReason = BlurFallbackReason.OFFLINE
        }

        if (subjectMatte == null) {
            subjectMatte = computeOnDevicePortraitMatte(workBmp)
            matteSource = "on_device"
        }

        // Declining cloud photo upload must not block downloading the on-device Depth Anything ONNX model
        val allowModelDownload = NetworkStatusHelper.isOnline(appContext)
        val depthRes = depthAnythingEngine.estimateDepth(
            guideBitmap = workBmp,
            subjectMatte = subjectMatte,
            allowNetworkDownload = allowModelDownload
        )

        val hasDepth: Boolean
        val focalDepth: Float
        val depthArr: FloatArray
        val depthUnavailableOffline: Boolean

        when (depthRes) {
            is DepthEstimationResult.Success -> {
                hasDepth = true
                focalDepth = depthRes.focalDepth
                depthArr = depthRes.depthMap
                depthUnavailableOffline = false
            }
            DepthEstimationResult.ModelUnavailableOffline -> {
                hasDepth = false
                focalDepth = 0.78f
                depthArr = subjectMatte
                depthUnavailableOffline = true
            }
            is DepthEstimationResult.Error -> {
                hasDepth = false
                focalDepth = 0.78f
                depthArr = subjectMatte
                depthUnavailableOffline = false
            }
        }

        saveCombinedBlurGuidePng(
            matte = subjectMatte,
            depth = depthArr,
            hasDepth = hasDepth,
            w = workW,
            h = workH,
            file = outFile
        )
        if (workBmp !== proxyBitmap && !workBmp.isRecycled) workBmp.recycle()

        LensBlurGuideResult(
            maskFilePath = outFile.absolutePath,
            focalDepth = focalDepth,
            hasDepthMap = hasDepth,
            matteSource = matteSource,
            fallbackReason = fallbackReason,
            depthUnavailableOffline = depthUnavailableOffline
        )
    }

    private suspend fun computeOnDevicePortraitMatte(workBmp: Bitmap): FloatArray {
        val selfie = runSelfieSegmentation(workBmp)
        val subject = runSubjectSegmentation(workBmp)

        val w = workBmp.width
        val h = workBmp.height
        val n = w * h
        val baseMask = when {
            selfie != null && subject != null && maskCoverage(selfie) > 0.02f && maskCoverage(subject) > 0.015f -> {
                FloatArray(n) { i ->
                    val s = selfie[i]
                    val o = subject[i]
                    when {
                        // Solid subject interior: keep crisp and hole-free
                        o > 0.65f -> max(o, s).coerceAtLeast(0.95f)
                        // Boundary band: require mutual support so neither model inflates stray background noise
                        o > 0.22f -> (o * 0.68f + s * 0.32f).coerceIn(0f, 1f)
                        // Outside SubjectSegmentation: only allow very strong selfie confidence where subject is non-zero
                        o > 0.06f && s > 0.78f -> min(0.85f, o * 0.55f + s * 0.45f)
                        else -> 0f
                    }
                }
            }
            subject != null && maskCoverage(subject) > 0.015f -> subject
            selfie != null && maskCoverage(selfie) > 0.02f -> selfie
            else -> computeGeodesicSaliencyMask(workBmp)
        }

        // Remove detached background fragments/islands BEFORE edge refinement so guided filter never locks onto them
        val cleanedRaw = removeIsolatedIslandsAndFillHoles(baseMask, w, h, padPx = 4)

        val refined = GuidedMaskRefiner.refineSoftHair(
            guideBitmap = workBmp,
            rawMask = cleanedRaw,
            radius = 6,
            eps = 0.001f
        )

        // Final island pruning + ultra-low haze clamp for Lightroom-clean edges around hair and beard
        val cleanedFinal = removeIsolatedIslandsAndFillHoles(refined, w, h, padPx = 2)
        for (i in 0 until n) {
            val v = cleanedFinal[i]
            cleanedFinal[i] = when {
                v < 0.05f -> 0f
                v > 0.96f -> 1f
                else -> v
            }
        }
        return cleanedFinal
    }

    /**
     * Connected-component cleanup run on a fast <=256px grid:
     * 1) Keeps only the dominant foreground subject component(s) (>= 15% of largest area),
     *    completely erasing detached floating noise islands/confetti in the background.
     * 2) Fills small enclosed interior holes inside the head/hair/beard/clothing silhouette.
     * 3) Dilates the valid component envelope by [padPx] (on the 256px grid) with soft feathering
     *    so natural wispy hair/beard edges right next to the head are preserved untouched.
     */
    private fun removeIsolatedIslandsAndFillHoles(
        mask: FloatArray,
        w: Int,
        h: Int,
        padPx: Int
    ): FloatArray {
        if (mask.size != w * h || w <= 4 || h <= 4) return mask
        val maxGrid = 256
        val gw: Int
        val gh: Int
        if (w >= h) {
            gw = min(maxGrid, w)
            gh = max(1, (h * (gw.toFloat() / w)).roundToInt())
        } else {
            gh = min(maxGrid, h)
            gw = max(1, (w * (gh.toFloat() / h)).roundToInt())
        }
        val gn = gw * gh
        val small = resampleBilinear(mask, w, h, gw, gh)

        // 1) Label 8-connected foreground components (>= 0.42)
        val labels = IntArray(gn)
        val compSizes = ArrayList<Int>(64).apply { add(0) } // 1-indexed
        val queue = IntArray(gn)
        var nextLabel = 1

        for (i in 0 until gn) {
            if (small[i] >= 0.42f && labels[i] == 0) {
                var head = 0
                var tail = 0
                queue[tail++] = i
                labels[i] = nextLabel
                var count = 0
                while (head < tail) {
                    val cur = queue[head++]
                    count++
                    val cx = cur % gw
                    val cy = cur / gw
                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny !in 0 until gh) continue
                        val rowOff = ny * gw
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            if (nx !in 0 until gw) continue
                            val ni = rowOff + nx
                            if (labels[ni] == 0 && small[ni] >= 0.42f) {
                                labels[ni] = nextLabel
                                queue[tail++] = ni
                            }
                        }
                    }
                }
                compSizes.add(count)
                nextLabel++
            }
        }

        var maxArea = 0
        for (lbl in 1 until nextLabel) {
            if (compSizes[lbl] > maxArea) maxArea = compSizes[lbl]
        }
        if (maxArea == 0) return mask

        val minKeepArea = max(12, (maxArea * 0.15f).roundToInt())
        val keepMask = FloatArray(gn)
        for (i in 0 until gn) {
            val lbl = labels[i]
            if (lbl > 0 && compSizes[lbl] >= minKeepArea) {
                keepMask[i] = 1f
            }
        }

        // 2) Fill only small enclosed interior holes (<= 2.5% of max subject area) so genuine
        //    background gaps (e.g. between arm & torso) remain blurred while hair/face stay solid.
        val isOuterBg = BooleanArray(gn)
        var bHead = 0
        var bTail = 0
        fun seedBorder(idx: Int) {
            if (!isOuterBg[idx] && keepMask[idx] < 0.5f) {
                isOuterBg[idx] = true
                queue[bTail++] = idx
            }
        }
        for (x in 0 until gw) {
            seedBorder(x)
            seedBorder((gh - 1) * gw + x)
        }
        for (y in 0 until gh) {
            seedBorder(y * gw)
            seedBorder(y * gw + (gw - 1))
        }
        while (bHead < bTail) {
            val cur = queue[bHead++]
            val cx = cur % gw
            val cy = cur / gw
            if (cx > 0) seedBorder(cur - 1)
            if (cx < gw - 1) seedBorder(cur + 1)
            if (cy > 0) seedBorder(cur - gw)
            if (cy < gh - 1) seedBorder(cur + gw)
        }
        val maxHoleArea = max(8, (maxArea * 0.025f).roundToInt())
        val holeVisited = BooleanArray(gn)
        val holeFilled = FloatArray(gn) { keepMask[it] }
        for (i in 0 until gn) {
            if (!isOuterBg[i] && keepMask[i] < 0.5f && !holeVisited[i]) {
                var hHead = 0
                var hTail = 0
                queue[hTail++] = i
                holeVisited[i] = true
                while (hHead < hTail) {
                    val cur = queue[hHead++]
                    val cx = cur % gw
                    val cy = cur / gw
                    if (cx > 0 && !isOuterBg[cur - 1] && keepMask[cur - 1] < 0.5f && !holeVisited[cur - 1]) {
                        holeVisited[cur - 1] = true; queue[hTail++] = cur - 1
                    }
                    if (cx < gw - 1 && !isOuterBg[cur + 1] && keepMask[cur + 1] < 0.5f && !holeVisited[cur + 1]) {
                        holeVisited[cur + 1] = true; queue[hTail++] = cur + 1
                    }
                    if (cy > 0 && !isOuterBg[cur - gw] && keepMask[cur - gw] < 0.5f && !holeVisited[cur - gw]) {
                        holeVisited[cur - gw] = true; queue[hTail++] = cur - gw
                    }
                    if (cy < gh - 1 && !isOuterBg[cur + gw] && keepMask[cur + gw] < 0.5f && !holeVisited[cur + gw]) {
                        holeVisited[cur + gw] = true; queue[hTail++] = cur + gw
                    }
                }
                if (hTail <= maxHoleArea) {
                    for (k in 0 until hTail) {
                        holeFilled[queue[k]] = 1f
                    }
                }
            }
        }

        // 3) Dilate keep envelope by padPx so wispy attached hair/beard curls are preserved
        val dilated = FloatArray(gn)
        if (padPx > 0) {
            // Separable box dilation (fast O(N))
            val tmp = FloatArray(gn)
            for (y in 0 until gh) {
                val row = y * gw
                for (x in 0 until gw) {
                    var mx = 0f
                    val x0 = max(0, x - padPx)
                    val x1 = min(gw - 1, x + padPx)
                    for (xx in x0..x1) {
                        val v = holeFilled[row + xx]
                        if (v > mx) mx = v
                    }
                    tmp[row + x] = mx
                }
            }
            for (y in 0 until gh) {
                val y0 = max(0, y - padPx)
                val y1 = min(gh - 1, y + padPx)
                val row = y * gw
                for (x in 0 until gw) {
                    var mx = 0f
                    for (yy in y0..y1) {
                        val v = tmp[yy * gw + x]
                        if (v > mx) mx = v
                    }
                    dilated[row + x] = mx
                }
            }
        } else {
            System.arraycopy(holeFilled, 0, dilated, 0, gn)
        }

        val fullKeep = resampleBilinear(dilated, gw, gh, w, h)
        val fullFilled = resampleBilinear(holeFilled, gw, gh, w, h)
        return FloatArray(mask.size) { i ->
            val gated = mask[i] * fullKeep[i]
            // Gently restore interior holes inside the silhouette so face/beard/hair never show punch-through blur
            if (fullFilled[i] > 0.90f && gated < 0.72f) max(gated, fullFilled[i] * 0.92f) else gated
        }
    }

    suspend fun generatePortraitBlurMask(
        photoId: String,
        proxyBitmap: Bitmap
    ): String {
        return generateLensBlurGuide(
            photoId = photoId,
            proxyBitmap = proxyBitmap,
            useOnlineAi = false,
            consentGranted = false,
            workerUrl = ""
        ).maskFilePath
    }

    private suspend fun computePersonOrSubjectMask(workBmp: Bitmap, preferPeople: Boolean): FloatArray {
        val n = workBmp.width * workBmp.height
        var rawMask: FloatArray? = null

        if (preferPeople) {
            val selfie = runSelfieSegmentation(workBmp)
            if (selfie != null && maskCoverage(selfie) > 0.025f) {
                rawMask = selfie
            }
        }

        if (rawMask == null) {
            val subject = runSubjectSegmentation(workBmp)
            if (subject != null && maskCoverage(subject) > 0.015f) {
                rawMask = subject
            }
        }

        if (rawMask == null && !preferPeople) {
            val selfie = runSelfieSegmentation(workBmp)
            if (selfie != null && maskCoverage(selfie) > 0.025f) {
                rawMask = selfie
            }
        }

        // Geodesic Saliency + Border-Background Model fallback if Play Services ML Kit model isn't available offline
        val baseMask = rawMask ?: computeGeodesicSaliencyMask(workBmp)

        return GuidedMaskRefiner.refine(
            guideBitmap = workBmp,
            rawMask = baseMask,
            radius = 6,
            eps = 0.0035f
        )
    }

    private suspend fun computeSkyMask(workBmp: Bitmap): FloatArray {
        val w = workBmp.width
        val h = workBmp.height
        val n = w * h
        val subjectMask = computePersonOrSubjectMask(workBmp, preferPeople = false)

        val pixels = IntArray(n)
        workBmp.getPixels(pixels, 0, w, 0, 0, w, h)

        // Estimate dominant top-row sky color prototype
        val topRows = max(2, h / 14)
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var topCount = 0
        for (y in 0 until topRows) {
            for (x in 0 until w) {
                val idx = y * w + x
                if (subjectMask[idx] < 0.4f) {
                    val px = pixels[idx]
                    rSum += Color.red(px)
                    gSum += Color.green(px)
                    bSum += Color.blue(px)
                    topCount++
                }
            }
        }
        val refR = if (topCount > 0) (rSum / topCount).toFloat() else 140f
        val refG = if (topCount > 0) (gSum / topCount).toFloat() else 185f
        val refB = if (topCount > 0) (bSum / topCount).toFloat() else 235f

        // Compute sky score combining chromatic similarity, brightness/blue ratio, and vertical position
        val skyProb = FloatArray(n)
        val hsv = FloatArray(3)
        for (y in 0 until h) {
            val yNorm = y.toFloat() / max(1, h - 1)
            val verticalPrior = (1f - (yNorm / 0.72f)).coerceIn(0f, 1f)
            for (x in 0 until w) {
                val idx = y * w + x
                if (subjectMask[idx] > 0.55f) {
                    skyProb[idx] = 0f
                    continue
                }
                val px = pixels[idx]
                val r = Color.red(px).toFloat()
                val g = Color.green(px).toFloat()
                val b = Color.blue(px).toFloat()
                Color.RGBToHSV(r.toInt(), g.toInt(), b.toInt(), hsv)

                val distToTop = sqrt((r - refR) * (r - refR) + (g - refG) * (g - refG) + (b - refB) * (b - refB)) / 255f
                val simTop = exp(-distToTop * 3.8f)

                val isBlueSky = hsv[0] in 175f..245f && hsv[1] > 0.12f && hsv[2] > 0.25f
                val isOvercastOrSunset = (hsv[2] > 0.58f && hsv[1] < 0.35f) ||
                    (hsv[0] in 12f..55f && hsv[2] > 0.55f)
                val colorBonus = when {
                    isBlueSky -> 1.0f
                    isOvercastOrSunset -> 0.78f
                    else -> 0.30f
                }

                skyProb[idx] = (verticalPrior * (0.62f * simTop + 0.38f * colorBonus) * (1f - subjectMask[idx])).coerceIn(0f, 1f)
            }
        }

        // Propagate connectivity from top edge so interior blue shirts/floors don't falsely select as sky
        val connected = FloatArray(n)
        val queue = ArrayDeque<Int>(w * 4)
        for (x in 0 until w) {
            if (skyProb[x] > 0.30f) {
                connected[x] = skyProb[x]
                queue.addLast(x)
            }
        }
        val dirs = intArrayOf(-1, 1, -w, w)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val cx = cur % w
            val cy = cur / w
            val curVal = connected[cur]
            for (d in dirs) {
                val nx = cx + when (d) { -1 -> -1; 1 -> 1; else -> 0 }
                val ny = cy + when (d) { -w -> -1; w -> 1; else -> 0 }
                if (nx in 0 until w && ny in 0 until h) {
                    val ni = ny * w + nx
                    val nextVal = min(curVal, skyProb[ni])
                    if (nextVal > 0.22f && nextVal > connected[ni] + 0.02f) {
                        connected[ni] = nextVal
                        queue.addLast(ni)
                    }
                }
            }
        }

        return GuidedMaskRefiner.refine(
            guideBitmap = workBmp,
            rawMask = connected,
            radius = 6,
            eps = 0.003f
        )
    }

    private suspend fun runSubjectSegmentation(bitmap: Bitmap): FloatArray? =
        suspendCancellableCoroutine { cont ->
            val options = SubjectSegmenterOptions.Builder()
                .enableForegroundConfidenceMask()
                .build()
            val segmenter = SubjectSegmentation.getClient(options)
            val input = InputImage.fromBitmap(bitmap, 0)
            segmenter.process(input)
                .addOnSuccessListener { result ->
                    val maskBuf = result.foregroundConfidenceMask
                    if (maskBuf != null) {
                        maskBuf.rewind()
                        val arr = FloatArray(bitmap.width * bitmap.height)
                        val count = min(arr.size, maskBuf.remaining())
                        for (i in 0 until count) {
                            arr[i] = maskBuf.get().coerceIn(0f, 1f)
                        }
                        runCatching { segmenter.close() }
                        if (cont.isActive) cont.resume(arr)
                    } else {
                        runCatching { segmenter.close() }
                        if (cont.isActive) cont.resume(null)
                    }
                }
                .addOnFailureListener {
                    runCatching { segmenter.close() }
                    if (cont.isActive) cont.resume(null)
                }
        }

    private suspend fun runSelfieSegmentation(bitmap: Bitmap): FloatArray? =
        suspendCancellableCoroutine { cont ->
            val options = SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
            val segmenter = Segmentation.getClient(options)
            val input = InputImage.fromBitmap(bitmap, 0)
            segmenter.process(input)
                .addOnSuccessListener { segMask ->
                    val buf = segMask.buffer
                    val mw = segMask.width
                    val mh = segMask.height
                    buf.rewind()
                    val raw = FloatArray(mw * mh)
                    for (i in raw.indices) {
                        raw[i] = buf.getFloat().coerceIn(0f, 1f)
                    }
                    val scaled = if (mw == bitmap.width && mh == bitmap.height) {
                        raw
                    } else {
                        resampleBilinear(raw, mw, mh, bitmap.width, bitmap.height)
                    }
                    runCatching { segmenter.close() }
                    if (cont.isActive) cont.resume(scaled)
                }
                .addOnFailureListener {
                    runCatching { segmenter.close() }
                    if (cont.isActive) cont.resume(null)
                }
        }

    /**
     * Border-seeded geodesic saliency & color-contrast fallback segmentation.
     * Runs on a 128px grid with edge barriers so foreground characters/objects stay separated from
     * architectural or scenic backgrounds even without Play Services model download.
     */
    private fun computeGeodesicSaliencyMask(workBmp: Bitmap): FloatArray {
        val sw = min(128, workBmp.width)
        val sh = max(1, (workBmp.height * (sw.toFloat() / workBmp.width)).roundToInt())
        val small = Bitmap.createScaledBitmap(workBmp, sw, sh, true)
        val n = sw * sh
        val pixels = IntArray(n)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        small.recycle()

        val rArr = FloatArray(n) { Color.red(pixels[it]) / 255f }
        val gArr = FloatArray(n) { Color.green(pixels[it]) / 255f }
        val bArr = FloatArray(n) { Color.blue(pixels[it]) / 255f }

        // Mean border color
        var br = 0f
        var bg = 0f
        var bb = 0f
        var bCount = 0
        for (y in 0 until sh) {
            for (x in 0 until sw) {
                if (x < 3 || x >= sw - 3 || y < 3) {
                    val idx = y * sw + x
                    br += rArr[idx]; bg += gArr[idx]; bb += bArr[idx]
                    bCount++
                }
            }
        }
        br /= max(1, bCount); bg /= max(1, bCount); bb /= max(1, bCount)

        // Geodesic distance from left/right/top image borders weighted by color gradient + border contrast
        val dist = FloatArray(n) { Float.MAX_VALUE }
        data class Node(val idx: Int, val d: Float) : Comparable<Node> {
            override fun compareTo(other: Node) = d.compareTo(other.d)
        }
        val pq = PriorityQueue<Node>()
        for (x in 0 until sw) {
            dist[x] = 0f; pq.add(Node(x, 0f))
        }
        for (y in 0 until sh) {
            val l = y * sw
            val r = y * sw + sw - 1
            dist[l] = 0f; pq.add(Node(l, 0f))
            dist[r] = 0f; pq.add(Node(r, 0f))
        }

        val dx = intArrayOf(-1, 1, 0, 0)
        val dy = intArrayOf(0, 0, -1, 1)
        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (cur.d > dist[cur.idx]) continue
            val cx = cur.idx % sw
            val cy = cur.idx / sw
            for (k in 0 until 4) {
                val nx = cx + dx[k]
                val ny = cy + dy[k]
                if (nx in 0 until sw && ny in 0 until sh) {
                    val ni = ny * sw + nx
                    val edgeCost = abs(rArr[ni] - rArr[cur.idx]) +
                        abs(gArr[ni] - gArr[cur.idx]) +
                        abs(bArr[ni] - bArr[cur.idx])
                    val borderDiff = hypot(
                        (rArr[ni] - br).toDouble(),
                        hypot((gArr[ni] - bg).toDouble(), (bArr[ni] - bb).toDouble())
                    ).toFloat()
                    val step = 0.015f + edgeCost * 2.2f + borderDiff * 0.14f
                    val nd = cur.d + step
                    if (nd < dist[ni]) {
                        dist[ni] = nd
                        pq.add(Node(ni, nd))
                    }
                }
            }
        }

        var maxD = 0.001f
        for (v in dist) if (v < Float.MAX_VALUE) maxD = max(maxD, v)
        val raw = FloatArray(n) { i ->
            val xNorm = (i % sw).toFloat() / max(1, sw - 1) - 0.5f
            val yNorm = (i / sw).toFloat() / max(1, sh - 1) - 0.55f
            val centerBias = exp(-(xNorm * xNorm * 4.5f + yNorm * yNorm * 3.0f))
            val geo = (dist[i] / maxD).coerceIn(0f, 1f)
            (geo * 1.45f + centerBias * 0.25f).coerceIn(0f, 1f)
        }
        return resampleBilinear(raw, sw, sh, workBmp.width, workBmp.height)
    }

    private fun maskCoverage(mask: FloatArray): Float {
        var sum = 0f
        for (v in mask) if (v > 0.5f) sum += 1f
        return sum / max(1, mask.size)
    }

    private fun resampleBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        val out = FloatArray(dw * dh)
        for (y in 0 until dh) {
            val fy = (y.toFloat() / max(1, dh - 1)) * (sh - 1)
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(sh - 1, y0 + 1)
            val wy = fy - y0
            for (x in 0 until dw) {
                val fx = (x.toFloat() / max(1, dw - 1)) * (sw - 1)
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(sw - 1, x0 + 1)
                val wx = fx - x0
                val v00 = src[y0 * sw + x0]
                val v10 = src[y0 * sw + x1]
                val v01 = src[y1 * sw + x0]
                val v11 = src[y1 * sw + x1]
                val top = v00 + (v10 - v00) * wx
                val bot = v01 + (v11 - v01) * wx
                out[y * dw + x] = top + (bot - top) * wy
            }
        }
        return out
    }

    private fun saveFloatMaskAsPng(mask: FloatArray, w: Int, h: Int, file: File) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val v = (mask[i].coerceIn(0f, 1f) * 255f).roundToInt()
            pixels[i] = Color.argb(255, v, v, v)
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
    }

    private fun saveCombinedBlurGuidePng(
        matte: FloatArray,
        depth: FloatArray,
        hasDepth: Boolean,
        w: Int,
        h: Int,
        file: File
    ) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val bFlag = if (hasDepth) 255 else 0
        for (i in pixels.indices) {
            val r = (matte[i].coerceIn(0f, 1f) * 255f).roundToInt()
            val g = (depth[i].coerceIn(0f, 1f) * 255f).roundToInt()
            pixels[i] = Color.argb(255, r, g, bFlag)
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
    }
}
