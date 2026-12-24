package com.example.engine

import android.opengl.GLES20
import com.example.domain.model.BokehShape
import com.example.domain.model.EditParams

/**
 * Pass 2 Fragment Shader:
 * Reads Pass 1 FBO (`uPass1Tex`, RGB = color-graded pixel, A = subject matte fallback)
 * and pixel-aligned Blur Guide FBO (`uBlurGuideTex`, R = Subject/Hair Matte, G = Depth Anything V2 Depth, B = hasDepth).
 * Executes spatial filters + Hair-Safe Depth-Aware Lens Blur Bokeh with zero foreground halo.
 */
object SpatialPostShader {

    const val FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uPass1Tex;
        uniform sampler2D uBlurGuideTex;
        varying vec2 vTexCoord;

        uniform vec2 uTexelSize;       // (1.0/w, 1.0/h)
        uniform float uBypass;         // 1.0 = bypass spatial effects (compareBefore / crop)

        // Spatial Effects: texture (-1..1), clarity (-1..1), sharpAmount (0..1.5), sharpRadius (0.5..3)
        uniform vec4 uSpatialA;
        // sharpDetail (0..1), sharpMasking (0..1), nrAmount (0..1), cnrAmount (0..1)
        uniform vec4 uSpatialB;

        // Lens Blur: amount (0..1), bokehShape (0..5), focusSubject (1/0), hasBlurMask (1/0)
        uniform vec4 uBlurParams;
        // Depth metadata: focalDepth (0..1), hasDepthMap (1/0), unused, unused
        uniform vec4 uBlurDepth;

        float lumaOf(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        float computeCoC(vec4 guide, float fallbackAlpha, vec2 uv) {
            if (uBlurParams.w < 0.5) {
                vec2 d = (uv - 0.5) * vec2(1.0, 1.15);
                return smoothstep(0.18, 0.65, length(d));
            }
            float matte = guide.r;
            float depth = guide.g;
            bool hasDepth = (guide.b > 0.5) && (uBlurDepth.y > 0.5);

            if (uBlurParams.z > 0.5) {
                // Subject Focus: keep interior & wispy hair crisp, blur background scaled by depth distance
                float softSubj = smoothstep(0.05, 0.90, matte);
                float depthGrad = hasDepth
                    ? smoothstep(0.03, 0.48, max(0.0, uBlurDepth.x - depth))
                    : 1.0;
                // Keep foreground plane coherent while ensuring background immediately behind hair softly blurs
                float planeFactor = hasDepth ? mix(0.22, 1.0, depthGrad) : 1.0;
                return (1.0 - softSubj) * planeFactor;
            } else {
                // Background Focus: keep background sharp, blur foreground subject/objects scaled by near depth
                float softSubj = smoothstep(0.08, 0.88, matte);
                float nearGrad = hasDepth
                    ? smoothstep(0.03, 0.42, max(0.0, depth - 0.35))
                    : 1.0;
                return softSubj * mix(0.40, 1.0, nearGrad);
            }
        }

        vec3 applyLensBlur(vec4 centerSample, vec4 centerGuide, vec2 uv) {
            float amt = uBlurParams.x;
            if (amt < 0.005) return centerSample.rgb;

            float centerCoC = computeCoC(centerGuide, centerSample.a, uv);
            if (centerCoC < 0.015) return centerSample.rgb;

            float centerMatte = centerGuide.r;
            float shape = uBlurParams.y;
            float minDim = min(1.0 / max(uTexelSize.x, 0.0001), 1.0 / max(uTexelSize.y, 0.0001));
            float maxRadPx = amt * max(16.0, minDim * 0.042);
            float radPx = maxRadPx * centerCoC;

            vec2 aspectStretch = vec2(1.0, 1.0);
            if (shape > 3.5 && shape < 4.5) {
                aspectStretch = vec2(0.72, 1.28);
            } else if (shape > 4.5) {
                vec2 fromCenter = uv - 0.5;
                float edgeFactor = clamp(length(fromCenter) * 1.4, 0.0, 1.0);
                aspectStretch = mix(vec2(1.0, 1.0), vec2(0.68, 1.18), edgeFactor);
            }

            vec3 acc = vec3(0.0);
            float totalW = 0.0;

            // 16 optical golden-angle bokeh taps across 2 rings for creamy bokeh without halo
            for (int i = 0; i < 16; i++) {
                float fi = float(i);
                float angle = fi * 2.3999632;
                float ringFrac = (fi < 6.0) ? 0.42 : ((fi < 11.0) ? 0.72 : 1.0);

                float bladeMod = 1.0;
                if (shape > 1.5 && shape < 2.5) {
                    float sector = mod(angle, 1.256637) - 0.628318;
                    bladeMod = 0.86 + 0.14 / max(0.75, cos(sector));
                }

                float radialWeight = 1.0;
                if (shape > 0.5 && shape < 1.5) {
                    radialWeight = (fi < 8.0) ? 0.70 : 1.48;
                } else if (shape > 2.5 && shape < 3.5) {
                    radialWeight = (fi < 8.0) ? 0.35 : 1.65;
                }

                vec2 offset = vec2(cos(angle), sin(angle)) * aspectStretch * bladeMod * (ringFrac * radPx) * uTexelSize;
                vec2 suv = clamp(uv + offset, 0.0, 1.0);
                vec4 tap = texture2D(uPass1Tex, suv);
                vec4 tapGuide = texture2D(uBlurGuideTex, suv);
                float sCoC = computeCoC(tapGuide, tap.a, suv);

                // Anti-halo rejection:
                // When in Subject Focus, strictly exclude taps that land on higher-matte subject pixels
                // so foreground skin/clothing/hair NEVER bleeds outward onto adjacent background.
                float fgBleedReject = (uBlurParams.z > 0.5 && uBlurParams.w > 0.5)
                    ? (1.0 - smoothstep(centerMatte + 0.03, centerMatte + 0.15, tapGuide.r))
                    : 1.0;
                float cocReject = smoothstep(0.08, 0.48, sCoC);

                float tapW = radialWeight * fgBleedReject * cocReject;
                if (tapW > 0.001) {
                    float tapLuma = lumaOf(tap.rgb);
                    float specBoost = (shape > 0.5 && shape < 1.5)
                        ? (1.0 + smoothstep(0.70, 0.98, tapLuma) * 1.15)
                        : (1.0 + smoothstep(0.80, 1.0, tapLuma) * 0.48);
                    tapW *= specBoost;
                    acc += tap.rgb * tapW;
                    totalW += tapW;
                }
            }

            vec3 bokeh = (totalW > 0.01) ? (acc / totalW) : centerSample.rgb;
            return mix(centerSample.rgb, bokeh, centerCoC);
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

            if (uBlurParams.x > 0.005) {
                vec4 guide = (uBlurParams.w > 0.5)
                    ? texture2D(uBlurGuideTex, vTexCoord)
                    : vec4(center.a, center.a, 0.0, 1.0);
                col = applyLensBlur(vec4(col, center.a), guide, vTexCoord);
            }

            gl_FragColor = vec4(col, 1.0);
        }
    """

    fun bindUniforms(
        program: Int,
        params: EditParams,
        width: Int,
        height: Int,
        bypass: Boolean,
        hasBlurMask: Boolean
    ) {
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uTexelSize"),
            1f / width.coerceAtLeast(1),
            1f / height.coerceAtLeast(1)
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
        val shapeFloat = when (params.blur.bokehShape) {
            BokehShape.CIRCLE -> 0f
            BokehShape.BUBBLE -> 1f
            BokehShape.FIVE_BLADE -> 2f
            BokehShape.RING -> 3f
            BokehShape.OVAL -> 4f
            BokehShape.CAT_EYE -> 5f
        }
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uBlurParams"),
            params.blur.amount / 100f,
            shapeFloat,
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
