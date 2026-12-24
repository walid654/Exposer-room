package com.example.domain.model

import com.squareup.moshi.JsonClass
import kotlin.math.abs

@JsonClass(generateAdapter = false)
data class CurvePoint(val x: Float, val y: Float)

@JsonClass(generateAdapter = false)
data class ToneCurveParams(
    val rgb: List<CurvePoint> = defaultPoints(),
    val red: List<CurvePoint> = defaultPoints(),
    val green: List<CurvePoint> = defaultPoints(),
    val blue: List<CurvePoint> = defaultPoints()
) {
    val isModified: Boolean
        get() = rgb != defaultPoints() || red != defaultPoints() || green != defaultPoints() || blue != defaultPoints()

    companion object {
        fun defaultPoints(): List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
    }
}

@JsonClass(generateAdapter = false)
data class HslBand(
    val hue: Float = 0f,        // -100..100
    val saturation: Float = 0f, // -100..100
    val luminance: Float = 0f   // -100..100
) {
    val isModified: Boolean
        get() = abs(hue) > 0.5f || abs(saturation) > 0.5f || abs(luminance) > 0.5f
}

@JsonClass(generateAdapter = false)
data class ColorMixParams(
    val red: HslBand = HslBand(),
    val orange: HslBand = HslBand(),
    val yellow: HslBand = HslBand(),
    val green: HslBand = HslBand(),
    val aqua: HslBand = HslBand(),
    val blue: HslBand = HslBand(),
    val purple: HslBand = HslBand(),
    val magenta: HslBand = HslBand()
) {
    val isModified: Boolean
        get() = listOf(red, orange, yellow, green, aqua, blue, purple, magenta).any { it.isModified }

    fun bandAt(index: Int): HslBand = when (index) {
        0 -> red; 1 -> orange; 2 -> yellow; 3 -> green
        4 -> aqua; 5 -> blue; 6 -> purple; else -> magenta
    }

    fun updateAt(index: Int, band: HslBand): ColorMixParams = when (index) {
        0 -> copy(red = band); 1 -> copy(orange = band); 2 -> copy(yellow = band); 3 -> copy(green = band)
        4 -> copy(aqua = band); 5 -> copy(blue = band); 6 -> copy(purple = band); else -> copy(magenta = band)
    }
}

@JsonClass(generateAdapter = false)
data class ColorWheelValue(
    val hue: Float = 0f,        // 0..360
    val saturation: Float = 0f, // 0..100
    val luminance: Float = 0f   // -100..100
) {
    val isModified: Boolean get() = saturation > 0.5f || abs(luminance) > 0.5f
}

@JsonClass(generateAdapter = false)
data class ColorGradingParams(
    val shadows: ColorWheelValue = ColorWheelValue(),
    val midtones: ColorWheelValue = ColorWheelValue(),
    val highlights: ColorWheelValue = ColorWheelValue(),
    val global: ColorWheelValue = ColorWheelValue(),
    val blending: Float = 50f, // 0..100
    val balance: Float = 0f    // -100..100
) {
    val isModified: Boolean
        get() = shadows.isModified || midtones.isModified || highlights.isModified || global.isModified
}

enum class BokehShape {
    CIRCLE,
    BUBBLE,
    FIVE_BLADE,
    RING,
    OVAL,
    CAT_EYE
}

enum class BlurDebugView {
    FINAL,
    ALPHA_MATTE,
    DEPTH_MAP,
    INPAINTED_BG,
    BLURRED_LAYER
}

enum class BlurRefineBrushMode {
    ADD,
    ERASE,
    FEATHER
}

@JsonClass(generateAdapter = false)
data class BlurRefineStroke(
    val points: List<BrushPoint> = emptyList(),
    val mode: BlurRefineBrushMode = BlurRefineBrushMode.ADD,
    val size: Float = 0.06f,
    val feather: Float = 0.50f
)

@JsonClass(generateAdapter = false)
data class BlurParams(
    val amount: Float = 0f,          // 0..100
    val bokehShape: BokehShape = BokehShape.CIRCLE,
    val focusSubject: Boolean = true, // true = focus foreground/subject, false = focus background
    val cachedSubjectMaskPath: String? = null,
    val focalDepth: Float = 0.78f,    // 0..1 normalized inverse depth of subject focal plane
    val hasDepthMap: Boolean = false,
    val useOnlineAi: Boolean = true,
    val matteSource: String = "on_device", // "cloudflare" or "on_device"
    val refineStrokes: List<BlurRefineStroke> = emptyList()
) {
    val isModified: Boolean get() = amount > 0.5f
}

@JsonClass(generateAdapter = false)
data class EffectsParams(
    val texture: Float = 0f,          // -100..100
    val clarity: Float = 0f,          // -100..100
    val dehaze: Float = 0f,           // -100..100
    val vignetteAmount: Float = 0f,   // -100..100
    val vignetteMidpoint: Float = 50f,// 0..100
    val vignetteFeather: Float = 50f, // 0..100
    val grainAmount: Float = 0f,      // 0..100
    val grainSize: Float = 25f,       // 0..100
    val grainRoughness: Float = 50f   // 0..100
) {
    val isModified: Boolean
        get() = abs(texture) > 0.5f || abs(clarity) > 0.5f || abs(dehaze) > 0.5f ||
            abs(vignetteAmount) > 0.5f || grainAmount > 0.5f
}

@JsonClass(generateAdapter = false)
data class DetailParams(
    val sharpeningAmount: Float = 0f,      // 0..150
    val sharpeningRadius: Float = 1.0f,    // 0.5..3.0
    val sharpeningDetail: Float = 25f,     // 0..100
    val sharpeningMasking: Float = 0f,     // 0..100
    val noiseReduction: Float = 0f,        // 0..100
    val noiseDetail: Float = 50f,          // 0..100
    val noiseContrast: Float = 0f,         // 0..100
    val colorNoiseReduction: Float = 0f,   // 0..100
    val colorNoiseDetail: Float = 50f,     // 0..100
    val colorNoiseSmoothness: Float = 50f  // 0..100
) {
    val isModified: Boolean
        get() = sharpeningAmount > 0.5f || noiseReduction > 0.5f || colorNoiseReduction > 0.5f
}

@JsonClass(generateAdapter = false)
data class OpticsParams(
    val removeChromaticAberration: Boolean = false,
    val enableLensCorrections: Boolean = false
) {
    val isModified: Boolean get() = removeChromaticAberration || enableLensCorrections
}

@JsonClass(generateAdapter = false)
data class GeometryParams(
    val distortion: Float = 0f,      // -100..100
    val vertical: Float = 0f,        // -100..100
    val horizontal: Float = 0f,      // -100..100
    val rotate: Float = 0f,          // -45..45
    val aspect: Float = 0f,          // -100..100
    val scale: Float = 100f,         // 50..150
    val xOffset: Float = 0f,         // -100..100
    val yOffset: Float = 0f,         // -100..100
    val constrainCrop: Boolean = false
) {
    val isModified: Boolean
        get() = abs(distortion) > 0.5f || abs(vertical) > 0.5f || abs(horizontal) > 0.5f ||
            abs(rotate) > 0.1f || abs(aspect) > 0.5f || abs(scale - 100f) > 0.5f ||
            abs(xOffset) > 0.5f || abs(yOffset) > 0.5f
}

enum class ProfileId {
    NONE,
    EXPOSURE_STANDARD,
    VIVID,
    PORTRAIT_SOFT,
    CINEMATIC,
    WARM_FILM,
    MATTE_MOODY,
    BW_HIGH_CONTRAST,
    CRISP_LANDSCAPE
}

@JsonClass(generateAdapter = false)
data class ProfileParams(
    val profileId: ProfileId = ProfileId.NONE,
    val amount: Float = 100f // 0..200
) {
    val isModified: Boolean get() = profileId != ProfileId.NONE && amount > 1f
}
