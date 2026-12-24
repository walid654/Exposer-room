package com.example.engine

/**
 * GLSL ES 1.00 fragment shaders for the multi-pass Lens Blur pipeline:
 * 1) GUIDE_SMOOTH_FRAGMENT_SHADER: Edge-aware joint bilateral depth smoothing + isotropic subject mask dilation.
 * 2) INPAINT_PREP_FRAGMENT_SHADER: Linear-light gamma-2 preparation with dilated hole mask.
 * 3) PUSH_DOWNSAMPLE_FRAGMENT_SHADER: Isotropic 5x5 Gaussian push pass for pyramid background inpainting.
 * 4) PULL_UPSAMPLE_FRAGMENT_SHADER: Smooth 4-tap quadratic B-spline pull pass for streak-free hole filling.
 * 5) MIP_DOWNSAMPLE_FRAGMENT_SHADER: Anti-aliased 5x5 Gaussian mipmap downsample in linear light.
 * 6) BOKEH_GATHER_FRAGMENT_SHADER: Deterministic 160-tap Vogel spiral gather across anti-aliased mipmaps
 *    with linear-light highlight boost and 6 distinct optical aperture kernels.
 */
object LensBlurShaders {

    private const val COLOR_SPACE_HELPERS = """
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

        vec3 encodeGamma2(vec3 lin) {
            return sqrt(max(lin, vec3(0.0)));
        }

        vec3 decodeGamma2(vec3 enc) {
            vec3 e = max(enc, vec3(0.0));
            return e * e;
        }
    """

    const val GUIDE_SMOOTH_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uPass1Tex;
        uniform sampler2D uBlurGuideTex;
        varying vec2 vTexCoord;

        uniform vec2 uTexelSize;
        uniform float uHasBlurMask;
        uniform float uFocusSubject;
        uniform float uFocalDepth;

        void main() {
            if (uHasBlurMask < 0.5) {
                vec2 d = (vTexCoord - 0.5) * vec2(1.0, 1.15);
                float radial = smoothstep(0.18, 0.65, length(d));
                float matteVal = 1.0 - radial;
                gl_FragColor = vec4(matteVal, matteVal, matteVal, 0.0);
                return;
            }

            float minDim = min(1.0 / max(uTexelSize.x, 0.0001), 1.0 / max(uTexelSize.y, 0.0001));
            vec4 centerGuide = texture2D(uBlurGuideTex, vTexCoord);
            vec3 centerRgb = texture2D(uPass1Tex, vTexCoord).rgb;

            float cMatte = centerGuide.r;
            float hasDepth = centerGuide.b;

            float refineStep = clamp(minDim * 0.0018, 1.0, 4.5);
            float depthStep = clamp(minDim * 0.0028, 1.5, 5.5);
            vec2 halfPx = uTexelSize * 0.5;

            // Full-resolution weighted 3-channel RGB Guided Filter + Joint Bilateral Matte Filter
            vec3 sumC = vec3(0.0);
            float sumM = 0.0;
            vec3 sumCCDiag = vec3(0.0);
            float sumCRG = 0.0;
            float sumCRB = 0.0;
            float sumCGB = 0.0;
            vec3 sumCM = vec3(0.0);
            float sumWG = 0.0;

            float jbSum = 0.0;
            float jbW = 0.0;
            float outerMatteSum = 0.0;
            float outerMatteCount = 0.0;

            float smoothDepthAcc = 0.0;
            float smoothDepthW = 0.0;
            float bgDepthAcc = 0.0;
            float bgDepthW = 0.0;

            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    vec2 fxy = vec2(float(dx), float(dy));
                    float dist2 = dot(fxy, fxy);

                    // Full-res RGB Guided + Joint Bilateral matte pass
                    vec2 rUv = clamp(vTexCoord + fxy * refineStep * uTexelSize, halfPx, 1.0 - halfPx);
                    vec3 cTap = texture2D(uPass1Tex, rUv).rgb;
                    float mTap = texture2D(uBlurGuideTex, rUv).r;

                    if (dist2 >= 3.9) {
                        outerMatteSum += mTap;
                        outerMatteCount += 1.0;
                    }

                    float wG = exp(-dist2 * 0.16);
                    sumC += cTap * wG;
                    sumM += mTap * wG;
                    sumCCDiag += (cTap * cTap) * wG;
                    sumCRG += (cTap.r * cTap.g) * wG;
                    sumCRB += (cTap.r * cTap.b) * wG;
                    sumCGB += (cTap.g * cTap.b) * wG;
                    sumCM += (cTap * mTap) * wG;
                    sumWG += wG;

                    vec3 dc = cTap - centerRgb;
                    float wJb = exp(-dist2 * 0.22) * exp(-dot(dc, dc) / (2.0 * 0.11 * 0.11));
                    jbSum += mTap * wJb;
                    jbW += wJb;

                    // Edge-aware joint bilateral filter on depth + pure background depth propagation
                    vec2 gUv = clamp(vTexCoord + fxy * depthStep * uTexelSize, halfPx, 1.0 - halfPx);
                    vec4 gTap = texture2D(uBlurGuideTex, gUv);
                    vec3 dcTap = texture2D(uPass1Tex, gUv).rgb - centerRgb;

                    float wSpace = exp(-dist2 * 0.24);
                    float wColorD = exp(-dot(dcTap, dcTap) / (2.0 * 0.14 * 0.14));
                    float wJoint = wSpace * wColorD;
                    smoothDepthAcc += gTap.g * wJoint;
                    smoothDepthW += wJoint;

                    float wBg = (1.0 - smoothstep(0.01, 0.08, gTap.r)) * wSpace;
                    bgDepthAcc += gTap.g * wBg;
                    bgDepthW += wBg;
                }
            }

            float invWG = 1.0 / max(sumWG, 1e-5);
            vec3 meanC = sumC * invWG;
            float meanM = sumM * invWG;
            // Well-regularized covariance prevents background texture/noise from spiking alpha to 1.0
            vec3 dC = max(sumCCDiag * invWG - meanC * meanC, vec3(0.0)) + vec3(0.012);
            float vrg = sumCRG * invWG - meanC.r * meanC.g;
            float vrb = sumCRB * invWG - meanC.r * meanC.b;
            float vgb = sumCGB * invWG - meanC.g * meanC.b;

            float c00 = dC.g * dC.b - vgb * vgb;
            float c01 = vrb * vgb - vrg * dC.b;
            float c02 = vrg * vgb - vrb * dC.g;
            float c11 = dC.r * dC.b - vrb * vrb;
            float c12 = vrb * vrg - dC.r * vgb;
            float c22 = dC.r * dC.g - vrg * vrg;

            float det = dC.r * c00 + vrg * c01 + vrb * c02;
            float invDet = 1.0 / max(det, 1e-8);
            vec3 covCM = sumCM * invWG - meanC * meanM;
            vec3 aCoeff = vec3(
                c00 * covCM.r + c01 * covCM.g + c02 * covCM.b,
                c01 * covCM.r + c11 * covCM.g + c12 * covCM.b,
                c02 * covCM.r + c12 * covCM.g + c22 * covCM.b
            ) * invDet;
            float bCoeff = meanM - dot(aCoeff, meanC);
            float qGuided = clamp(dot(aCoeff, centerRgb) + bCoeff, 0.0, 1.0);
            float mBilateral = (jbW > 1e-5) ? (jbSum / jbW) : cMatte;
            float mRefined = mix(mBilateral, qGuided, 0.36);

            // Suppress isolated tiny matte specks floating in pure background
            float outerAvg = outerMatteSum / max(outerMatteCount, 1.0);
            if (outerAvg < 0.08) {
                mRefined *= smoothstep(0.02, 0.14, outerAvg);
            }

            // Balanced Lightroom-style transition centered around 0.50 (no hard 0.64 clipping / halo inflation)
            float matteOut = smoothstep(0.18, 0.82, mRefined);

            float smoothDepth = (smoothDepthW > 1e-5) ? (smoothDepthAcc / smoothDepthW) : centerGuide.g;
            float pureBgDepth = (bgDepthW > 0.02) ? (bgDepthAcc / bgDepthW) : smoothDepth;

            // Treat entire person (head, hair, beard, torso, arms) as one foreground subject at focus depth
            float lockedDepth = smoothDepth;
            if (uFocusSubject > 0.5) {
                float personLock = smoothstep(0.10, 0.58, matteOut);
                lockedDepth = mix(smoothDepth, clamp(uFocalDepth, 0.05, 0.98), personLock);
            }

            gl_FragColor = vec4(matteOut, clamp(lockedDepth, 0.0, 1.0), clamp(pureBgDepth, 0.0, 1.0), hasDepth);
        }
    """

    const val INPAINT_PREP_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uPass1Tex;
        uniform sampler2D uSmoothGuideTex;
        varying vec2 vTexCoord;

        uniform vec2 uTexelSize;
        uniform float uNeedInpaint;

        $COLOR_SPACE_HELPERS

        void main() {
            vec3 pass1 = texture2D(uPass1Tex, vTexCoord).rgb;
            vec3 enc = encodeGamma2(srgbToLinear(pass1));
            if (uNeedInpaint < 0.5) {
                gl_FragColor = vec4(enc, 1.0);
                return;
            }
            float minDim = min(1.0 / max(uTexelSize.x, 0.0001), 1.0 / max(uTexelSize.y, 0.0001));
            float dilateStep = clamp(minDim * 0.0024, 1.5, 4.5);
            vec2 halfPx = uTexelSize * 0.5;

            float dilatedMatte = texture2D(uSmoothGuideTex, vTexCoord).r;
            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    vec2 fxy = vec2(float(dx), float(dy));
                    if (dot(fxy, fxy) <= 5.5) {
                        vec2 dUv = clamp(vTexCoord + fxy * dilateStep * uTexelSize, halfPx, 1.0 - halfPx);
                        dilatedMatte = max(dilatedMatte, texture2D(uSmoothGuideTex, dUv).r);
                    }
                }
            }
            // Remove entire subject + clean dilated margin before Push-Pull fills from surrounding background only
            float bgWeight = 1.0 - smoothstep(0.015, 0.07, dilatedMatte);
            gl_FragColor = vec4(enc, bgWeight);
        }
    """

    const val PUSH_DOWNSAMPLE_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uSrcTex;
        varying vec2 vTexCoord;

        uniform vec2 uSrcTexelSize;

        float gaussWeight(int k) {
            if (k == -2 || k == 2) return 1.0 / 16.0;
            if (k == -1 || k == 1) return 4.0 / 16.0;
            return 6.0 / 16.0;
        }

        void main() {
            vec2 halfPx = uSrcTexelSize * 0.5;
            vec3 sumLin = vec3(0.0);
            float sumW = 0.0;

            for (int dy = -2; dy <= 2; dy++) {
                float wy = gaussWeight(dy);
                for (int dx = -2; dx <= 2; dx++) {
                    float wx = gaussWeight(dx);
                    float gw = wx * wy;
                    vec2 suv = clamp(vTexCoord + vec2(float(dx), float(dy)) * uSrcTexelSize, halfPx, 1.0 - halfPx);
                    vec4 tap = texture2D(uSrcTex, suv);
                    float w = gw * tap.a;
                    if (w > 0.0) {
                        vec3 lin = tap.rgb * tap.rgb;
                        sumLin += lin * w;
                        sumW += w;
                    }
                }
            }

            if (sumW > 1e-6) {
                vec3 avgLin = sumLin / sumW;
                float outA = max(1.0 / 255.0, clamp(sumW * 1.35, 0.0, 1.0));
                gl_FragColor = vec4(sqrt(max(avgLin, vec3(0.0))), outA);
            } else {
                gl_FragColor = vec4(0.0);
            }
        }
    """

    const val PULL_UPSAMPLE_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uFineTex;
        uniform sampler2D uCoarseTex;
        uniform sampler2D uFallbackTex;
        varying vec2 vTexCoord;

        uniform vec2 uCoarseTexelSize;
        uniform vec2 uCoarseSize;
        uniform float uIsFinalLevel;

        $COLOR_SPACE_HELPERS

        void main() {
            vec4 fine = texture2D(uFineTex, vTexCoord);

            // C1 quadratic B-spline interpolation across exact coarse texel centers
            // (never mixes zero-alpha empty pixels via hardware GL_LINEAR)
            vec2 p = vTexCoord * uCoarseSize - 0.5;
            vec2 base = floor(p + 0.5);
            vec2 d = clamp(p - base, -0.5, 0.5);

            float wx0 = 0.5 * (0.5 - d.x) * (0.5 - d.x);
            float wx1 = 0.75 - d.x * d.x;
            float wx2 = 0.5 * (0.5 + d.x) * (0.5 + d.x);

            float wy0 = 0.5 * (0.5 - d.y) * (0.5 - d.y);
            float wy1 = 0.75 - d.y * d.y;
            float wy2 = 0.5 * (0.5 + d.y) * (0.5 + d.y);

            vec2 halfPx = uCoarseTexelSize * 0.5;
            vec3 coarseSum = vec3(0.0);
            float coarseW = 0.0;
            float coarseMaxA = 0.0;

            for (int dy = -1; dy <= 1; dy++) {
                float wy = (dy == -1) ? wy0 : ((dy == 0) ? wy1 : wy2);
                for (int dx = -1; dx <= 1; dx++) {
                    float wx = (dx == -1) ? wx0 : ((dx == 0) ? wx1 : wx2);
                    float bw = wx * wy;
                    vec2 tc = (base + vec2(float(dx), float(dy)) + 0.5) * uCoarseTexelSize;
                    vec4 c = texture2D(uCoarseTex, clamp(tc, halfPx, 1.0 - halfPx));
                    float w = bw * c.a;
                    if (w > 1e-6) {
                        coarseSum += (c.rgb * c.rgb) * w;
                        coarseW += w;
                        coarseMaxA = max(coarseMaxA, c.a);
                    }
                }
            }

            vec3 fineLin = fine.rgb * fine.rgb;
            vec3 coarseLin = (coarseW > 1e-6) ? (coarseSum / coarseW) : fineLin;

            vec3 outLin;
            if (fine.a >= 0.995) {
                outLin = fineLin;
            } else if (coarseW > 1e-6) {
                outLin = mix(coarseLin, fineLin, fine.a);
            } else {
                outLin = fineLin;
            }

            float outA = max(fine.a, coarseMaxA);
            if (uIsFinalLevel > 0.5 && outA < 0.005) {
                outLin = srgbToLinear(texture2D(uFallbackTex, vTexCoord).rgb);
                outA = 1.0;
            }

            gl_FragColor = vec4(sqrt(max(outLin, vec3(0.0))), outA);
        }
    """

    const val MIP_DOWNSAMPLE_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uSrcTex;
        varying vec2 vTexCoord;

        uniform vec2 uSrcTexelSize;

        float gaussWeight(int k) {
            if (k == -2 || k == 2) return 1.0 / 16.0;
            if (k == -1 || k == 1) return 4.0 / 16.0;
            return 6.0 / 16.0;
        }

        void main() {
            vec2 halfPx = uSrcTexelSize * 0.5;
            vec3 sumLin = vec3(0.0);

            for (int dy = -2; dy <= 2; dy++) {
                float wy = gaussWeight(dy);
                for (int dx = -2; dx <= 2; dx++) {
                    float wx = gaussWeight(dx);
                    vec2 suv = clamp(vTexCoord + vec2(float(dx), float(dy)) * uSrcTexelSize, halfPx, 1.0 - halfPx);
                    vec3 enc = texture2D(uSrcTex, suv).rgb;
                    sumLin += (enc * enc) * (wx * wy);
                }
            }

            gl_FragColor = vec4(sqrt(max(sumLin, vec3(0.0))), 1.0);
        }
    """

    const val BOKEH_GATHER_FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uPyr0;
        uniform sampler2D uPyr1;
        uniform sampler2D uPyr2;
        uniform sampler2D uPyr3;
        uniform sampler2D uPyr4;
        uniform sampler2D uSmoothGuideTex;
        varying vec2 vTexCoord;

        uniform vec2 uFullTexelSize;
        uniform vec2 uFullSize;
        // amount (0..1), shape (0..5), focusSubject (1/0), hasBlurMask (1/0)
        uniform vec4 uBlurParams;
        // focalDepth (0..1), hasDepthMap (1/0), flipYForTop (1.0 in preview, 0.0 in export), unused
        uniform vec4 uBlurDepth;

        vec3 samplePyrLevel(int level, vec2 uv) {
            vec3 enc;
            if (level <= 0) {
                enc = texture2D(uPyr0, uv).rgb;
            } else if (level == 1) {
                enc = texture2D(uPyr1, uv).rgb;
            } else if (level == 2) {
                enc = texture2D(uPyr2, uv).rgb;
            } else if (level == 3) {
                enc = texture2D(uPyr3, uv).rgb;
            } else {
                enc = texture2D(uPyr4, uv).rgb;
            }
            return enc * enc;
        }

        vec3 samplePyramid(vec2 uv, float lod) {
            float l = clamp(lod, 0.0, 4.0);
            float f = fract(l);
            if (l < 1.0) {
                return mix(samplePyrLevel(0, uv), samplePyrLevel(1, uv), f);
            } else if (l < 2.0) {
                return mix(samplePyrLevel(1, uv), samplePyrLevel(2, uv), f);
            } else if (l < 3.0) {
                return mix(samplePyrLevel(2, uv), samplePyrLevel(3, uv), f);
            } else {
                return mix(samplePyrLevel(3, uv), samplePyrLevel(4, uv), f);
            }
        }

        float computeLayerCoC(vec4 guide, vec2 uv) {
            if (uBlurParams.w < 0.5) {
                vec2 d = (uv - 0.5) * vec2(1.0, 1.15);
                return smoothstep(0.18, 0.65, length(d));
            }
            float matte = guide.r;
            // Background bokeh layer uses propagated background depth (guide.b) under hair/edges
            // so the blurred background never drops to sharp right behind the subject rim.
            float bgDepth = guide.b;
            bool hasDepth = (guide.a > 0.5) && (uBlurDepth.y > 0.5);

            if (uBlurParams.z > 0.5) {
                if (hasDepth) {
                    float farDiff = max(0.0, uBlurDepth.x - bgDepth);
                    float nearDiff = max(0.0, bgDepth - uBlurDepth.x);
                    // Deeper, creamier Lightroom-like bokeh response across typical portrait distances
                    float farGrad = smoothstep(0.01, 0.42, farDiff);
                    float nearGrad = smoothstep(0.05, 0.36, nearDiff) * 0.50;
                    return clamp(pow(farGrad, 0.85) + nearGrad, 0.0, 1.0);
                } else {
                    float topNorm = mix(uv.y, 1.0 - uv.y, uBlurDepth.z);
                    return mix(0.68, 1.0, smoothstep(1.0, 0.35, topNorm));
                }
            } else {
                float softSubj = smoothstep(0.05, 0.85, matte);
                float nearGrad = hasDepth ? smoothstep(0.03, 0.42, max(0.0, guide.g - 0.35)) : 1.0;
                return softSubj * mix(0.40, 1.0, nearGrad);
            }
        }

        void main() {
            float amt = uBlurParams.x;
            vec4 guide = texture2D(uSmoothGuideTex, vTexCoord);
            float coc = computeLayerCoC(guide, vTexCoord);

            float minDim = min(uFullSize.x, uFullSize.y);
            float maxRadPx = amt * max(4.0, minDim * 0.048);
            float radPx = maxRadPx * coc;

            if (amt < 0.005 || radPx < 0.35) {
                vec3 baseEnc = texture2D(uPyr0, vTexCoord).rgb;
                gl_FragColor = vec4(baseEnc, 0.0);
                return;
            }

            float shape = uBlurParams.y;
            float areaFactor = 1.0;
            float hiStrength = 0.50;
            if (shape > 0.5 && shape < 1.5) {
                areaFactor = 0.65;
                hiStrength = 1.65;
            } else if (shape > 1.5 && shape < 2.5) {
                areaFactor = 0.80;
                hiStrength = 0.60;
            } else if (shape > 2.5 && shape < 3.5) {
                areaFactor = 0.70;
                hiStrength = 1.65;
            } else if (shape > 3.5 && shape < 4.5) {
                areaFactor = 0.75;
                hiStrength = 0.60;
            } else if (shape > 4.5) {
                areaFactor = 0.65;
                hiStrength = 0.70;
            }

            // Deterministic 160-sample Vogel spiral with radius-matched mip selection
            float sampleSpacingPx = radPx * sqrt(3.14159265 * areaFactor / 160.0);
            float lod = clamp(log2(max(1.0, sampleSpacingPx * 1.18)), 0.0, 4.0);

            // Cat-eye radial geometry computed once per pixel (no atan needed)
            vec2 fromCenter = vTexCoord - 0.5;
            float distC = length(fromCenter);
            vec2 radDir = (distC > 0.002) ? (fromCenter / distC) : vec2(1.0, 0.0);
            float catCa = radDir.x;
            float catSa = radDir.y;
            float catShift = mix(0.48, 0.88, clamp(distC * 1.45, 0.0, 1.0));
            float pentRot = (uBlurDepth.z > 0.5) ? 0.31415926 : -0.31415926;

            vec2 halfFullPx = uFullTexelSize * 0.5;
            vec3 acc = vec3(0.0);
            float totalW = 0.0;

            for (int i = 0; i < 160; i++) {
                float fi = float(i);
                float frac = (fi + 0.5) / 160.0;
                float r = sqrt(frac);
                float theta = fi * 2.39996323;
                float cT = cos(theta);
                float sT = sin(theta);

                vec2 p;
                float shapeW;

                if (shape < 0.5) {
                    // Circle
                    p = vec2(cT, sT) * r;
                    shapeW = smoothstep(1.02, 0.86, r);
                } else if (shape < 1.5) {
                    // Bubble: glowing rim, translucent center
                    p = vec2(cT, sT) * r;
                    float rim = smoothstep(0.48, 0.90, r) * smoothstep(1.03, 0.91, r);
                    shapeW = 0.12 + 3.4 * rim * rim;
                } else if (shape < 2.5) {
                    // 5-blade pentagon
                    float sector = mod(theta + 6.2831853 + pentRot, 1.25663706) - 0.62831853;
                    float rPoly = 0.80901699 / max(0.70, cos(sector));
                    p = vec2(cT, sT) * (r * rPoly);
                    shapeW = (rPoly * rPoly) * smoothstep(1.02, 0.88, r);
                } else if (shape < 3.5) {
                    // Ring (mirror lens donut: hollow center [0..0.54])
                    float rIn = 0.54;
                    float rRing = sqrt(mix(rIn * rIn, 1.0, frac));
                    p = vec2(cT, sT) * rRing;
                    shapeW = smoothstep(rIn - 0.03, rIn + 0.05, rRing) * smoothstep(1.03, 0.92, rRing);
                } else if (shape < 4.5) {
                    // Oval (vertical anamorphic ellipse)
                    p = vec2(cT * 0.54, sT * 1.34) * r;
                    shapeW = smoothstep(1.02, 0.88, r);
                } else {
                    // Cat eye (pointed two-circle almond oriented radially)
                    float rAlmond = sqrt(catShift * catShift * cT * cT + 1.0) - catShift * abs(cT);
                    float lx = r * rAlmond * cT;
                    float ly = r * rAlmond * sT;
                    p = vec2(lx * catCa - ly * catSa, lx * catSa + ly * catCa);
                    shapeW = (rAlmond * rAlmond) * smoothstep(1.02, 0.88, r);
                }

                vec2 suv = clamp(vTexCoord + p * radPx * uFullTexelSize, halfFullPx, 1.0 - halfFullPx);
                vec3 cLin = samplePyramid(suv, lod);
                float lum = dot(cLin, vec3(0.2126, 0.7152, 0.0722));
                float hiBoost = 1.0 + smoothstep(0.48, 0.96, lum) * hiStrength;

                float occlW = 1.0;
                if (uBlurParams.w > 0.5 && uBlurParams.z > 0.5) {
                    // uPyr0..uPyr4 are already Push-Pull inpainted with pure background color, so keep
                    // a balanced circular kernel for smooth symmetrical Lightroom bokeh right up to hair edges.
                    float tapMatte = texture2D(uSmoothGuideTex, suv).r;
                    float isRealBg = 1.0 - smoothstep(0.10, 0.60, tapMatte);
                    occlW = mix(0.72, 1.0, isRealBg);
                }

                float tapW = shapeW * hiBoost * occlW;
                acc += cLin * tapW;
                totalW += tapW;
            }

            vec3 outLin = acc / max(totalW, 1e-5);
            float smallBlend = clamp(radPx / 2.5, 0.0, 1.0);
            gl_FragColor = vec4(sqrt(max(outLin, vec3(0.0))), smallBlend);
        }
    """
}
