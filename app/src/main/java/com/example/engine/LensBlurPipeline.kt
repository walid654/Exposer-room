package com.example.engine

import android.opengl.GLES20
import com.example.domain.model.BokehShape
import com.example.domain.model.EditParams
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Shared multi-pass GPU Lens Blur engine used identically by both Preview (ExposureGLRenderer)
 * and Export (OffscreenGpuProcessor):
 * 1) Edge-aware joint bilateral depth smoothing + isotropic subject mask dilation
 * 2) Multi-scale isotropic Push-Pull pyramid background fill (zero directional streaks)
 * 3) Anti-aliased Gaussian mipmap pyramid (1/1 .. 1/16) in linear light
 * 4) Deterministic 160-tap Vogel spiral bokeh gather with 6 distinct optical aperture kernels
 */
class LensBlurPipeline {

    companion object {
        private const val MAX_PYR_LEVELS = 10
        private const val MIP_COUNT = 5 // 0..4 (1/1 .. 1/16)
    }

    private var programGuideSmooth = 0
    private var programInpaintPrep = 0
    private var programPushDown = 0
    private var programPullUp = 0
    private var programMipDown = 0
    private var programBokehGather = 0

    private var smoothGuideTexId = 0
    private var smoothGuideFboId = 0

    private val pushTexIds = IntArray(MAX_PYR_LEVELS + 1)
    private val pushFboIds = IntArray(MAX_PYR_LEVELS + 1)
    private val pullTexIds = IntArray(MAX_PYR_LEVELS)
    private val pullFboIds = IntArray(MAX_PYR_LEVELS)

    // mip 0 reuses pullTexIds[0]; 1..4 have dedicated FBOs
    private val mipTexIds = IntArray(MIP_COUNT)
    private val mipFboIds = IntArray(MIP_COUNT)

    private var bokehHalfTexId = 0
    private var bokehHalfFboId = 0

    private var allocatedW = 0
    private var allocatedH = 0
    private var activeMaxLevel = 0
    private val levelWidths = IntArray(MAX_PYR_LEVELS + 1)
    private val levelHeights = IntArray(MAX_PYR_LEVELS + 1)
    private var halfW = 1
    private var halfH = 1

    private var programsInitialized = false

    val smoothGuideTextureId: Int get() = smoothGuideTexId
    val inpaintedBgTextureId: Int get() = pullTexIds[0]
    val bokehHalfTextureId: Int get() = bokehHalfTexId
    val bokehHalfWidth: Int get() = halfW
    val bokehHalfHeight: Int get() = halfH

    fun init() {
        if (programsInitialized) return
        programGuideSmooth = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.GUIDE_SMOOTH_FRAGMENT_SHADER
        )
        programInpaintPrep = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.INPAINT_PREP_FRAGMENT_SHADER
        )
        programPushDown = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.PUSH_DOWNSAMPLE_FRAGMENT_SHADER
        )
        programPullUp = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.PULL_UPSAMPLE_FRAGMENT_SHADER
        )
        programMipDown = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.MIP_DOWNSAMPLE_FRAGMENT_SHADER
        )
        programBokehGather = ExposureShader.buildProgram(
            ExposureShader.VERTEX_SHADER,
            LensBlurShaders.BOKEH_GATHER_FRAGMENT_SHADER
        )

        val texCount = 1 + (MAX_PYR_LEVELS + 1) + MAX_PYR_LEVELS + (MIP_COUNT - 1) + 1
        val texIds = IntArray(texCount)
        GLES20.glGenTextures(texCount, texIds, 0)
        var idx = 0
        smoothGuideTexId = texIds[idx++]
        for (i in 0..MAX_PYR_LEVELS) pushTexIds[i] = texIds[idx++]
        for (i in 0 until MAX_PYR_LEVELS) pullTexIds[i] = texIds[idx++]
        mipTexIds[0] = pullTexIds[0]
        for (m in 1 until MIP_COUNT) mipTexIds[m] = texIds[idx++]
        bokehHalfTexId = texIds[idx]

        texIds.forEach { id ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        val fboCount = 1 + (MAX_PYR_LEVELS + 1) + MAX_PYR_LEVELS + (MIP_COUNT - 1) + 1
        val fboIds = IntArray(fboCount)
        GLES20.glGenFramebuffers(fboCount, fboIds, 0)
        var fIdx = 0
        smoothGuideFboId = fboIds[fIdx++]
        for (i in 0..MAX_PYR_LEVELS) pushFboIds[i] = fboIds[fIdx++]
        for (i in 0 until MAX_PYR_LEVELS) pullFboIds[i] = fboIds[fIdx++]
        mipFboIds[0] = pullFboIds[0]
        for (m in 1 until MIP_COUNT) mipFboIds[m] = fboIds[fIdx++]
        bokehHalfFboId = fboIds[fIdx]

        allocatedW = 0
        allocatedH = 0
        programsInitialized = true
    }

    private fun ensureSize(w: Int, h: Int) {
        if (!programsInitialized) init()
        if (allocatedW == w && allocatedH == h) return
        allocatedW = w
        allocatedH = h

        val prevFbo = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)

        attachTex2D(smoothGuideFboId, smoothGuideTexId, w, h)

        var cw = w
        var ch = h
        activeMaxLevel = 0
        for (k in 0..MAX_PYR_LEVELS) {
            levelWidths[k] = cw
            levelHeights[k] = ch
            attachTex2D(pushFboIds[k], pushTexIds[k], cw, ch)
            if (k < MAX_PYR_LEVELS) {
                attachTex2D(pullFboIds[k], pullTexIds[k], cw, ch)
            }
            activeMaxLevel = k
            if (max(cw, ch) <= 2) break
            cw = max(1, (cw + 1) / 2)
            ch = max(1, (ch + 1) / 2)
        }
        mipTexIds[0] = pullTexIds[0]
        mipFboIds[0] = pullFboIds[0]

        for (m in 1 until MIP_COUNT) {
            val mw = max(1, w shr m)
            val mh = max(1, h shr m)
            attachTex2D(mipFboIds[m], mipTexIds[m], mw, mh)
        }

        halfW = max(1, w / 2)
        halfH = max(1, h / 2)
        attachTex2D(bokehHalfFboId, bokehHalfTexId, halfW, halfH)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
    }

    private fun attachTex2D(fboId: Int, texId: Int, w: Int, h: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texId, 0
        )
    }

    /**
     * Executes all Lens Blur pre-passes into internal FBOs so the final SpatialPostShader
     * can cleanly upsample and composite the blurred layer.
     */
    fun execute(
        pass1TexId: Int,
        blurGuideTexId: Int,
        width: Int,
        height: Int,
        params: EditParams,
        hasBlurMask: Boolean,
        flipYForTop: Boolean,
        quadVertexBuffer: FloatBuffer,
        quadTexCoordBuffer: FloatBuffer
    ) {
        ensureSize(max(1, width), max(1, height))
        GLES20.glDisable(GLES20.GL_BLEND)

        // 1. Full-res RGB-guided matte refinement + edge-aware depth smoothing & whole-body focus lock
        drawPass(
            fboId = smoothGuideFboId,
            w = width,
            h = height,
            program = programGuideSmooth,
            vertexBuffer = quadVertexBuffer,
            texCoordBuffer = quadTexCoordBuffer
        ) { prog ->
            bindTex(prog, "uPass1Tex", 0, pass1TexId)
            bindTex(prog, "uBlurGuideTex", 1, blurGuideTexId)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uTexelSize"), 1f / width, 1f / height)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uHasBlurMask"), if (hasBlurMask) 1f else 0f)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uFocusSubject"), if (params.blur.focusSubject) 1f else 0f)
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(prog, "uFocalDepth"),
                params.blur.focalDepth.coerceIn(0.05f, 0.98f)
            )
        }

        val needInpaint = params.blur.focusSubject && hasBlurMask

        // 2. Dilate refined matte slightly & remove subject before Push-Pull background fill
        val prepTargetFbo = if (needInpaint) pushFboIds[0] else pullFboIds[0]
        drawPass(
            fboId = prepTargetFbo,
            w = width,
            h = height,
            program = programInpaintPrep,
            vertexBuffer = quadVertexBuffer,
            texCoordBuffer = quadTexCoordBuffer
        ) { prog ->
            bindTex(prog, "uPass1Tex", 0, pass1TexId)
            bindTex(prog, "uSmoothGuideTex", 1, smoothGuideTexId)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uTexelSize"), 1f / width, 1f / height)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uNeedInpaint"), if (needInpaint) 1f else 0f)
        }

        // 3. Push-Pull Pyramid Fill (only needed when Subject Focus requires hole-filling behind subject)
        if (needInpaint) {
            // PUSH phase (downscale 0 -> activeMaxLevel)
            for (k in 0 until activeMaxLevel) {
                val srcW = levelWidths[k]
                val srcH = levelHeights[k]
                val dstW = levelWidths[k + 1]
                val dstH = levelHeights[k + 1]
                drawPass(
                    fboId = pushFboIds[k + 1],
                    w = dstW,
                    h = dstH,
                    program = programPushDown,
                    vertexBuffer = quadVertexBuffer,
                    texCoordBuffer = quadTexCoordBuffer
                ) { prog ->
                    bindTex(prog, "uSrcTex", 0, pushTexIds[k])
                    GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uSrcTexelSize"), 1f / srcW, 1f / srcH)
                }
            }

            // PULL phase (upsample activeMaxLevel -> 0)
            for (k in (activeMaxLevel - 1) downTo 0) {
                val fineW = levelWidths[k]
                val fineH = levelHeights[k]
                val coarseW = levelWidths[k + 1]
                val coarseH = levelHeights[k + 1]
                val coarseTex = if (k == activeMaxLevel - 1) pushTexIds[k + 1] else pullTexIds[k + 1]
                drawPass(
                    fboId = pullFboIds[k],
                    w = fineW,
                    h = fineH,
                    program = programPullUp,
                    vertexBuffer = quadVertexBuffer,
                    texCoordBuffer = quadTexCoordBuffer
                ) { prog ->
                    bindTex(prog, "uFineTex", 0, pushTexIds[k])
                    bindTex(prog, "uCoarseTex", 1, coarseTex)
                    bindTex(prog, "uFallbackTex", 2, pass1TexId)
                    GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uCoarseTexelSize"), 1f / coarseW, 1f / coarseH)
                    GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uCoarseSize"), coarseW.toFloat(), coarseH.toFloat())
                    GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uIsFinalLevel"), if (k == 0) 1f else 0f)
                }
            }
        }

        // 4. Build anti-aliased Gaussian mipmap pyramid (1/2, 1/4, 1/8, 1/16) in linear light
        for (m in 1 until MIP_COUNT) {
            val srcW = max(1, width shr (m - 1))
            val srcH = max(1, height shr (m - 1))
            val dstW = max(1, width shr m)
            val dstH = max(1, height shr m)
            drawPass(
                fboId = mipFboIds[m],
                w = dstW,
                h = dstH,
                program = programMipDown,
                vertexBuffer = quadVertexBuffer,
                texCoordBuffer = quadTexCoordBuffer
            ) { prog ->
                bindTex(prog, "uSrcTex", 0, mipTexIds[m - 1])
                GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uSrcTexelSize"), 1f / srcW, 1f / srcH)
            }
        }

        // 5. Dense 160-tap deterministic bokeh gather at half-resolution
        val shapeFloat = when (params.blur.bokehShape) {
            BokehShape.CIRCLE -> 0f
            BokehShape.BUBBLE -> 1f
            BokehShape.FIVE_BLADE -> 2f
            BokehShape.RING -> 3f
            BokehShape.OVAL -> 4f
            BokehShape.CAT_EYE -> 5f
        }
        drawPass(
            fboId = bokehHalfFboId,
            w = halfW,
            h = halfH,
            program = programBokehGather,
            vertexBuffer = quadVertexBuffer,
            texCoordBuffer = quadTexCoordBuffer
        ) { prog ->
            bindTex(prog, "uPyr0", 0, mipTexIds[0])
            bindTex(prog, "uPyr1", 1, mipTexIds[1])
            bindTex(prog, "uPyr2", 2, mipTexIds[2])
            bindTex(prog, "uPyr3", 3, mipTexIds[3])
            bindTex(prog, "uPyr4", 4, mipTexIds[4])
            bindTex(prog, "uSmoothGuideTex", 5, smoothGuideTexId)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uFullTexelSize"), 1f / width, 1f / height)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uFullSize"), width.toFloat(), height.toFloat())
            GLES20.glUniform4f(
                GLES20.glGetUniformLocation(prog, "uBlurParams"),
                params.blur.amount / 100f,
                shapeFloat,
                if (params.blur.focusSubject) 1f else 0f,
                if (hasBlurMask) 1f else 0f
            )
            GLES20.glUniform4f(
                GLES20.glGetUniformLocation(prog, "uBlurDepth"),
                params.blur.focalDepth.coerceIn(0.05f, 0.98f),
                if (params.blur.hasDepthMap) 1f else 0f,
                if (flipYForTop) 1f else 0f,
                0f
            )
        }
    }

    private inline fun drawPass(
        fboId: Int,
        w: Int,
        h: Int,
        program: Int,
        vertexBuffer: FloatBuffer,
        texCoordBuffer: FloatBuffer,
        bindUniforms: (Int) -> Unit
    ) {
        if (program == 0 || fboId == 0) return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)

        val posLoc = GLES20.glGetAttribLocation(program, "aPosition")
        val texLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(texLoc)
        GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

        bindUniforms(program)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(texLoc)
    }

    private fun bindTex(program: Int, uniformName: String, unit: Int, texId: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, uniformName), unit)
    }

    fun release() {
        if (!programsInitialized) return
        val programs = intArrayOf(
            programGuideSmooth,
            programInpaintPrep,
            programPushDown,
            programPullUp,
            programMipDown,
            programBokehGather
        )
        programs.forEach { if (it != 0) GLES20.glDeleteProgram(it) }
        programGuideSmooth = 0
        programInpaintPrep = 0
        programPushDown = 0
        programPullUp = 0
        programMipDown = 0
        programBokehGather = 0

        val fbos = buildList {
            if (smoothGuideFboId != 0) add(smoothGuideFboId)
            pushFboIds.filter { it != 0 }.forEach { add(it) }
            pullFboIds.filter { it != 0 }.forEach { add(it) }
            for (m in 1 until MIP_COUNT) if (mipFboIds[m] != 0) add(mipFboIds[m])
            if (bokehHalfFboId != 0) add(bokehHalfFboId)
        }.toIntArray()
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos, 0)

        val texs = buildList {
            if (smoothGuideTexId != 0) add(smoothGuideTexId)
            pushTexIds.filter { it != 0 }.forEach { add(it) }
            pullTexIds.filter { it != 0 }.forEach { add(it) }
            for (m in 1 until MIP_COUNT) if (mipTexIds[m] != 0) add(mipTexIds[m])
            if (bokehHalfTexId != 0) add(bokehHalfTexId)
        }.toIntArray()
        if (texs.isNotEmpty()) GLES20.glDeleteTextures(texs.size, texs, 0)

        smoothGuideTexId = 0; smoothGuideFboId = 0
        pushTexIds.fill(0); pushFboIds.fill(0)
        pullTexIds.fill(0); pullFboIds.fill(0)
        mipTexIds.fill(0); mipFboIds.fill(0)
        bokehHalfTexId = 0; bokehHalfFboId = 0
        allocatedW = 0; allocatedH = 0
        programsInitialized = false
    }
}
