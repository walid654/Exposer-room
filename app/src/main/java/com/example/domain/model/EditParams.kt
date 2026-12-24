package com.example.domain.model

import com.squareup.moshi.JsonClass
import kotlin.math.abs

enum class CropAspectRatio(val ratio: Float?) {
    ORIGINAL(null),
    FREE(null),
    SQUARE_1_1(1f),
    PORTRAIT_4_5(4f / 5f),
    PORTRAIT_3_4(3f / 4f),
    LANDSCAPE_4_3(4f / 3f),
    LANDSCAPE_3_2(3f / 2f),
    PORTRAIT_2_3(2f / 3f),
    LANDSCAPE_16_9(16f / 9f),
    PORTRAIT_9_16(9f / 16f)
}

@JsonClass(generateAdapter = false)
data class EditParams(
    // Light (-5..+5 EV, others -100..+100)
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,

    // Color (-100..+100)
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f,

    // Crop & Geometry
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val rotationDegrees90: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val aspectRatioPreset: CropAspectRatio = CropAspectRatio.ORIGINAL,

    // Phase 2-4 & Video Feature Groups
    val isBlackAndWhite: Boolean = false,
    val toneCurve: ToneCurveParams = ToneCurveParams(),
    val colorMix: ColorMixParams = ColorMixParams(),
    val colorGrading: ColorGradingParams = ColorGradingParams(),
    val blur: BlurParams = BlurParams(),
    val effects: EffectsParams = EffectsParams(),
    val detail: DetailParams = DetailParams(),
    val optics: OpticsParams = OpticsParams(),
    val geometry: GeometryParams = GeometryParams(),
    val profile: ProfileParams = ProfileParams(),

    // Non-destructive Local Masks (up to 6 active GPU mask layers)
    val masks: List<EditMask> = emptyList()
) {
    val hasLightEdits: Boolean
        get() = abs(exposure) > 0.005f ||
            abs(contrast) > 0.1f ||
            abs(highlights) > 0.1f ||
            abs(shadows) > 0.1f ||
            abs(whites) > 0.1f ||
            abs(blacks) > 0.1f ||
            toneCurve.isModified

    val hasColorEdits: Boolean
        get() = abs(temperature) > 0.1f ||
            abs(tint) > 0.1f ||
            abs(vibrance) > 0.1f ||
            abs(saturation) > 0.1f ||
            isBlackAndWhite ||
            colorMix.isModified ||
            colorGrading.isModified

    val hasCropEdits: Boolean
        get() = abs(cropLeft) > 0.001f ||
            abs(cropTop) > 0.001f ||
            abs(cropRight - 1f) > 0.001f ||
            abs(cropBottom - 1f) > 0.001f ||
            rotationDegrees90 % 360 != 0 ||
            abs(straightenDegrees) > 0.05f ||
            flipHorizontal ||
            flipVertical ||
            geometry.isModified

    val hasMaskEdits: Boolean
        get() = masks.any { it.visible && it.adjustments.hasAdjustments }

    val isEdited: Boolean
        get() = hasLightEdits || hasColorEdits || hasCropEdits ||
            blur.isModified || effects.isModified || detail.isModified ||
            optics.isModified || profile.isModified || hasMaskEdits

    fun resetLight(): EditParams = copy(
        exposure = 0f,
        contrast = 0f,
        highlights = 0f,
        shadows = 0f,
        whites = 0f,
        blacks = 0f,
        toneCurve = ToneCurveParams()
    )

    fun resetColor(): EditParams = copy(
        temperature = 0f,
        tint = 0f,
        vibrance = 0f,
        saturation = 0f,
        isBlackAndWhite = false,
        colorMix = ColorMixParams(),
        colorGrading = ColorGradingParams()
    )

    fun resetCrop(): EditParams = copy(
        cropLeft = 0f,
        cropTop = 0f,
        cropRight = 1f,
        cropBottom = 1f,
        rotationDegrees90 = 0,
        straightenDegrees = 0f,
        flipHorizontal = false,
        flipVertical = false,
        aspectRatioPreset = CropAspectRatio.ORIGINAL,
        geometry = GeometryParams()
    )
}
