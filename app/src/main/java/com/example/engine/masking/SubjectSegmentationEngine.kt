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
        val outFile = File(masksDir, "${photoId}_blur_matte.png")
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

        val n = workBmp.width * workBmp.height
        val baseMask = when {
            selfie != null && subject != null && maskCoverage(selfie) > 0.02f && maskCoverage(subject) > 0.015f -> {
                FloatArray(n) { i ->
                    val s = selfie[i]
                    val o = subject[i]
                    when {
                        // Solid interior: lock confidently
                        o > 0.60f -> max(o, s).coerceAtLeast(0.94f)
                        // Edge band around subject: let selfie assist slightly without inheriting 256x256 outer halo
                        o > 0.14f -> max(o, min(s, o * 1.45f + 0.18f))
                        // Only accept very high-confidence selfie core (e.g., stray dark beard/hair) outside subject
                        s > 0.80f -> s * 0.88f
                        else -> o * 0.5f
                    }
                }
            }
            subject != null && maskCoverage(subject) > 0.015f -> subject
            selfie != null && maskCoverage(selfie) > 0.02f -> selfie
            else -> computeGeodesicSaliencyMask(workBmp)
        }

        return GuidedMaskRefiner.refineSoftHair(
            guideBitmap = workBmp,
            rawMask = baseMask,
            radius = 8,
            eps = 0.0008f
        )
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
