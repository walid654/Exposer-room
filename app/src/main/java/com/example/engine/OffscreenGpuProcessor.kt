package com.example.engine

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import com.example.domain.model.BlurDebugView
import com.example.domain.model.EditParams
import com.example.engine.masking.MaskRasterizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Offscreen EGL14 OpenGL ES 2-Pass FBO renderer matching ExposureGLRenderer bit-for-bit
 * (including Geometry, Optics, Profiles, Tone Curve LUT, HSL Mix, Color Grading, Local Masks,
 * Effects/Detail, and Hair-Safe Lens Blur).
 */
class OffscreenGpuProcessor : AutoCloseable {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var currentW = 0
    private var currentH = 0

    private var programPass1 = 0
    private var programPass2 = 0
    private var programBlurGuide = 0
    private val lensBlurPipeline = LensBlurPipeline()
    private var textureId = 0
    private var maskTex0Id = 0
    private var maskTex1Id = 0
    private var curveLutTexId = 0
    private var blurMaskTexId = 0
    private var fboId = 0
    private var fboColorTexId = 0
    private var fboGuideId = 0
    private var fboGuideTexId = 0
    private var fboW = 0
    private var fboH = 0

    private var masksUploaded = false
    private var blurMaskUploaded = false
    private var curveLutUploaded = false

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    private val texCoordBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    private fun ensureContext(width: Int, height: Int) {
        if (display == EGL14.EGL_NO_DISPLAY) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            EGL14.eglInitialize(display, version, 0, version, 1)

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
            val config = configs[0] ?: error("No EGLConfig available")

            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            allocateSurface(config, max(1, width), max(1, height))
            EGL14.eglMakeCurrent(display, surface, surface, context)

            programPass1 = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, ExposureShader.FRAGMENT_SHADER)
            programPass2 = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, SpatialPostShader.FRAGMENT_SHADER)
            programBlurGuide = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, BlurGuideShader.FRAGMENT_SHADER)

            val ids = IntArray(7)
            GLES20.glGenTextures(7, ids, 0)
            textureId = ids[0]
            maskTex0Id = ids[1]
            maskTex1Id = ids[2]
            curveLutTexId = ids[3]
            blurMaskTexId = ids[4]
            fboColorTexId = ids[5]
            fboGuideTexId = ids[6]
            ids.forEach { id ->
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }

            val fbos = IntArray(2)
            GLES20.glGenFramebuffers(2, fbos, 0)
            fboId = fbos[0]
            fboGuideId = fbos[1]
        } else if (width != currentW || height != currentH) {
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
            val config = configs[0] ?: error("No EGLConfig available")
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            allocateSurface(config, max(1, width), max(1, height))
            EGL14.eglMakeCurrent(display, surface, surface, context)
        } else {
            EGL14.eglMakeCurrent(display, surface, surface, context)
        }
        ensureFbo(width, height)
    }

    private fun ensureFbo(w: Int, h: Int) {
        if (fboW == w && fboH == h) return
        fboW = w
        fboH = h
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboColorTexId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, fboColorTexId, 0
        )

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboGuideTexId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboGuideId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, fboGuideTexId, 0
        )

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun allocateSurface(config: EGLConfig, width: Int, height: Int) {
        val surfaceAttribs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
        surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttribs, 0)
        currentW = width
        currentH = height
    }

    fun uploadMasks(packedMasks: MaskRasterizer.PackedMasks?) {
        ensureContext(max(1, currentW), max(1, currentH))
        if (packedMasks != null && !packedMasks.tex0.isRecycled && !packedMasks.tex1.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex0Id)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, packedMasks.tex0, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex1Id)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, packedMasks.tex1, 0)
            masksUploaded = true
        } else {
            masksUploaded = false
        }
    }

    fun uploadBlurMask(blurMask: Bitmap?) {
        ensureContext(max(1, currentW), max(1, currentH))
        if (blurMask != null && !blurMask.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurMaskTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, blurMask, 0)
            blurMaskUploaded = true
        } else {
            blurMaskUploaded = false
        }
    }

    fun uploadCurveLut(lut: Bitmap?) {
        ensureContext(max(1, currentW), max(1, currentH))
        if (lut != null && !lut.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curveLutTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, lut, 0)
            curveLutUploaded = true
        } else {
            curveLutUploaded = false
        }
    }

    fun render(
        source: Bitmap,
        outWidth: Int,
        outHeight: Int,
        params: EditParams,
        applyCropAndGeometry: Boolean,
        maskSubRect: FloatArray = floatArrayOf(0f, 0f, 1f, 1f)
    ): Bitmap {
        ensureContext(outWidth, outHeight)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)

        // PASS 1 -> FBO
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glViewport(0, 0, outWidth, outHeight)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(programPass1)
        val pos1 = GLES20.glGetAttribLocation(programPass1, "aPosition")
        val tex1 = GLES20.glGetAttribLocation(programPass1, "aTexCoord")
        GLES20.glEnableVertexAttribArray(pos1)
        GLES20.glVertexAttribPointer(pos1, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(tex1)
        GLES20.glVertexAttribPointer(tex1, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass1, "uTexture"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex0Id)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass1, "uMaskTex0"), 1)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex1Id)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass1, "uMaskTex1"), 2)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE3)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curveLutTexId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass1, "uCurveLutTex"), 3)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE4)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurMaskTexId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass1, "uBlurMaskTex"), 4)

        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val rotW = if (normRot == 90 || normRot == 270) source.height.toFloat() else source.width.toFloat()
        val rotH = if (normRot == 90 || normRot == 270) source.width.toFloat() else source.height.toFloat()
        val effectiveParams = if (applyCropAndGeometry) params else params.resetCrop()

        ExposureShader.bindUniforms(
            program = programPass1,
            params = effectiveParams,
            rotatedAspect = rotW / max(1f, rotH),
            applyCrop = applyCropAndGeometry,
            bypassColor = false,
            hasPackedMasks = masksUploaded && params.masks.isNotEmpty(),
            hasCurveLut = curveLutUploaded && params.toneCurve.isModified,
            hasBlurMask = blurMaskUploaded,
            overlayMaskIndex = -1,
            maskSubRect = maskSubRect
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos1)
        GLES20.glDisableVertexAttribArray(tex1)

        // PASS 1.5 -> Warp Matte + Depth Guide into output-aligned FBO when Blur is active
        if (params.blur.isModified && blurMaskUploaded && programBlurGuide != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboGuideId)
            GLES20.glViewport(0, 0, outWidth, outHeight)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glClearColor(1f, 1f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(programBlurGuide)
            val posG = GLES20.glGetAttribLocation(programBlurGuide, "aPosition")
            val texG = GLES20.glGetAttribLocation(programBlurGuide, "aTexCoord")
            GLES20.glEnableVertexAttribArray(posG)
            GLES20.glVertexAttribPointer(posG, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
            GLES20.glEnableVertexAttribArray(texG)
            GLES20.glVertexAttribPointer(texG, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurMaskTexId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(programBlurGuide, "uBlurMaskTex"), 0)

            BlurGuideShader.bindUniforms(
                program = programBlurGuide,
                params = effectiveParams,
                rotatedAspect = rotW / max(1f, rotH),
                applyCrop = applyCropAndGeometry,
                maskSubRect = maskSubRect
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(posG)
            GLES20.glDisableVertexAttribArray(texG)
        }

        // PASS 2A..2D -> Shared Lens Blur Pipeline
        val runBlurPipeline = params.blur.isModified
        if (runBlurPipeline) {
            lensBlurPipeline.execute(
                pass1TexId = fboColorTexId,
                blurGuideTexId = fboGuideTexId,
                width = outWidth,
                height = outHeight,
                params = params,
                hasBlurMask = blurMaskUploaded,
                flipYForTop = false,
                quadVertexBuffer = vertexBuffer,
                quadTexCoordBuffer = texCoordBuffer
            )
        }

        // PASS 2E -> PBuffer Surface
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, outWidth, outHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(programPass2)
        val pos2 = GLES20.glGetAttribLocation(programPass2, "aPosition")
        val tex2 = GLES20.glGetAttribLocation(programPass2, "aTexCoord")
        GLES20.glEnableVertexAttribArray(pos2)
        GLES20.glVertexAttribPointer(pos2, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(tex2)
        GLES20.glVertexAttribPointer(tex2, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboColorTexId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass2, "uPass1Tex"), 0)

        val smoothTex = if (runBlurPipeline) lensBlurPipeline.smoothGuideTextureId else fboGuideTexId
        val inpaintTex = if (runBlurPipeline) lensBlurPipeline.inpaintedBgTextureId else fboColorTexId
        val bokehTex = if (runBlurPipeline) lensBlurPipeline.bokehHalfTextureId else fboColorTexId

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, smoothTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass2, "uSmoothGuideTex"), 1)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inpaintTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass2, "uInpaintTex"), 2)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE3)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bokehTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(programPass2, "uBokehHalfTex"), 3)

        SpatialPostShader.bindUniforms(
            program = programPass2,
            params = params,
            width = outWidth,
            height = outHeight,
            halfWidth = if (runBlurPipeline) lensBlurPipeline.bokehHalfWidth else outWidth,
            halfHeight = if (runBlurPipeline) lensBlurPipeline.bokehHalfHeight else outHeight,
            bypass = false,
            hasBlurMask = blurMaskUploaded,
            debugView = BlurDebugView.FINAL
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glFinish()
        GLES20.glDisableVertexAttribArray(pos2)
        GLES20.glDisableVertexAttribArray(tex2)

        val pixelBuffer = ByteBuffer.allocateDirect(outWidth * outHeight * 4)
            .order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, outWidth, outHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelBuffer)
        pixelBuffer.rewind()

        val result = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        result.copyPixelsFromBuffer(pixelBuffer)
        return result
    }

    override fun close() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            val fbosToDel = intArrayOf(fboId, fboGuideId).filter { it != 0 }.toIntArray()
            if (fbosToDel.isNotEmpty()) GLES20.glDeleteFramebuffers(fbosToDel.size, fbosToDel, 0)
            fboId = 0; fboGuideId = 0
            val texs = intArrayOf(
                textureId, maskTex0Id, maskTex1Id, curveLutTexId, blurMaskTexId, fboColorTexId, fboGuideTexId
            ).filter { it != 0 }.toIntArray()
            if (texs.isNotEmpty()) GLES20.glDeleteTextures(texs.size, texs, 0)
            textureId = 0; maskTex0Id = 0; maskTex1Id = 0; curveLutTexId = 0; blurMaskTexId = 0; fboColorTexId = 0; fboGuideTexId = 0
            if (programPass1 != 0) { GLES20.glDeleteProgram(programPass1); programPass1 = 0 }
            if (programPass2 != 0) { GLES20.glDeleteProgram(programPass2); programPass2 = 0 }
            if (programBlurGuide != 0) { GLES20.glDeleteProgram(programBlurGuide); programBlurGuide = 0 }
            lensBlurPipeline.release()
            if (surface != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(display, surface); surface = EGL14.EGL_NO_SURFACE }
            if (context != EGL14.EGL_NO_CONTEXT) { EGL14.eglDestroyContext(display, context); context = EGL14.EGL_NO_CONTEXT }
            EGL14.eglTerminate(display)
            display = EGL14.EGL_NO_DISPLAY
        }
    }
}
