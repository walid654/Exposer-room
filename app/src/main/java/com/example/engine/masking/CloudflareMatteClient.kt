package com.example.engine.masking

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface CloudflareMatteResult {
    data class Success(
        val alphaMatte: FloatArray,
        val width: Int,
        val height: Int
    ) : CloudflareMatteResult

    data object Offline : CloudflareMatteResult
    data object NotConfigured : CloudflareMatteResult
    data object FreeLimitReached9422 : CloudflareMatteResult
    data class Error(val message: String) : CloudflareMatteResult
}

/**
 * Ephemeral client for Cloudflare Images `segment=foreground` via a Cloudflare Worker.
 * - Contains ZERO API keys or secrets (only calls the user's public Worker endpoint URL).
 * - Encodes a compact proxy JPEG in memory, uploads only after explicit user consent,
 *   and discards/zeros upload buffers immediately in `finally`.
 * - Detects Cloudflare Free plan exhaustion (HTTP 429 / error code 9422) so the caller
 *   automatically switches to on-device models.
 */
class CloudflareMatteClient(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultClient()
) {

    suspend fun fetchForegroundMatte(
        proxyBitmap: Bitmap,
        workerBaseUrl: String,
        targetWidth: Int,
        targetHeight: Int
    ): CloudflareMatteResult = withContext(Dispatchers.IO) {
        val cleanUrl = workerBaseUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank() || !isValidHttpsUrl(cleanUrl)) {
            return@withContext CloudflareMatteResult.NotConfigured
        }
        if (!NetworkStatusHelper.isOnline(context)) {
            return@withContext CloudflareMatteResult.Offline
        }

        val uploadEdge = 1536
        val upW: Int
        val upH: Int
        if (proxyBitmap.width >= proxyBitmap.height) {
            upW = min(uploadEdge, proxyBitmap.width)
            upH = max(1, (proxyBitmap.height * (upW.toFloat() / proxyBitmap.width)).roundToInt())
        } else {
            upH = min(uploadEdge, proxyBitmap.height)
            upW = max(1, (proxyBitmap.width * (upH.toFloat() / proxyBitmap.height)).roundToInt())
        }

        val scaledBmp = if (upW == proxyBitmap.width && upH == proxyBitmap.height) {
            proxyBitmap
        } else {
            Bitmap.createScaledBitmap(proxyBitmap, upW, upH, true)
        }

        var uploadBytes: ByteArray? = null
        var returnedPng: Bitmap? = null
        var resampledPng: Bitmap? = null
        try {
            val baos = ByteArrayOutputStream()
            scaledBmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            uploadBytes = baos.toByteArray()

            val endpoint = if (cleanUrl.endsWith("/segment")) cleanUrl else "$cleanUrl/segment"
            val request = Request.Builder()
                .url(endpoint)
                .post(uploadBytes.toRequestBody("image/jpeg".toMediaType()))
                .header("Accept", "image/png")
                .header("Cache-Control", "no-store")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body
                if (code == 429) {
                    return@withContext CloudflareMatteResult.FreeLimitReached9422
                }
                if (!response.isSuccessful) {
                    val errBody = body?.string().orEmpty()
                    if (errBody.contains("9422") || errBody.contains("FREE_LIMIT_REACHED", ignoreCase = true)) {
                        return@withContext CloudflareMatteResult.FreeLimitReached9422
                    }
                    return@withContext CloudflareMatteResult.Error("HTTP $code")
                }

                val respBytes = body?.bytes() ?: return@withContext CloudflareMatteResult.Error("Empty response")
                val decodeOpts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                returnedPng = BitmapFactory.decodeByteArray(respBytes, 0, respBytes.size, decodeOpts)
                    ?: return@withContext CloudflareMatteResult.Error("Invalid PNG matte")

                val matteSrc = returnedPng!!
                val aligned = if (matteSrc.width == targetWidth && matteSrc.height == targetHeight) {
                    matteSrc
                } else {
                    Bitmap.createScaledBitmap(matteSrc, targetWidth, targetHeight, true).also {
                        resampledPng = it
                    }
                }

                val pixels = IntArray(targetWidth * targetHeight)
                aligned.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
                val alpha = FloatArray(pixels.size) { i ->
                    (Color.alpha(pixels[i]) / 255f).coerceIn(0f, 1f)
                }

                CloudflareMatteResult.Success(
                    alphaMatte = alpha,
                    width = targetWidth,
                    height = targetHeight
                )
            }
        } catch (t: Throwable) {
            if (!NetworkStatusHelper.isOnline(context)) {
                CloudflareMatteResult.Offline
            } else {
                CloudflareMatteResult.Error(t.message ?: "Network error")
            }
        } finally {
            // Immediately wipe upload bytes & recycle temporary bitmaps
            uploadBytes?.fill(0)
            uploadBytes = null
            if (scaledBmp !== proxyBitmap && !scaledBmp.isRecycled) scaledBmp.recycle()
            if (resampledPng != null && resampledPng !== returnedPng && !resampledPng!!.isRecycled) {
                resampledPng!!.recycle()
            }
            if (returnedPng != null && !returnedPng!!.isRecycled) returnedPng!!.recycle()
        }
    }

    companion object {
        internal fun parseQuotaExhausted(httpCode: Int, responseBody: String): Boolean {
            return httpCode == 429 ||
                responseBody.contains("9422") ||
                responseBody.contains("FREE_LIMIT_REACHED", ignoreCase = true)
        }

        internal fun isValidHttpsUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.startsWith("https://") && lower.length > 10
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .build()
    }
}
