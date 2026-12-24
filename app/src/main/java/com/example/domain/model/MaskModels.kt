package com.example.domain.model

import com.squareup.moshi.JsonClass
import java.util.UUID
import kotlin.math.abs

enum class MaskToolType {
    PEOPLE,
    SELECT_SUBJECT,
    SELECT_SKY,
    SELECT_BACKGROUND,
    BRUSH,
    LINEAR_GRADIENT,
    RADIAL_GRADIENT,
    COLOR_RANGE,
    LUMINANCE_RANGE
}

enum class MaskCombineOp {
    ADD,
    SUBTRACT,
    INTERSECT
}

@JsonClass(generateAdapter = false)
data class BrushPoint(
    val x: Float,
    val y: Float
)

@JsonClass(generateAdapter = false)
data class BrushStroke(
    val points: List<BrushPoint>,
    val size: Float = 0.07f,
    val feather: Float = 0.55f,
    val flow: Float = 1.0f,
    val isEraser: Boolean = false
)

@JsonClass(generateAdapter = false)
data class MaskComponent(
    val id: String = UUID.randomUUID().toString(),
    val type: MaskToolType,
    val operation: MaskCombineOp = MaskCombineOp.ADD,
    val inverted: Boolean = false,
    val cachedMaskPath: String? = null,
    val aiRefineFeather: Float = 0f,

    // Brush
    val brushStrokes: List<BrushStroke> = emptyList(),

    // Linear Gradient (normalized image coordinates [0..1])
    val linearStartX: Float = 0.5f,
    val linearStartY: Float = 0.15f,
    val linearEndX: Float = 0.5f,
    val linearEndY: Float = 0.72f,

    // Radial Gradient (normalized image coordinates [0..1])
    val radialCenterX: Float = 0.5f,
    val radialCenterY: Float = 0.5f,
    val radialRadiusX: Float = 0.30f,
    val radialRadiusY: Float = 0.28f,
    val radialFeather: Float = 0.50f,

    // Color Range
    val colorSampleR: Float = 0.5f,
    val colorSampleG: Float = 0.5f,
    val colorSampleB: Float = 0.5f,
    val colorTolerance: Float = 0.26f,
    val colorSampled: Boolean = false,

    // Luminance Range
    val lumaMin: Float = 0.15f,
    val lumaMax: Float = 0.85f,
    val lumaFalloff: Float = 0.15f
)

@JsonClass(generateAdapter = false)
data class MaskAdjustments(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f
) {
    val hasAdjustments: Boolean
        get() = abs(exposure) > 0.005f ||
            abs(contrast) > 0.1f ||
            abs(highlights) > 0.1f ||
            abs(shadows) > 0.1f ||
            abs(whites) > 0.1f ||
            abs(blacks) > 0.1f ||
            abs(temperature) > 0.1f ||
            abs(tint) > 0.1f ||
            abs(vibrance) > 0.1f ||
            abs(saturation) > 0.1f
}

@JsonClass(generateAdapter = false)
data class EditMask(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val visible: Boolean = true,
    val inverted: Boolean = false,
    val components: List<MaskComponent> = emptyList(),
    val adjustments: MaskAdjustments = MaskAdjustments()
)
