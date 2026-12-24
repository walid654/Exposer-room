package com.example.engine

import android.opengl.GLES20
import com.example.domain.model.EditParams
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max

/**
 * Lightweight GPU pass that warps the combined Lens Blur guide texture
 * (R = Subject/Hair Matte, G = Depth Anything V2 Depth, B = hasDepth flag)
 * into exact display / cropped / perspective-corrected / tiled export coordinates
 * so Pass 2 (`SpatialPostShader`) samples matte and depth with pixel-exact alignment.
 */
object BlurGuideShader {

    const val FRAGMENT_SHADER = """
        precision highp float;

        uniform sampler2D uBlurMaskTex;
        varying vec2 vTexCoord;

        uniform vec4 uCropRect;
        uniform vec4 uMaskSubRect;
        uniform float uRotation90;
        uniform float uStraighten;
        uniform float uStraightenScale;
        uniform vec2 uFlip;
        uniform float uImageAspect;
        uniform float uApplyCrop;

        uniform vec4 uGeomA;
        uniform vec4 uGeomB;
        uniform vec2 uOptics;

        vec2 transformUv(vec2 uv) {
            vec2 p = mix(uv, vec2(
                mix(uCropRect.x, uCropRect.z, uv.x),
                mix(uCropRect.y, uCropRect.w, uv.y)
            ), uApplyCrop);

            vec2 c = p - 0.5;
            c.x *= uFlip.x;
            c.y *= uFlip.y;

            if (uApplyCrop > 0.5) {
                float scaleVal = max(0.35, uGeomB.x * max(1.0, uGeomB.w));
                c = c / scaleVal - vec2(uGeomB.y * 0.25, uGeomB.z * 0.25);

                float asp = uGeomA.w;
                if (abs(asp) > 0.001) {
                    float factor = 1.0 + asp * 0.30;
                    c = vec2(c.x * factor, c.y / factor);
                }

                float ky = uGeomA.y * 0.42;
                float kx = uGeomA.z * 0.42;
                if (abs(kx) > 0.001 || abs(ky) > 0.001) {
                    float denom = max(0.25, 1.0 + c.y * ky + c.x * kx);
                    c = c / denom;
                }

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

        void main() {
            vec2 uv = transformUv(vTexCoord);
            if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                gl_FragColor = vec4(1.0, 1.0, 0.0, 1.0);
                return;
            }
            vec2 mUv = mix(uMaskSubRect.xy, uMaskSubRect.zw, uv);
            vec4 g = texture2D(uBlurMaskTex, mUv);
            gl_FragColor = vec4(g.r, g.g, g.b, 1.0);
        }
    """

    fun bindUniforms(
        program: Int,
        params: EditParams,
        rotatedAspect: Float,
        applyCrop: Boolean,
        maskSubRect: FloatArray = floatArrayOf(0f, 0f, 1f, 1f)
    ) {
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val combinedDeg = params.straightenDegrees + if (applyCrop) params.geometry.rotate else 0f
        val rad = combinedDeg * (PI.toFloat() / 180f)
        val straightenScale = ExposureShader.computeStraightenScale(combinedDeg, rotatedAspect)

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
    }
}
