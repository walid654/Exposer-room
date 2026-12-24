package com.example.engine

import android.opengl.GLES20
import com.example.domain.model.BlurDebugView
import com.example.domain.model.EditParams

/**
 * Pass 2 Fragment Shader:
 * Executes spatial filters (NR, CNR, Texture, Clarity, Sharpening) on the full-res Pass 1 FBO,
 * smoothly upsamples the mipmapped 160-tap linear-light Bokeh Gather layer via quadratic B-spline
 * filtering, and composites sharp subject/hair/beard over the inpainted blurred background
 * with zero halo. Also supports isolated debug views for Inpainted BG and Blurred Layer.
 */
object SpatialPostShader {

    const val FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uPass1Tex;
        uniform sampler2D uSmoothGuideTex;
        uniform sampler2D uInpaintTex;
        uniform sampler2D uBokehHalfTex;
        varying vec2 vTexCoord;

        uniform vec2 uTexelSize;       // (1.0/w, 1.0/h)
        uniform vec2 uHalfTexelSize;   // (1.0/halfW, 1.0/halfH)
        uniform float uBypass;         // 1.0 = bypass spatial effects (compareBefore / crop)

        // Spatial Effects: texture (-1..1), clarity (-1..1), sharpAmount (0..1.5), sharpRadius (0.5..3)
        uniform vec4 uSpatialA;
        // sharpDetail (0..1), sharpMasking (0..1), nrAmount (0..1), cnrAmount (0..1)
        uniform vec4 uSpatialB;

        // Lens Blur: amount (0..1), debugView (0=FINAL, 1=ALPHA_MATTE, 2=DEPTH_MAP, 3=INPAINTED_BG, 4=BLURRED_LAYER), focusSubject (1/0), hasBlurMask (1/0)
        uniform vec4 uBlurParams;
        // Depth metadata: focalDepth (0..1), hasDepthMap (1/0), flipYForTop (1/0), unused
        uniform vec4 uBlurDepth;

        float lumaOf(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        vec3 srgbToLinear(vec3 c) {
            vec3 clamped = max(c, vec3(0.0));
            vec3 low = clamped / 12.92;
            vec3 high = pow((clamped + 0.055) / 1.055, vec3(2.4));
            return mix(low, high, step(vec3(0.04045), clamped));
        }

        vec3 linearToSrgb(vec3 c) {
            vec3 clamped = max(c, vec3(0.0));
            vec3 low = clamped * 12.92;
            vec3 high = 1.055 * pow(clamped, vec3(1.0 / 2.4)) - 0.055;
            return clamp(mix(low, high, step(vec3(0.0031308), clamped)), 0.0, 1.0);
        }

        // Smooth 4-tap quadratic B-spline / tent upsample from half-res bokeh FBO in linear light
        vec4 sampleBokehSmooth(vec2 uv) {
            vec2 halfPx = uHalfTexelSize * 0.5;
            vec4 s0 = texture2D(uBokehHalfTex, clamp(uv + vec2(-0.5, -0.5) * uHalfTexelSize, halfPx, 1.0 - halfPx));
            vec4 s1 = texture2D(uBokehHalfTex, clamp(uv + vec2( 0.5, -0.5) * uHalfTexelSize, halfPx, 1.0 - halfPx));
            vec4 s2 = texture2D(uBokehHalfTex, clamp(uv + vec2(-0.5,  0.5) * uHalfTexelSize, halfPx, 1.0 - halfPx));
            vec4 s3 = texture2D(uBokehHalfTex, clamp(uv + vec2( 0.5,  0.5) * uHalfTexelSize, halfPx, 1.0 - halfPx));

            vec3 lin = 0.25 * (s0.rgb * s0.rgb + s1.rgb * s1.rgb + s2.rgb * s2.rgb + s3.rgb * s3.rgb);
            float smallBlend = 0.25 * (s0.a + s1.a + s2.a + s3.a);
            return vec4(lin, smallBlend);
        }

        void main() {
            vec4 center = texture2D(uPass1Tex, vTexCoord);
            if (uBypass > 0.5) {
                gl_FragColor = vec4(center.rgb, 1.0);
                return;
            }

            vec3 col = center.rgb;
            float texAmt = uSpatialA.x;
            float clarAmt = uSpatialA.y;
            float sharpAmt = uSpatialA.z;
            float sharpRad = uSpatialA.w;
            float sharpDet = uSpatialB.x;
            float sharpMask = uSpatialB.y;
            float nrAmt = uSpatialB.z;
            float cnrAmt = uSpatialB.w;

            bool needSpatial = abs(texAmt) > 0.005 || abs(clarAmt) > 0.005 ||
                               sharpAmt > 0.005 || nrAmt > 0.005 || cnrAmt > 0.005;

            if (needSpatial) {
                vec2 t1 = uTexelSize * clamp(sharpRad, 0.5, 2.5);
                vec2 t2 = uTexelSize * 2.4;

                vec3 n1 = texture2D(uPass1Tex, clamp(vTexCoord + vec2( t1.x, 0.0), 0.0, 1.0)).rgb;
                vec3 n2 = texture2D(uPass1Tex, clamp(vTexCoord + vec2(-t1.x, 0.0), 0.0, 1.0)).rgb;
                vec3 n3 = texture2D(uPass1Tex, clamp(vTexCoord + vec2(0.0,  t1.y), 0.0, 1.0)).rgb;
                vec3 n4 = texture2D(uPass1Tex, clamp(vTexCoord + vec2(0.0, -t1.y), 0.0, 1.0)).rgb;
                vec3 avgFine = (n1 + n2 + n3 + n4) * 0.25;

                vec3 w1 = texture2D(uPass1Tex, clamp(vTexCoord + vec2( t2.x,  t2.y), 0.0, 1.0)).rgb;
                vec3 w2 = texture2D(uPass1Tex, clamp(vTexCoord + vec2(-t2.x,  t2.y), 0.0, 1.0)).rgb;
                vec3 w3 = texture2D(uPass1Tex, clamp(vTexCoord + vec2( t2.x, -t2.y), 0.0, 1.0)).rgb;
                vec3 w4 = texture2D(uPass1Tex, clamp(vTexCoord + vec2(-t2.x, -t2.y), 0.0, 1.0)).rgb;
                vec3 avgWide = (w1 + w2 + w3 + w4) * 0.25;

                if (cnrAmt > 0.005) {
                    float cLuma = lumaOf(col);
                    vec3 chromaC = col - vec3(cLuma);
                    vec3 avgLuma = vec3(lumaOf(avgFine));
                    vec3 chromaAvg = avgFine - avgLuma;
                    col = clamp(vec3(cLuma) + mix(chromaC, chromaAvg, cnrAmt * 0.85), 0.0, 1.0);
                }

                if (nrAmt > 0.005) {
                    float edgeDiff = length(col - avgFine);
                    float preserve = 1.0 - smoothstep(0.03, 0.22, edgeDiff);
                    col = mix(col, avgFine, nrAmt * 0.72 * preserve);
                }

                if (abs(texAmt) > 0.005) {
                    vec3 highFreq = col - avgFine;
                    col = clamp(col + highFreq * (texAmt * 1.15), 0.0, 1.0);
                }

                if (abs(clarAmt) > 0.005) {
                    float l = lumaOf(col);
                    float midW = clamp(1.0 - abs(l - 0.5) * 1.4, 0.25, 1.0);
                    vec3 localDiff = col - avgWide;
                    col = clamp(col + localDiff * (clarAmt * 0.95 * midW), 0.0, 1.0);
                }

                if (sharpAmt > 0.005) {
                    vec3 sharpDiff = col - avgFine;
                    float edgeMag = length(n1 - n2) + length(n3 - n4);
                    float maskW = smoothstep(sharpMask * 0.05, sharpMask * 0.22 + 0.02, edgeMag);
                    float gain = sharpAmt * (0.65 + sharpDet * 0.65) * maskW;
                    col = clamp(col + sharpDiff * gain, 0.0, 1.0);
                }
            }

            float debugMode = uBlurParams.y;
            if (uBlurParams.x > 0.005 || debugMode > 0.5) {
                vec4 guide = texture2D(uSmoothGuideTex, vTexCoord);
                vec3 inpaintEnc = texture2D(uInpaintTex, vTexCoord).rgb;
                vec3 inpaintLin = inpaintEnc * inpaintEnc;

                if (debugMode > 0.5 && debugMode < 1.5) {
                    // Debug View 1: Full-resolution refined Alpha Matte
                    col = vec3(guide.r);
                } else if (debugMode > 1.5 && debugMode < 2.5) {
                    // Debug View 2: Smoothed Depth Map (whole body locked at focal depth)
                    col = vec3(guide.g);
                } else if (debugMode > 2.5 && debugMode < 3.5) {
                    // Debug View 3: Push-Pull Inpainted Background (dilated mask fill)
                    col = linearToSrgb(inpaintLin);
                } else if (debugMode > 3.5) {
                    // Debug View 4: Blurred Layer alone (without foreground compositing)
                    vec4 bokehData = sampleBokehSmooth(vTexCoord);
                    vec3 blurredLin = mix(inpaintLin, bokehData.rgb, bokehData.a);
                    col = linearToSrgb(blurredLin);
                } else if (uBlurParams.x > 0.005) {
                    // Blurred background first (linear light)
                    vec4 bokehData = sampleBokehSmooth(vTexCoord);
                    vec3 blurredLin = mix(inpaintLin, bokehData.rgb, bokehData.a);

                    if (uBlurParams.z > 0.5) {
                        if (uBlurParams.w > 0.5) {
                            float fgAlpha = clamp(guide.r, 0.0, 1.0);
                            vec3 fgLin = srgbToLinear(col);

                            // Remove background color fringes along soft matte edges (hair, beard, shoulder, arm)
                            // without bleeding foreground colors outward onto background pixels
                            if (fgAlpha > 0.24 && fgAlpha < 0.99) {
                                float minDim = min(1.0 / max(uTexelSize.x, 1e-5), 1.0 / max(uTexelSize.y, 1e-5));
                                float stepPx = clamp(minDim * 0.0015, 1.0, 2.2);
                                vec2 halfPx = uTexelSize * 0.5;
                                vec3 pureFgSum = vec3(0.0);
                                float pureFgW = 0.0;
                                float minNeighborM = fgAlpha;
                                for (int dy = -1; dy <= 1; dy++) {
                                    for (int dx = -1; dx <= 1; dx++) {
                                        if (dx == 0 && dy == 0) continue;
                                        vec2 suv = clamp(vTexCoord + vec2(float(dx), float(dy)) * stepPx * uTexelSize, halfPx, 1.0 - halfPx);
                                        float tapM = texture2D(uSmoothGuideTex, suv).r;
                                        minNeighborM = min(minNeighborM, tapM);
                                        float wFg = smoothstep(max(fgAlpha * 0.90, 0.58), 0.96, tapM);
                                        if (wFg > 0.001) {
                                            pureFgSum += srgbToLinear(texture2D(uPass1Tex, suv).rgb) * wFg;
                                            pureFgW += wFg;
                                        }
                                    }
                                }
                                if (pureFgW > 0.01 && (fgAlpha < 0.96 || minNeighborM < 0.78)) {
                                    vec3 pureFgLin = pureFgSum / pureFgW;
                                    vec3 bgEst = mix(blurredLin, inpaintLin, 0.45);
                                    vec3 unmixedFg = clamp((fgLin - (1.0 - fgAlpha) * bgEst) / max(fgAlpha, 0.35), 0.0, 1.0);
                                    float neighborBlend = smoothstep(0.28, 0.62, fgAlpha) * 0.32;
                                    vec3 targetFg = mix(unmixedFg, pureFgLin, neighborBlend);
                                    float notPureBg = 1.0 - exp(-dot(fgLin - bgEst, fgLin - bgEst) / (2.0 * 0.04 * 0.04));
                                    float spillGate = mix(notPureBg, 1.0, smoothstep(0.28, 0.55, fgAlpha));
                                    float edgeWindow = smoothstep(0.24, 0.46, fgAlpha) * (1.0 - smoothstep(0.82, 0.995, fgAlpha));
                                    float spillFactor = edgeWindow * spillGate * smoothstep(0.01, 0.25, pureFgW);
                                    fgLin = mix(fgLin, targetFg, spillFactor * 0.85);
                                }
                            }

                            // Composite in linear light: blurred background first, then sharp subject with premultiplied alpha
                            vec3 fgPremulLin = fgLin * fgAlpha;
                            vec3 outLin = blurredLin * (1.0 - fgAlpha) + fgPremulLin;
                            col = linearToSrgb(outLin);
                        } else {
                            vec2 d = (vTexCoord - 0.5) * vec2(1.0, 1.15);
                            float radialCoC = smoothstep(0.18, 0.65, length(d));
                            vec3 fgLin = srgbToLinear(col);
                            col = linearToSrgb(mix(fgLin, blurredLin, radialCoC));
                        }
                    } else {
                        bool hasDepth = (guide.a > 0.5) && (uBlurDepth.y > 0.5);
                        float softSubj = smoothstep(0.05, 0.85, guide.r);
                        float nearGrad = hasDepth ? smoothstep(0.03, 0.42, max(0.0, guide.g - 0.35)) : 1.0;
                        float fgCoC = softSubj * mix(0.40, 1.0, nearGrad);
                        vec3 fgLin = srgbToLinear(col);
                        col = linearToSrgb(mix(fgLin, blurredLin, fgCoC));
                    }
                }
            }

            gl_FragColor = vec4(col, 1.0);
        }
    """

    fun bindUniforms(
        program: Int,
        params: EditParams,
        width: Int,
        height: Int,
        halfWidth: Int,
        halfHeight: Int,
        bypass: Boolean,
        hasBlurMask: Boolean,
        debugView: BlurDebugView = BlurDebugView.FINAL
    ) {
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uTexelSize"),
            1f / width.coerceAtLeast(1),
            1f / height.coerceAtLeast(1)
        )
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uHalfTexelSize"),
            1f / halfWidth.coerceAtLeast(1),
            1f / halfHeight.coerceAtLeast(1)
        )
        GLES20.glUniform1f(
            GLES20.glGetUniformLocation(program, "uBypass"),
            if (bypass) 1f else 0f
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uSpatialA"),
            params.effects.texture / 100f,
            params.effects.clarity / 100f,
            params.detail.sharpeningAmount / 100f,
            params.detail.sharpeningRadius
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uSpatialB"),
            params.detail.sharpeningDetail / 100f,
            params.detail.sharpeningMasking / 100f,
            params.detail.noiseReduction / 100f,
            params.detail.colorNoiseReduction / 100f
        )
        val debugFloat = when (debugView) {
            BlurDebugView.FINAL -> 0f
            BlurDebugView.ALPHA_MATTE -> 1f
            BlurDebugView.DEPTH_MAP -> 2f
            BlurDebugView.INPAINTED_BG -> 3f
            BlurDebugView.BLURRED_LAYER -> 4f
        }
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uBlurParams"),
            params.blur.amount / 100f,
            debugFloat,
            if (params.blur.focusSubject) 1f else 0f,
            if (hasBlurMask) 1f else 0f
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uBlurDepth"),
            params.blur.focalDepth.coerceIn(0.05f, 0.98f),
            if (params.blur.hasDepthMap) 1f else 0f,
            0f,
            0f
        )
    }
}
