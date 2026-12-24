package com.example.engine

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import com.example.domain.model.BlurDebugView
import com.example.domain.model.EditParams
import com.example.domain.model.ToneCurveParams
import com.example.engine.masking.MaskRasterizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.roundToInt

class ExposureGLRenderer : GLSurfaceView.Renderer {

    @Volatile
    private var pendingBitmap: Bitmap? = null
    @Volatile
    private var needsTextureUpload = false

    @Volatile
    private var pendingMasks: MaskRasterizer.PackedMasks? = null
    @Volatile
    private var needsMaskUpload = false
    private var hasUploadedMasks = false

    @Volatile
    private var pendingBlurMask: Bitmap? = null
    @Volatile
    private var needsBlurMaskUpload = false
    private var hasUploadedBlurMask = false

    @Volatile
    private var pendingCurveLut: Bitmap? = null
    @Volatile
    private var needsCurveUpload = false
    private var lastCurveRef: ToneCurveParams? = null

    @Volatile
    var editParams: EditParams = EditParams()
    @Volatile
    var blurDebugView: BlurDebugView = BlurDebugView.FINAL
    @Volatile
    var inCropMode: Boolean = false
    @Volatile
    var compareBefore: Boolean = false
    @Volatile
    var overlayMaskIndex: Int = -1
    @Volatile
    var zoomScale: Float = 1f
    @Volatile
    var panX: Float = 0f
    @Volatile
    var panY: Float = 0f

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var imageWidth = 1
    private var imageHeight = 1

    private var programPass1 = 0
    private var programPass2 = 0
    private var programBlurGuide = 0
    private var lensBlurPipeline = LensBlurPipeline()

    private var textureId = 0
    private var maskTex0Id = 0
    private var maskTex1Id = 0
    private var curveLutTexId = 0
    private var blurMaskTexId = 0

    private var fboId = 0
    private var fboColorTexId = 0
    private var fboGuideId = 0
    private var fboGuideTexId = 0
    private var fboWidth = 0
    private var fboHeight = 0

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val fullScreenVertexBuffer: FloatBuffer = ByteBuffer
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
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            position(0)
        }

    private val fboTexCoordBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    fun setBitmap(bitmap: Bitmap?) {
        pendingBitmap = bitmap
        if (bitmap != null) {
            imageWidth = max(1, bitmap.width)
            imageHeight = max(1, bitmap.height)
            needsTextureUpload = true
        }
    }

    fun setPackedMasks(masks: MaskRasterizer.PackedMasks?) {
        pendingMasks = masks
        needsMaskUpload = true
    }

    fun setBlurMask(bitmap: Bitmap?) {
        pendingBlurMask = bitmap
        needsBlurMaskUpload = true
    }

    fun updateCurveIfNeeded(curve: ToneCurveParams) {
        if (curve == lastCurveRef) return
        lastCurveRef = curve
        if (curve.isModified) {
            pendingCurveLut = CurveLutGenerator.generateLutBitmap(curve)
            needsCurveUpload = true
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.039f, 0.043f, 0.055f, 1f)
        programPass1 = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, ExposureShader.FRAGMENT_SHADER)
        programPass2 = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, SpatialPostShader.FRAGMENT_SHADER)
        programBlurGuide = ExposureShader.buildProgram(ExposureShader.VERTEX_SHADER, BlurGuideShader.FRAGMENT_SHADER)
        lensBlurPipeline = LensBlurPipeline()

        val texIds = IntArray(7)
        GLES20.glGenTextures(7, texIds, 0)
        textureId = texIds[0]
        maskTex0Id = texIds[1]
        maskTex1Id = texIds[2]
        curveLutTexId = texIds[3]
        blurMaskTexId = texIds[4]
        fboColorTexId = texIds[5]
        fboGuideTexId = texIds[6]

        texIds.forEach { id ->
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
        fboWidth = 0
        fboHeight = 0

        if (pendingBitmap != null) needsTextureUpload = true
        if (pendingMasks != null) needsMaskUpload = true
        if (pendingBlurMask != null) needsBlurMaskUpload = true
        if (pendingCurveLut != null) needsCurveUpload = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = max(1, width)
        surfaceHeight = max(1, height)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    private fun ensureFboSize(w: Int, h: Int) {
        if (fboId == 0 || fboColorTexId == 0 || fboGuideId == 0 || fboGuideTexId == 0) return
        if (fboWidth == w && fboHeight == h) return
        fboWidth = w
        fboHeight = h

        val prevFbo = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)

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

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
    }

    override fun onDrawFrame(gl: GL10?) {
        val bmp = pendingBitmap
        if (needsTextureUpload && bmp != null && !bmp.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            needsTextureUpload = false
        }
        if (needsMaskUpload) {
            val packed = pendingMasks
            if (packed != null && !packed.tex0.isRecycled && !packed.tex1.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex0Id)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, packed.tex0, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex1Id)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, packed.tex1, 0)
                hasUploadedMasks = true
            } else {
                hasUploadedMasks = false
            }
            needsMaskUpload = false
        }
        if (needsBlurMaskUpload) {
            val bMask = pendingBlurMask
            if (bMask != null && !bMask.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurMaskTexId)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bMask, 0)
                hasUploadedBlurMask = true
            } else {
                hasUploadedBlurMask = false
            }
            needsBlurMaskUpload = false
        }
        if (needsCurveUpload) {
            val lut = pendingCurveLut
            if (lut != null && !lut.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, curveLutTexId)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, lut, 0)
            }
            needsCurveUpload = false
        }

        if (bmp == null || programPass1 == 0 || programPass2 == 0 || textureId == 0) {
            GLES20.glClearColor(0.039f, 0.043f, 0.055f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }

        val params = editParams
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val rotatedW = if (normRot == 90 || normRot == 270) imageHeight.toFloat() else imageWidth.toFloat()
        val rotatedH = if (normRot == 90 || normRot == 270) imageWidth.toFloat() else imageHeight.toFloat()
        val rotatedAspect = rotatedW / max(1f, rotatedH)

        val cropW = max(0.02f, params.cropRight - params.cropLeft)
        val cropH = max(0.02f, params.cropBottom - params.cropTop)
        val effectiveAspect = if (inCropMode || compareBefore) {
            rotatedAspect
        } else {
            (rotatedW * cropW) / max(1f, rotatedH * cropH)
        }

        // Photo-aspect FBO size (no letterbox inside FBOs -> matches Export UV domain 1:1)
        val maxFboEdge = max(surfaceWidth, surfaceHeight).coerceIn(256, 1440)
        val photoFboW: Int
        val photoFboH: Int
        if (effectiveAspect >= 1f) {
            photoFboW = maxFboEdge
            photoFboH = max(1, (maxFboEdge / effectiveAspect).roundToInt())
        } else {
            photoFboH = maxFboEdge
            photoFboW = max(1, (maxFboEdge * effectiveAspect).roundToInt())
        }
        ensureFboSize(photoFboW, photoFboH)

        val viewAspect = surfaceWidth.toFloat() / max(1f, surfaceHeight.toFloat())
        var halfW = 1f
        var halfH = 1f
        if (effectiveAspect > viewAspect) {
            halfH = viewAspect / effectiveAspect
        } else {
            halfW = effectiveAspect / viewAspect
        }

        val zoom = if (inCropMode) 0.90f else zoomScale
        val offsetX = if (inCropMode) 0f else panX
        val offsetY = if (inCropMode) 0f else panY

        val left = -halfW * zoom + offsetX
        val right = halfW * zoom + offsetX
        val bottom = -halfH * zoom - offsetY
        val top = halfH * zoom - offsetY

        vertexBuffer.clear()
        vertexBuffer.put(floatArrayOf(left, bottom, right, bottom, left, top, right, top))
        vertexBuffer.position(0)

        val screenFbo = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, screenFbo, 0)

        // PASS 1 -> Render photo-aspect FBO (RGB = graded color, A = pixel-aligned subject/hair matte)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glViewport(0, 0, fboWidth, fboHeight)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0.039f, 0.043f, 0.055f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(programPass1)
        val pos1 = GLES20.glGetAttribLocation(programPass1, "aPosition")
        val tex1 = GLES20.glGetAttribLocation(programPass1, "aTexCoord")
        GLES20.glEnableVertexAttribArray(pos1)
        GLES20.glVertexAttribPointer(pos1, 2, GLES20.GL_FLOAT, false, 0, fullScreenVertexBuffer)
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

        ExposureShader.bindUniforms(
            program = programPass1,
            params = params,
            rotatedAspect = rotatedAspect,
            applyCrop = !inCropMode && !compareBefore,
            bypassColor = compareBefore,
            hasPackedMasks = hasUploadedMasks && params.masks.isNotEmpty(),
            hasCurveLut = params.toneCurve.isModified,
            hasBlurMask = hasUploadedBlurMask,
            overlayMaskIndex = if (compareBefore || inCropMode) -1 else overlayMaskIndex
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos1)
        GLES20.glDisableVertexAttribArray(tex1)

        val bypassSpatial = compareBefore || inCropMode
        val runBlurPipeline = !bypassSpatial && (params.blur.isModified || blurDebugView != BlurDebugView.FINAL)

        // PASS 1.5 -> Warp Matte + Depth Guide into photo-aspect FBO
        if (runBlurPipeline && hasUploadedBlurMask && programBlurGuide != 0) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboGuideId)
            GLES20.glViewport(0, 0, fboWidth, fboHeight)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glClearColor(1f, 1f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(programBlurGuide)
            val posG = GLES20.glGetAttribLocation(programBlurGuide, "aPosition")
            val texG = GLES20.glGetAttribLocation(programBlurGuide, "aTexCoord")
            GLES20.glEnableVertexAttribArray(posG)
            GLES20.glVertexAttribPointer(posG, 2, GLES20.GL_FLOAT, false, 0, fullScreenVertexBuffer)
            GLES20.glEnableVertexAttribArray(texG)
            GLES20.glVertexAttribPointer(texG, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurMaskTexId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(programBlurGuide, "uBlurMaskTex"), 0)

            BlurGuideShader.bindUniforms(
                program = programBlurGuide,
                params = params,
                rotatedAspect = rotatedAspect,
                applyCrop = true
            )
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(posG)
            GLES20.glDisableVertexAttribArray(texG)
        }

        // PASS 2A..2D -> Shared Lens Blur Pipeline (Guide Smooth + Dilate + Push-Pull Fill + Mipmaps + 160-tap Bokeh)
        if (runBlurPipeline) {
            lensBlurPipeline.execute(
                pass1TexId = fboColorTexId,
                blurGuideTexId = fboGuideTexId,
                width = fboWidth,
                height = fboHeight,
                params = params,
                hasBlurMask = hasUploadedBlurMask,
                flipYForTop = true,
                quadVertexBuffer = fullScreenVertexBuffer,
                quadTexCoordBuffer = fboTexCoordBuffer
            )
        }

        // PASS 2E -> Spatial Effects + Smooth Bokeh Upsample + Hair-Safe Composite onto Screen
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, screenFbo[0])
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES20.glClearColor(0.039f, 0.043f, 0.055f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(programPass2)
        val pos2 = GLES20.glGetAttribLocation(programPass2, "aPosition")
        val tex2 = GLES20.glGetAttribLocation(programPass2, "aTexCoord")
        GLES20.glEnableVertexAttribArray(pos2)
        GLES20.glVertexAttribPointer(pos2, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(tex2)
        GLES20.glVertexAttribPointer(tex2, 2, GLES20.GL_FLOAT, false, 0, fboTexCoordBuffer)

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
            width = fboWidth,
            height = fboHeight,
            halfWidth = if (runBlurPipeline) lensBlurPipeline.bokehHalfWidth else fboWidth,
            halfHeight = if (runBlurPipeline) lensBlurPipeline.bokehHalfHeight else fboHeight,
            bypass = bypassSpatial,
            hasBlurMask = hasUploadedBlurMask,
            debugView = if (bypassSpatial) BlurDebugView.FINAL else blurDebugView
        )
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos2)
        GLES20.glDisableVertexAttribArray(tex2)
    }

    fun computeDisplayedQuadNorm(
        viewW: Float,
        viewH: Float,
        params: EditParams,
        isCropMode: Boolean,
        zoom: Float = zoomScale,
        offsetX: Float = panX,
        offsetY: Float = panY
    ): QuadBounds {
        if (viewW <= 0f || viewH <= 0f) return QuadBounds(0f, 0f, 1f, 1f)
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val rotatedW = if (normRot == 90 || normRot == 270) imageHeight.toFloat() else imageWidth.toFloat()
        val rotatedH = if (normRot == 90 || normRot == 270) imageWidth.toFloat() else imageHeight.toFloat()
        val rotatedAspect = rotatedW / max(1f, rotatedH)

        val cropW = max(0.02f, params.cropRight - params.cropLeft)
        val cropH = max(0.02f, params.cropBottom - params.cropTop)
        val effectiveAspect = if (isCropMode) rotatedAspect else (rotatedW * cropW) / max(1f, rotatedH * cropH)
        val viewAspect = viewW / viewH

        var halfW = 1f
        var halfH = 1f
        if (effectiveAspect > viewAspect) {
            halfH = viewAspect / effectiveAspect
        } else {
            halfW = effectiveAspect / viewAspect
        }

        val effectiveZoom = if (isCropMode) 0.90f else zoom
        val effectiveOffsetX = if (isCropMode) 0f else offsetX
        val effectiveOffsetY = if (isCropMode) 0f else offsetY

        val leftNdc = -halfW * effectiveZoom + effectiveOffsetX
        val rightNdc = halfW * effectiveZoom + effectiveOffsetX
        val topNdc = halfH * effectiveZoom - effectiveOffsetY
        val bottomNdc = -halfH * effectiveZoom - effectiveOffsetY

        return QuadBounds(
            left = (leftNdc + 1f) * 0.5f,
            top = (1f - topNdc) * 0.5f,
            right = (rightNdc + 1f) * 0.5f,
            bottom = (1f - bottomNdc) * 0.5f
        )
    }

    data class QuadBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)
}
