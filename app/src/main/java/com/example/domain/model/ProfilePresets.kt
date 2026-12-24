package com.example.domain.model

import androidx.annotation.StringRes
import com.example.R

data class ColorProfileSpec(
    val id: ProfileId,
    @param:StringRes val nameRes: Int,
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
    val shadowLift: Float,
    val isMonochrome: Boolean = false
)

object ProfilePresets {
    val all: List<ColorProfileSpec> = listOf(
        ColorProfileSpec(ProfileId.NONE, R.string.profile_none, 0f, 0f, 0f, 0f),
        ColorProfileSpec(ProfileId.EXPOSURE_STANDARD, R.string.profile_standard, 0.08f, 0.06f, 0.02f, 0.02f),
        ColorProfileSpec(ProfileId.VIVID, R.string.profile_vivid, 0.16f, 0.28f, 0.04f, 0f),
        ColorProfileSpec(ProfileId.PORTRAIT_SOFT, R.string.profile_portrait, -0.06f, -0.06f, 0.08f, 0.05f),
        ColorProfileSpec(ProfileId.CINEMATIC, R.string.profile_cinematic, 0.20f, -0.08f, -0.10f, 0.04f),
        ColorProfileSpec(ProfileId.WARM_FILM, R.string.profile_warm_film, 0.12f, 0.05f, 0.20f, 0.07f),
        ColorProfileSpec(ProfileId.MATTE_MOODY, R.string.profile_matte, -0.04f, -0.20f, -0.06f, 0.11f),
        ColorProfileSpec(ProfileId.BW_HIGH_CONTRAST, R.string.profile_bw_contrast, 0.34f, -1f, 0f, -0.02f, isMonochrome = true),
        ColorProfileSpec(ProfileId.CRISP_LANDSCAPE, R.string.profile_landscape, 0.18f, 0.22f, -0.04f, 0f)
    )

    fun specFor(id: ProfileId): ColorProfileSpec = all.firstOrNull { it.id == id } ?: all.first()
}
