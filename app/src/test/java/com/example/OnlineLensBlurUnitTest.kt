package com.example

import android.graphics.Color
import com.example.data.local.ExposureJsonSerializer
import com.example.domain.model.BlurParams
import com.example.domain.model.EditParams
import com.example.engine.masking.CloudflareMatteClient
import com.example.engine.masking.DepthAnythingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnlineLensBlurUnitTest {

    @Test
    fun `cloudflare quota 9422 and http 429 detection triggers fallback`() {
        assertTrue(CloudflareMatteClient.parseQuotaExhausted(429, ""))
        assertTrue(CloudflareMatteClient.parseQuotaExhausted(500, """{"code":9422,"error":"FREE_LIMIT_REACHED"}"""))
        assertTrue(CloudflareMatteClient.parseQuotaExhausted(400, "Free unique transformations by account has been exhausted (9422)"))
        assertFalse(CloudflareMatteClient.parseQuotaExhausted(200, "ok"))
        assertFalse(CloudflareMatteClient.parseQuotaExhausted(500, "transient error"))
    }

    @Test
    fun `cloudflare worker url requires https`() {
        assertTrue(CloudflareMatteClient.isValidHttpsUrl("https://exposure-lens-blur-worker.demo.workers.dev"))
        assertFalse(CloudflareMatteClient.isValidHttpsUrl("http://insecure.workers.dev"))
        assertFalse(CloudflareMatteClient.isValidHttpsUrl(""))
    }

    @Test
    fun `depth anything v2 nchw preprocessing matches imagenet normalization`() {
        val pixels = intArrayOf(
            Color.rgb(255, 0, 128),
            Color.rgb(0, 255, 0)
        )
        val buf = DepthAnythingEngine.preprocessPixelsToNchw(pixels, width = 2, height = 1)
        assertEquals(6, buf.remaining())
        // Plane R: pixel 0 (255 -> 1.0) -> (1.0 - 0.485)/0.229
        assertEquals((1.0f - 0.485f) / 0.229f, buf.get(0), 1e-4f)
        // Plane R: pixel 1 (0 -> 0.0) -> (0.0 - 0.485)/0.229
        assertEquals((0.0f - 0.485f) / 0.229f, buf.get(1), 1e-4f)
        // Plane G: pixel 1 (255 -> 1.0) -> (1.0 - 0.456)/0.224
        assertEquals((1.0f - 0.456f) / 0.224f, buf.get(3), 1e-4f)
    }

    @Test
    fun `depth normalization and subject focal plane median work accurately`() {
        val raw = FloatArray(100) { i -> i * 0.5f }
        val normalized = DepthAnythingEngine.normalizeInverseDepth(raw, raw.size)
        assertEquals(0f, normalized.first(), 0.05f)
        assertEquals(1f, normalized.last(), 0.05f)

        val matte = FloatArray(100) { i -> if (i >= 70) 0.95f else 0.05f }
        val focal = DepthAnythingEngine.computeSubjectFocalDepth(normalized, matte)
        assertTrue("Expected subject focal depth >= 0.70, got $focal", focal >= 0.70f)
    }

    @Test
    fun `edit params json round trip preserves blur depth metadata`() {
        val serializer = ExposureJsonSerializer()
        val original = EditParams(
            blur = BlurParams(
                amount = 64f,
                focusSubject = true,
                focalDepth = 0.84f,
                hasDepthMap = true,
                useOnlineAi = true,
                matteSource = "cloudflare"
            )
        )
        val json = serializer.encodeEditParams(original)
        val decoded = serializer.decodeEditParams(json)
        assertEquals(64f, decoded.blur.amount, 0.01f)
        assertEquals(0.84f, decoded.blur.focalDepth, 0.01f)
        assertTrue(decoded.blur.hasDepthMap)
        assertEquals("cloudflare", decoded.blur.matteSource)
    }
}
