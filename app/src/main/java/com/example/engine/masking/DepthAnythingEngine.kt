package com.example.engine.masking

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

sealed interface DepthEstimationResult {
    data class Success(
        val depthMap: FloatArray,
        val width: Int,
        val height: Int,
        val focalDepth: Float
    ) : DepthEstimationResult

    data object ModelUnavailableOffline : DepthEstimationResult
    data class Error(val message: String) : DepthEstimationResult
}

/**
 * On-device relative depth estimation using **Depth Anything V2 Small** via ONNX Runtime.
 * - Input size: 518 x 518 (37 * 14, required multiple of 14 for ViT-S/14).
 * - Normalizes RGB pixels using ImageNet mean/std in NCHW FloatBuffer.
 * - Downloads and caches the ONNX model file once in `filesDir/models/` when online,
 *   never bloating the base APK and cleaning `.tmp` files immediately on failure.
 */
class DepthAnythingEngine(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultDownloadClient()
) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val cachedModelFile = File(modelsDir, MODEL_FILENAME)
    private val sessionMutex = Mutex()

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    fun isModelCached(): Boolean {
        return cachedModelFile.exists() && cachedModelFile.length() > MIN_MODEL_BYTES
    }

    suspend fun ensureModelReady(allowNetworkDownload: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (isModelCached()) return@withContext true

        // Check if bundled in APK assets (if user/dev chooses to bundle it manually)
        runCatching {
            context.assets.open("models/$MODEL_FILENAME").use { input ->
                val tmp = File(modelsDir, "$MODEL_FILENAME.tmp")
                try {
                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                    if (tmp.length() > MIN_MODEL_BYTES) {
                        tmp.renameTo(cachedModelFile)
                        return@withContext true
                    }
                } finally {
                    if (tmp.exists()) tmp.delete()
                }
            }
        }

        if (!allowNetworkDownload || !NetworkStatusHelper.isOnline(context)) {
            return@withContext false
        }

        for (url in MODEL_DOWNLOAD_URLS) {
            val tmp = File(modelsDir, "$MODEL_FILENAME.tmp")
            try {
                val request = Request.Builder().url(url).get().build()
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body ?: return@use
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                            }
                            out.flush()
                        }
                    }
                }
                if (tmp.exists() && tmp.length() > MIN_MODEL_BYTES) {
                    if (cachedModelFile.exists()) cachedModelFile.delete()
                    if (tmp.renameTo(cachedModelFile)) {
                        return@withContext true
                    }
                }
            } catch (_: Throwable) {
                // Try next mirror
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
        false
    }

    suspend fun estimateDepth(
        guideBitmap: Bitmap,
        subjectMatte: FloatArray?,
        allowNetworkDownload: Boolean
    ): DepthEstimationResult = withContext(Dispatchers.Default) {
        val ready = ensureModelReady(allowNetworkDownload)
        if (!ready) {
            return@withContext DepthEstimationResult.ModelUnavailableOffline
        }

        var resized: Bitmap? = null
        try {
            val session = getOrCreateSession()
                ?: return@withContext DepthEstimationResult.Error("Failed to initialize ONNX Runtime session")
            val env = ortEnv ?: return@withContext DepthEstimationResult.Error("ORT environment missing")

            resized = Bitmap.createScaledBitmap(guideBitmap, INPUT_SIZE, INPUT_SIZE, true)
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            resized.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

            val nchwBuffer = preprocessPixelsToNchw(pixels, INPUT_SIZE, INPUT_SIZE)
            val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            val inputName = session.inputNames.firstOrNull() ?: "pixel_values"

            val rawOutput: FloatArray = OnnxTensor.createTensor(env, nchwBuffer, shape).use { inputTensor ->
                session.run(mapOf(inputName to inputTensor)).use { results ->
                    val outTensor = results[0] as? OnnxTensor
                        ?: error("Unexpected ONNX output type")
                    val fb = outTensor.floatBuffer
                    fb.rewind()
                    val arr = FloatArray(fb.remaining())
                    fb.get(arr)
                    arr
                }
            }

            if (rawOutput.size < INPUT_SIZE * INPUT_SIZE) {
                return@withContext DepthEstimationResult.Error("Unexpected depth output shape")
            }

            val normalized518 = normalizeInverseDepth(rawOutput, INPUT_SIZE * INPUT_SIZE)
            val upscaled = resampleBilinear(
                src = normalized518,
                sw = INPUT_SIZE,
                sh = INPUT_SIZE,
                dw = guideBitmap.width,
                dh = guideBitmap.height
            )
            // Snap depth boundaries tightly to RGB edges (hair/contours) without crushing depth gradient
            val refined = GuidedMaskRefiner.refineDepthWithRgb(
                guideBitmap = guideBitmap,
                rawDepth = upscaled,
                radius = 6,
                eps = 0.0025f
            )

            val focalDepth = computeSubjectFocalDepth(refined, subjectMatte)
            DepthEstimationResult.Success(
                depthMap = refined,
                width = guideBitmap.width,
                height = guideBitmap.height,
                focalDepth = focalDepth
            )
        } catch (t: Throwable) {
            DepthEstimationResult.Error(t.message ?: "Depth inference failed")
        } finally {
            if (resized != null && resized !== guideBitmap && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    private suspend fun getOrCreateSession(): OrtSession? = sessionMutex.withLock {
        ortSession?.let { return it }
        if (!isModelCached()) return null
        return runCatching {
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(max(2, Runtime.getRuntime().availableProcessors().coerceAtMost(4)))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            env.createSession(cachedModelFile.absolutePath, opts).also { ortSession = it }
        }.getOrNull()
    }

    fun close() {
        runCatching { ortSession?.close() }
        ortSession = null
    }

    companion object {
        const val INPUT_SIZE = 518 // 37 * 14 (Depth Anything V2 ViT-S/14 canonical size)
        private const val MODEL_FILENAME = "depth_anything_v2_small_fp16.onnx"
        private const val MIN_MODEL_BYTES = 2_000_000L

        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        private val MODEL_DOWNLOAD_URLS = listOf(
            "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/main/onnx/model_fp16.onnx",
            "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/main/onnx/model_quantized.onnx",
            "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/main/onnx/model.onnx"
        )

        internal fun preprocessPixelsToNchw(pixels: IntArray, width: Int, height: Int): FloatBuffer {
            val planeSize = width * height
            val buf = FloatBuffer.allocate(3 * planeSize)
            val arr = buf.array()
            for (i in 0 until planeSize) {
                val px = pixels[i]
                val r = Color.red(px) / 255f
                val g = Color.green(px) / 255f
                val b = Color.blue(px) / 255f
                arr[i] = (r - MEAN[0]) / STD[0]
                arr[planeSize + i] = (g - MEAN[1]) / STD[1]
                arr[2 * planeSize + i] = (b - MEAN[2]) / STD[2]
            }
            buf.rewind()
            return buf
        }

        internal fun normalizeInverseDepth(raw: FloatArray, count: Int): FloatArray {
            val len = min(raw.size, count)
            if (len <= 0) return FloatArray(0)

            // Robust 1st-99th percentile clipping avoids sky/outlier spikes compressing foreground depth range
            val step = max(1, len / 4096)
            val samples = FloatArray((len + step - 1) / step)
            var sIdx = 0
            var i = 0
            while (i < len && sIdx < samples.size) {
                val v = raw[i]
                samples[sIdx++] = if (v.isFinite()) v else 0f
                i += step
            }
            samples.sort(0, sIdx)
            val lo = samples[(sIdx * 0.01f).toInt().coerceIn(0, sIdx - 1)]
            val hi = samples[(sIdx * 0.99f).toInt().coerceIn(0, sIdx - 1)]
            val span = max(1e-5f, hi - lo)

            return FloatArray(len) { idx ->
                val v = raw[idx]
                if (!v.isFinite()) 0f else ((v - lo) / span).coerceIn(0f, 1f)
            }
        }

        internal fun computeSubjectFocalDepth(depth: FloatArray, subjectMatte: FloatArray?): Float {
            if (depth.isEmpty()) return 0.78f
            if (subjectMatte == null || subjectMatte.size != depth.size) return 0.78f
            val fgValues = ArrayList<Float>(1024)
            val step = max(1, depth.size / 4096)
            var i = 0
            while (i < depth.size) {
                if (subjectMatte[i] > 0.72f) {
                    fgValues.add(depth[i])
                }
                i += step
            }
            if (fgValues.isEmpty()) return 0.78f
            fgValues.sort()
            return fgValues[fgValues.size / 2].coerceIn(0.15f, 0.98f)
        }

        private fun resampleBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
            if (sw == dw && sh == dh) return src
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

        private fun defaultDownloadClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
