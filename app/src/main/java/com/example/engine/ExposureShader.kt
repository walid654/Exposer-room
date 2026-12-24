package com.example.engine

import android.graphics.Color
import android.opengl.GLES20
import android.util.Log
import com.example.domain.model.ColorWheelValue
import com.example.domain.model.EditMask
import com.example.domain.model.EditParams
import com.example.domain.model.ProfilePresets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object ExposureShader {
    private const val TAG = "ExposureShader"

    const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """

    const val FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uTexture;
        uniform sampler2D uMaskTex0;
        uniform sampler2D uMaskTex1;
        uniform sampler2D uCurveLutTex;
        uniform sampler2D uBlurMaskTex;
        varying vec2 vTexCoord;

        // Crop, flip, rotation & Geometry transforms
        uniform vec4 uCropRect;      // left, top, right, bottom in [0..1]
        uniform vec4 uMaskSubRect;   // sub-region for tiled export, default (0,0,1,1)
        uniform float uRotation90;   // 0, 90, 180, 270
        uniform float uStraighten;   // combined straighten + geom rotate radians
        uniform float uStraightenScale;
        uniform vec2 uFlip;          // (flipH ? -1 : 1, flipV ? -1 : 1)
        uniform float uImageAspect;  // oriented width / height
        uniform float uApplyCrop;    // 1.0 = render cropped, 0.0 = render full

        // Advanced Geometry & Optics
        uniform vec4 uGeomA;         // distortion (-1..1), vertical (-1..1), horizontal (-1..1), aspect (-1..1)
        uniform vec4 uGeomB;         // scale (0.5..1.5), xOffset (-1..1), yOffset (-1..1), constrainScale
        uniform vec2 uOptics;        // removeCA (1/0), enableLensCorr (1/0)

        // Global Light & Color
        uniform vec4 uGlobalLightA;  // exposure, contrast, highlights, shadows
        uniform vec4 uGlobalLightB;  // whites, blacks, temp, tint
        uniform vec4 uGlobalColorC;  // vibrance, saturation, isBW (1/0), dehaze (-1..1)
        uniform float uBypassColor;  // 1.0 = show original unedited light/color

        // Profile
        uniform vec4 uProfileA;      // contrast, saturation, warmth, shadowLift
        uniform vec2 uProfileB;      // amount (0..2), isMono (1/0)

        // Tone Curve & HSL Color Mix & Color Grading
        uniform float uHasCurve;
        uniform float uHasHsl;
        uniform vec3 uHsl[8];        // red..magenta: (hue, sat, luma) in [-1..1]

        uniform float uHasGrading;
        uniform vec4 uCgShadows;     // tintR, tintG, tintB, lumaShift
        uniform vec4 uCgMidtones;
        uniform vec4 uCgHighlights;
        uniform vec4 uCgGlobal;
        uniform vec2 uCgBlendBalance;// blending (0..1), balance (-1..1)

        // Effects: Vignette & Grain
        uniform vec4 uVignette;      // amount (-1..1), midpoint (0..1), feather (0..1), unused
        uniform vec3 uGrain;         // amount (0..1), size (0..1), roughness (0..1)

        // Blur matte flag
        uniform float uHasBlurMask;

        // Up to 6 local masks
        uniform int uMaskCount;
        uniform int uOverlayMaskIdx; // -1 = no overlay, 0..5 = highlight mask in crimson
        uniform vec4 uMaskLightA[6]; // exposure, contrast, highlights, shadows
        uniform vec4 uMaskLightB[6]; // whites, blacks, temp, tint
        uniform vec4 uMaskColorC[6]; // vibrance, saturation, enabled (1/0), unused

        vec3 srgbToLinear(vec3 c) {
            vec3 low = c / 12.92;
            vec3 high = pow((max(c, 0.0) + 0.055) / 1.055, vec3(2.4));
            return mix(low, high, step(vec3(0.04045), c));
        }

        vec3 linearToSrgb(vec3 c) {
            vec3 clamped = max(c, vec3(0.0));
            vec3 low = clamped * 12.92;
            vec3 high = 1.055 * pow(clamped, vec3(1.0 / 2.4)) - 0.055;
            return clamp(mix(low, high, step(vec3(0.0031308), clamped)), 0.0, 1.0);
        }

        vec3 rgbToHsl(vec3 c) {
            float maxC = max(c.r, max(c.g, c.b));
            float minC = min(c.r, min(c.g, c.b));
            float l = (maxC + minC) * 0.5;
            float d = maxC - minC;
            float s = 0.0;
            float h = 0.0;
            if (d > 0.0001) {
                s = (l > 0.5) ? (d / max(0.0001, 2.0 - maxC - minC)) : (d / max(0.0001, maxC + minC));
                if (maxC == c.r) {
                    h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
                } else if (maxC == c.g) {
                    h = (c.b - c.r) / d + 2.0;
                } else {
                    h = (c.r - c.g) / d + 4.0;
                }
                h /= 6.0;
            }
            return vec3(h, s, l);
        }

        float hueToRgb(float p, float q, float t) {
            float tt = mod(t + 1.0, 1.0);
            if (tt < 1.0 / 6.0) return p + (q - p) * 6.0 * tt;
            if (tt < 0.5) return q;
            if (tt < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - tt) * 6.0;
            return p;
        }

        vec3 hslToRgb(vec3 hsl) {
            float h = hsl.x;
            float s = clamp(hsl.y, 0.0, 1.0);
            float l = clamp(hsl.z, 0.0, 1.0);
            if (s < 0.0001) return vec3(l);
            float q = (l < 0.5) ? (l * (1.0 + s)) : (l + s - l * s);
            float p = 2.0 * l - q;
            return vec3(
                hueToRgb(p, q, h + 1.0 / 3.0),
                hueToRgb(p, q, h),
                hueToRgb(p, q, h - 1.0 / 3.0)
            );
        }

        vec2 transformUv(vec2 uv) {
            vec2 p = mix(uv, vec2(
                mix(uCropRect.x, uCropRect.z, uv.x),
                mix(uCropRect.y, uCropRect.w, uv.y)
            ), uApplyCrop);

            vec2 c = p - 0.5;
            c.x *= uFlip.x;
            c.y *= uFlip.y;

            // Manual Geometry offset & zoom/scale (applied in display space)
            if (uApplyCrop > 0.5) {
                float scaleVal = max(0.35, uGeomB.x * max(1.0, uGeomB.w));
                c = c / scaleVal - vec2(uGeomB.y * 0.25, uGeomB.z * 0.25);

                // Aspect squeeze/stretch
                float asp = uGeomA.w;
                if (abs(asp) > 0.001) {
                    float factor = 1.0 + asp * 0.30;
                    c = vec2(c.x * factor, c.y / factor);
                }

                // Perspective keystone (Vertical & Horizontal)
                float ky = uGeomA.y * 0.42;
                float kx = uGeomA.z * 0.42;
                if (abs(kx) > 0.001 || abs(ky) > 0.001) {
                    float denom = max(0.25, 1.0 + c.y * ky + c.x * kx);
                    c = c / denom;
                }

                // Radial distortion (+ automatic lens correction barrel compensation)
                float dist = uGeomA.x * 0.35 + (uOptics.y > 0.5 ? -0.10 : 0.0);
                if (abs(dist) > 0.001) {
                    float r2 = dot(c, c);
                    c *= (1.0 + dist * r2);
                }
            }

            if (abs(uStraighten) > 0.0001) {
                float s = sin(-uStraighten);
                float cs = cos(-uStraighten);
                vec2 scaled = vec2(c.x * uImageAspect, c.y) / max(uStraightenScale, 1.0);
                vec2 rot = vec2(
                    scaled.x * cs - scaled.y * s,
                    scaled.x * s + scaled.y * cs
                );
                c = vec2(rot.x / uImageAspect, rot.y);
            }

            vec2 r = c;
            if (uRotation90 > 85.0 && uRotation90 < 95.0) {
                r = vec2(c.y, -c.x);
            } else if (uRotation90 > 175.0 && uRotation90 < 185.0) {
                r = vec2(-c.x, -c.y);
            } else if (uRotation90 > 265.0 && uRotation90 < 275.0) {
                r = vec2(-c.y, c.x);
            }

            return r + 0.5;
        }

        vec3 applyGrade(vec3 srgbIn, vec4 lightA, vec4 lightB, vec2 colorC) {
            float gExp = lightA.x;
            float gCon = lightA.y;
            float gHi  = lightA.z;
            float gSh  = lightA.w;
            float gWh  = lightB.x;
            float gBl  = lightB.y;
            float gTmp = lightB.z;
            float gTnt = lightB.w;
            float gVib = colorC.x;
            float gSat = colorC.y;

            vec3 lin = srgbToLinear(srgbIn);

            if (abs(gTmp) > 0.0001 || abs(gTnt) > 0.0001) {
                float rGain = exp(gTmp * 0.34 + gTnt * 0.14);
                float gGain = exp(-gTnt * 0.24);
                float bGain = exp(-gTmp * 0.36 + gTnt * 0.14);
                vec3 wbGains = vec3(rGain, gGain, bGain);
                float wbLuma = dot(wbGains, vec3(0.2126, 0.7152, 0.0722));
                lin *= wbGains / max(wbLuma, 0.001);
            }

            if (abs(gExp) > 0.0001) {
                lin *= pow(2.0, gExp);
                vec3 softLin = lin / (1.0 + max(lin - 0.85, vec3(0.0)) * 0.35);
                lin = mix(lin, softLin, step(vec3(0.85), lin));
            }

            vec3 col = linearToSrgb(lin);
            float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));

            if (abs(gHi) > 0.0001 || abs(gSh) > 0.0001 || abs(gWh) > 0.0001 || abs(gBl) > 0.0001) {
                float hiMask = smoothstep(0.35, 0.95, luma);
                float shMask = 1.0 - smoothstep(0.05, 0.65, luma);
                float whMask = smoothstep(0.65, 1.0, luma);
                float blMask = 1.0 - smoothstep(0.0, 0.35, luma);

                float delta = gHi * 0.34 * hiMask
                            + gSh * 0.38 * shMask
                            + gWh * 0.28 * whMask
                            + gBl * 0.28 * blMask;

                float targetLuma = clamp(luma + delta, 0.0, 1.0);
                if (luma > 0.0005) {
                    float scale = targetLuma / luma;
                    col = clamp(mix(col * scale, col + vec3(targetLuma - luma), 0.22), 0.0, 1.0);
                } else {
                    col = clamp(col + vec3(targetLuma), 0.0, 1.0);
                }
            }

            if (gCon > 0.0001) {
                vec3 sCurve = col * col * (3.0 - 2.0 * col);
                col = mix(col, sCurve, gCon * 0.85);
            } else if (gCon < -0.0001) {
                col = mix(col, vec3(0.5), -gCon * 0.55);
            }

            if (abs(gVib) > 0.0001) {
                float lumaAfter = dot(col, vec3(0.2126, 0.7152, 0.0722));
                float maxC = max(col.r, max(col.g, col.b));
                float minC = min(col.r, min(col.g, col.b));
                float satLevel = maxC - minC;
                float vibAmount = gVib * (1.0 - satLevel) * 0.90;
                col = clamp(mix(vec3(lumaAfter), col, 1.0 + vibAmount), 0.0, 1.0);
            }

            if (abs(gSat) > 0.0001) {
                float finalLuma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = clamp(mix(vec3(finalLuma), col, 1.0 + gSat), 0.0, 1.0);
            }

            return col;
        }

        float bandWeight(float h, float center, float width) {
            float d = abs(mod(h - center + 1.5, 1.0) - 0.5);
            return smoothstep(width, 0.0, d);
        }

        vec3 applyColorMix(vec3 col) {
            vec3 hsl = rgbToHsl(col);
            if (hsl.y < 0.02) return col;
            float h = hsl.x;

            float w0 = bandWeight(h, 0.000, 0.085); // Red
            float w1 = bandWeight(h, 0.083, 0.085); // Orange
            float w2 = bandWeight(h, 0.167, 0.095); // Yellow
            float w3 = bandWeight(h, 0.333, 0.130); // Green
            float w4 = bandWeight(h, 0.500, 0.110); // Aqua
            float w5 = bandWeight(h, 0.667, 0.110); // Blue
            float w6 = bandWeight(h, 0.778, 0.090); // Purple
            float w7 = bandWeight(h, 0.889, 0.095); // Magenta

            float wSum = max(0.001, w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7);
            vec3 shift = (uHsl[0] * w0 + uHsl[1] * w1 + uHsl[2] * w2 + uHsl[3] * w3 +
                          uHsl[4] * w4 + uHsl[5] * w5 + uHsl[6] * w6 + uHsl[7] * w7) / wSum;
            float satMask = smoothstep(0.02, 0.16, hsl.y);

            float newH = mod(hsl.x + shift.x * 0.085 * satMask + 1.0, 1.0);
            float newS = clamp(hsl.y * (1.0 + shift.y * 0.85), 0.0, 1.0);
            float newL = clamp(hsl.z + shift.z * 0.22 * satMask * (1.0 - abs(hsl.z - 0.5)), 0.0, 1.0);
            return hslToRgb(vec3(newH, newS, newL));
        }

        vec3 applyColorGrading(vec3 col) {
            float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
            float bal = clamp(luma + uCgBlendBalance.y * 0.25, 0.0, 1.0);
            float blendEdge = mix(0.32, 0.08, uCgBlendBalance.x);

            float shW = 1.0 - smoothstep(blendEdge, 0.52, bal);
            float hiW = smoothstep(0.48, 1.0 - blendEdge, bal);
            float mdW = clamp(1.0 - shW - hiW, 0.0, 1.0);

            vec3 tint = uCgShadows.rgb * shW + uCgMidtones.rgb * mdW + uCgHighlights.rgb * hiW + uCgGlobal.rgb;
            float lumaShift = uCgShadows.a * shW + uCgMidtones.a * mdW + uCgHighlights.a * hiW + uCgGlobal.a;

            // Blend tint into RGB proportionally without blowing out pure blacks/whites harshly
            vec3 outCol = col + tint * (0.28 * (1.0 - abs(luma - 0.5) * 0.45)) + vec3(lumaShift * 0.18);
            return clamp(outCol, 0.0, 1.0);
        }

        vec3 applyMaskLayer(vec3 col, float alpha, vec4 lightA, vec4 lightB, vec4 colorC) {
            if (colorC.z < 0.5 || alpha < 0.002) return col;
            vec3 graded = applyGrade(col, lightA, lightB, colorC.xy);
            return mix(col, graded, alpha);
        }

        void main() {
            vec2 uv = transformUv(vTexCoord);
            if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                gl_FragColor = vec4(0.039, 0.043, 0.055, 1.0);
                return;
            }

            // Optics: Lateral Chromatic Aberration neutralization
            vec3 sampledRgb;
            if (uOptics.x > 0.5) {
                vec2 fromC = uv - 0.5;
                float r2 = dot(fromC, fromC);
                float shift = 0.0028 * r2;
                float r = texture2D(uTexture, clamp(0.5 + fromC * (1.0 - shift), 0.0, 1.0)).r;
                float g = texture2D(uTexture, uv).g;
                float b = texture2D(uTexture, clamp(0.5 + fromC * (1.0 + shift), 0.0, 1.0)).b;
                sampledRgb = vec3(r, g, b);
            } else {
                sampledRgb = texture2D(uTexture, uv).rgb;
            }

            // Sample pixel-aligned portrait blur matte into output alpha
            vec2 mUv = mix(uMaskSubRect.xy, uMaskSubRect.zw, uv);
            float blurSubjAlpha = (uHasBlurMask > 0.5) ? texture2D(uBlurMaskTex, mUv).r : 1.0;

            if (uBypassColor > 0.5) {
                gl_FragColor = vec4(sampledRgb, blurSubjAlpha);
                return;
            }

            vec3 col = sampledRgb;

            // Optics: Lens Correction edge vignette brightening
            if (uOptics.y > 0.5) {
                float r2 = dot(uv - 0.5, uv - 0.5);
                col = clamp(col * (1.0 + r2 * 0.34), 0.0, 1.0);
            }

            // Profile look scaled by amount
            if (uProfileB.x > 0.005) {
                float pAmt = uProfileB.x;
                vec3 pCol = col + vec3(uProfileA.w * pAmt * (1.0 - col));
                pCol = clamp(applyGrade(pCol, vec4(0.0, uProfileA.x * pAmt, 0.0, 0.0),
                                        vec4(0.0, 0.0, uProfileA.z * pAmt, 0.0),
                                        vec2(0.0, uProfileA.y * pAmt)), 0.0, 1.0);
                if (uProfileB.y > 0.5) {
                    float g = dot(pCol, vec3(0.299, 0.587, 0.114));
                    pCol = mix(pCol, vec3(g), clamp(pAmt, 0.0, 1.0));
                }
                col = pCol;
            }

            // Global Light & Color
            col = applyGrade(col, uGlobalLightA, uGlobalLightB, uGlobalColorC.xy);

            // Tone Curve LUT
            if (uHasCurve > 0.5) {
                col.r = texture2D(uCurveLutTex, vec2(clamp(col.r, 0.0, 1.0), 0.5)).r;
                col.g = texture2D(uCurveLutTex, vec2(clamp(col.g, 0.0, 1.0), 0.5)).g;
                col.b = texture2D(uCurveLutTex, vec2(clamp(col.b, 0.0, 1.0), 0.5)).b;
            }

            // Dehaze
            float dehaze = uGlobalColorC.w;
            if (abs(dehaze) > 0.005) {
                float minCh = min(col.r, min(col.g, col.b));
                if (dehaze > 0.0) {
                    float t = clamp(1.0 - minCh * 0.65 * dehaze, 0.25, 1.0);
                    col = clamp((col - vec3(minCh * 0.22 * dehaze)) / t, 0.0, 1.0);
                } else {
                    col = clamp(mix(col, vec3(0.86, 0.89, 0.94), -dehaze * 0.48 * (1.0 - minCh * 0.3)), 0.0, 1.0);
                }
            }

            // HSL Color Mix
            if (uHasHsl > 0.5) {
                col = applyColorMix(col);
            }

            // Color Grading Wheels
            if (uHasGrading > 0.5) {
                col = applyColorGrading(col);
            }

            // B&W toggle
            if (uGlobalColorC.z > 0.5) {
                float bwLuma = dot(col, vec3(0.24, 0.66, 0.10));
                col = vec3(bwLuma);
            }

            // Local Masks (0..5)
            if (uMaskCount > 0) {
                vec3 m012 = texture2D(uMaskTex0, mUv).rgb;
                vec3 m345 = texture2D(uMaskTex1, mUv).rgb;

                col = applyMaskLayer(col, m012.r, uMaskLightA[0], uMaskLightB[0], uMaskColorC[0]);
                if (uMaskCount > 1) col = applyMaskLayer(col, m012.g, uMaskLightA[1], uMaskLightB[1], uMaskColorC[1]);
                if (uMaskCount > 2) col = applyMaskLayer(col, m012.b, uMaskLightA[2], uMaskLightB[2], uMaskColorC[2]);
                if (uMaskCount > 3) col = applyMaskLayer(col, m345.r, uMaskLightA[3], uMaskLightB[3], uMaskColorC[3]);
                if (uMaskCount > 4) col = applyMaskLayer(col, m345.g, uMaskLightA[4], uMaskLightB[4], uMaskColorC[4]);
                if (uMaskCount > 5) col = applyMaskLayer(col, m345.b, uMaskLightA[5], uMaskLightB[5], uMaskColorC[5]);

                if (uOverlayMaskIdx >= 0) {
                    float ovAlpha = 0.0;
                    if (uOverlayMaskIdx == 0) ovAlpha = m012.r;
                    else if (uOverlayMaskIdx == 1) ovAlpha = m012.g;
                    else if (uOverlayMaskIdx == 2) ovAlpha = m012.b;
                    else if (uOverlayMaskIdx == 3) ovAlpha = m345.r;
                    else if (uOverlayMaskIdx == 4) ovAlpha = m345.g;
                    else if (uOverlayMaskIdx == 5) ovAlpha = m345.b;
                    col = mix(col, vec3(0.96, 0.22, 0.28), ovAlpha * 0.52);
                }
            }

            // Vignette (in display coordinates vTexCoord so vignette centers nicely on cropped output)
            if (abs(uVignette.x) > 0.005) {
                float d = length((vTexCoord - 0.5) * vec2(1.414, 1.414));
                float mid = mix(0.18, 0.72, uVignette.y);
                float fth = max(0.08, uVignette.z * 0.55);
                float vigMask = smoothstep(mid - fth * 0.5, mid + fth, d);
                if (uVignette.x < 0.0) {
                    col *= (1.0 - vigMask * (-uVignette.x) * 0.92);
                } else {
                    col = mix(col, vec3(1.0), vigMask * uVignette.x * 0.78);
                }
            }

            // Procedural Film Grain
            if (uGrain.x > 0.005) {
                float cell = mix(1.0, 3.2, uGrain.y);
                vec2 gCoord = floor(vTexCoord * (1024.0 / cell));
                float rnd = fract(sin(dot(gCoord, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
                float rnd2 = fract(sin(dot(gCoord + 17.0, vec2(39.346, 11.135))) * 24634.6345) - 0.5;
                float noise = mix(rnd, rnd + rnd2 * 0.65, uGrain.z);
                float lumaN = dot(col, vec3(0.299, 0.587, 0.114));
                float grainStrength = uGrain.x * 0.22 * (1.0 - abs(lumaN - 0.5) * 0.45);
                col = clamp(col + vec3(noise * grainStrength), 0.0, 1.0);
            }

            gl_FragColor = vec4(col, blurSubjAlpha);
        }
    """

    fun computeStraightenScale(straightenDegrees: Float, rotatedImageAspect: Float): Float {
        if (abs(straightenDegrees) < 0.01f) return 1f
        val rad = straightenDegrees * (PI.toFloat() / 180f)
        val c = abs(cos(rad))
        val s = abs(sin(rad))
        val aspect = max(0.1f, rotatedImageAspect)
        return max(c + s / aspect, c + s * aspect)
    }

    fun buildProgram(vertexSrc: String = VERTEX_SHADER, fragmentSrc: String = FRAGMENT_SHADER): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            Log.e(TAG, "Program link error: $log")
            GLES20.glDeleteProgram(program)
            return 0
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun wheelToTint(wheel: ColorWheelValue): FloatArray {
        val sat = (wheel.saturation / 100f).coerceIn(0f, 1f)
        val lumaShift = (wheel.luminance / 100f).coerceIn(-1f, 1f)
        if (sat <= 0.001f) return floatArrayOf(0f, 0f, 0f, lumaShift)
        val rgb = Color.HSVToColor(floatArrayOf(((wheel.hue % 360f) + 360f) % 360f, sat, 1f))
        val r = Color.red(rgb) / 255f - 0.5f
        val g = Color.green(rgb) / 255f - 0.5f
        val b = Color.blue(rgb) / 255f - 0.5f
        return floatArrayOf(r * 2f * sat, g * 2f * sat, b * 2f * sat, lumaShift)
    }

    fun bindUniforms(
        program: Int,
        params: EditParams,
        rotatedAspect: Float,
        applyCrop: Boolean,
        bypassColor: Boolean,
        hasPackedMasks: Boolean = false,
        hasCurveLut: Boolean = false,
        hasBlurMask: Boolean = false,
        overlayMaskIndex: Int = -1,
        maskSubRect: FloatArray = floatArrayOf(0f, 0f, 1f, 1f)
    ) {
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val combinedDeg = params.straightenDegrees + if (applyCrop) params.geometry.rotate else 0f
        val rad = combinedDeg * (PI.toFloat() / 180f)
        val straightenScale = computeStraightenScale(combinedDeg, rotatedAspect)

        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uCropRect"),
            params.cropLeft, params.cropTop, params.cropRight, params.cropBottom
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uMaskSubRect"),
            maskSubRect[0], maskSubRect[1], maskSubRect[2], maskSubRect[3]
        )
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uRotation90"), normRot.toFloat())
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uStraighten"), rad)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uStraightenScale"), straightenScale)
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uFlip"),
            if (params.flipHorizontal) -1f else 1f,
            if (params.flipVertical) -1f else 1f
        )
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uImageAspect"), rotatedAspect)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uApplyCrop"), if (applyCrop) 1f else 0f)

        // Geometry & Optics
        val g = params.geometry
        val autoZoom = if (g.constrainCrop) {
            1f + abs(g.vertical) / 280f + abs(g.horizontal) / 280f + abs(g.distortion) / 500f
        } else 1f
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uGeomA"),
            g.distortion / 100f,
            g.vertical / 100f,
            g.horizontal / 100f,
            g.aspect / 100f
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uGeomB"),
            (g.scale / 100f).coerceIn(0.4f, 1.8f),
            g.xOffset / 100f,
            g.yOffset / 100f,
            autoZoom
        )
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uOptics"),
            if (params.optics.removeChromaticAberration) 1f else 0f,
            if (params.optics.enableLensCorrections) 1f else 0f
        )

        // Global Light & Color
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uGlobalLightA"),
            params.exposure,
            params.contrast / 100f,
            params.highlights / 100f,
            params.shadows / 100f
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uGlobalLightB"),
            params.whites / 100f,
            params.blacks / 100f,
            params.temperature / 100f,
            params.tint / 100f
        )
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uGlobalColorC"),
            params.vibrance / 100f,
            params.saturation / 100f,
            if (params.isBlackAndWhite) 1f else 0f,
            params.effects.dehaze / 100f
        )
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uBypassColor"), if (bypassColor) 1f else 0f)

        // Profile
        val prof = ProfilePresets.specFor(params.profile.profileId)
        val profAmt = if (params.profile.isModified) params.profile.amount / 100f else 0f
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uProfileA"),
            prof.contrast, prof.saturation, prof.warmth, prof.shadowLift
        )
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uProfileB"),
            profAmt,
            if (prof.isMonochrome) 1f else 0f
        )

        // Tone Curve
        GLES20.glUniform1f(
            GLES20.glGetUniformLocation(program, "uHasCurve"),
            if (hasCurveLut && params.toneCurve.isModified) 1f else 0f
        )

        // HSL Color Mix
        GLES20.glUniform1f(
            GLES20.glGetUniformLocation(program, "uHasHsl"),
            if (params.colorMix.isModified) 1f else 0f
        )
        val hslArr = FloatArray(24)
        for (i in 0 until 8) {
            val band = params.colorMix.bandAt(i)
            hslArr[i * 3] = band.hue / 100f
            hslArr[i * 3 + 1] = band.saturation / 100f
            hslArr[i * 3 + 2] = band.luminance / 100f
        }
        GLES20.glUniform3fv(GLES20.glGetUniformLocation(program, "uHsl"), 8, hslArr, 0)

        // Color Grading
        val cg = params.colorGrading
        GLES20.glUniform1f(
            GLES20.glGetUniformLocation(program, "uHasGrading"),
            if (cg.isModified) 1f else 0f
        )
        val sT = wheelToTint(cg.shadows)
        val mT = wheelToTint(cg.midtones)
        val hT = wheelToTint(cg.highlights)
        val gT = wheelToTint(cg.global)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCgShadows"), sT[0], sT[1], sT[2], sT[3])
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCgMidtones"), mT[0], mT[1], mT[2], mT[3])
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCgHighlights"), hT[0], hT[1], hT[2], hT[3])
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCgGlobal"), gT[0], gT[1], gT[2], gT[3])
        GLES20.glUniform2f(
            GLES20.glGetUniformLocation(program, "uCgBlendBalance"),
            cg.blending / 100f,
            cg.balance / 100f
        )

        // Vignette & Grain
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uVignette"),
            params.effects.vignetteAmount / 100f,
            params.effects.vignetteMidpoint / 100f,
            params.effects.vignetteFeather / 100f,
            0f
        )
        GLES20.glUniform3f(
            GLES20.glGetUniformLocation(program, "uGrain"),
            params.effects.grainAmount / 100f,
            params.effects.grainSize / 100f,
            params.effects.grainRoughness / 100f
        )

        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHasBlurMask"), if (hasBlurMask) 1f else 0f)

        // Local masks
        val masks: List<EditMask> = if (hasPackedMasks) params.masks.take(6) else emptyList()
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uMaskCount"), masks.size)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uOverlayMaskIdx"), overlayMaskIndex)

        val lightA = FloatArray(24)
        val lightB = FloatArray(24)
        val colorC = FloatArray(24)
        for (i in masks.indices) {
            val m = masks[i]
            val adj = m.adjustments
            val o = i * 4
            lightA[o] = adj.exposure
            lightA[o + 1] = adj.contrast / 100f
            lightA[o + 2] = adj.highlights / 100f
            lightA[o + 3] = adj.shadows / 100f

            lightB[o] = adj.whites / 100f
            lightB[o + 1] = adj.blacks / 100f
            lightB[o + 2] = adj.temperature / 100f
            lightB[o + 3] = adj.tint / 100f

            colorC[o] = adj.vibrance / 100f
            colorC[o + 1] = adj.saturation / 100f
            colorC[o + 2] = if (m.visible) 1f else 0f
            colorC[o + 3] = 0f
        }
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "uMaskLightA"), 6, lightA, 0)
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "uMaskLightB"), 6, lightB, 0)
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(program, "uMaskColorC"), 6, colorC, 0)
    }
}
