package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val FrauncesFontFamily = FontFamily(
    Font(R.font.fraunces, FontWeight.Black)
)

val IbmPlexMonoFamily = FontFamily(
    Font(R.font.ibm_plex_mono, FontWeight.Normal),
    Font(R.font.ibm_plex_mono, FontWeight.Medium),
    Font(R.font.ibm_plex_mono, FontWeight.SemiBold),
    Font(R.font.ibm_plex_mono, FontWeight.Bold)
)

val HindSiliguriFamily = FontFamily(
    Font(R.font.hind_siliguri, FontWeight.Normal),
    Font(R.font.hind_siliguri, FontWeight.Medium),
    Font(R.font.hind_siliguri, FontWeight.SemiBold),
    Font(R.font.hind_siliguri, FontWeight.Bold)
)

/**
 * Picks IBM Plex Mono for English/Latin UI copy and Hind Siliguri for Bangla copy
 * so both scripts render sharply using locally bundled TTF fonts.
 */
@Composable
@ReadOnlyComposable
fun retroBodyFontFamily(): FontFamily =
    if (LocalRetroLanguage.current == "bn") HindSiliguriFamily else IbmPlexMonoFamily

fun retroFontFor(text: String, languageCode: String = "en"): FontFamily =
    if (languageCode == "bn" || text.any { it in '\u0980'..'\u09FF' }) {
        HindSiliguriFamily
    } else {
        IbmPlexMonoFamily
    }

fun buildExposureTypography(languageCode: String): Typography {
    val bodyFamily = if (languageCode == "bn") HindSiliguriFamily else IbmPlexMonoFamily
    return Typography(
        displaySmall = TextStyle(
            fontFamily = FrauncesFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 34.sp,
            lineHeight = 36.sp,
            letterSpacing = (-1.02).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = FrauncesFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 22.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.4).sp
        ),
        titleMedium = TextStyle(
            fontFamily = FrauncesFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 20.sp,
            lineHeight = 24.sp
        ),
        titleSmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.8.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            lineHeight = 22.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            lineHeight = 19.sp
        ),
        labelLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.6.sp
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.5.sp
        ),
        labelSmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            letterSpacing = 0.9.sp
        )
    )
}
