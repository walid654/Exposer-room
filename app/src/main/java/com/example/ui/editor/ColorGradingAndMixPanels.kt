package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ColorGradingParams
import com.example.domain.model.ColorMixParams
import com.example.domain.model.ColorWheelValue
import com.example.domain.model.HslBand
import com.example.ui.components.ExposureSlider
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val HslBandColors = listOf(
    Color(0xFFE53935), // Red
    Color(0xFFFB8C00), // Orange
    Color(0xFFFDD835), // Yellow
    Color(0xFF43A047), // Green
    Color(0xFF00ACC1), // Aqua
    Color(0xFF1E88E5), // Blue
    Color(0xFF8E24AA), // Purple
    Color(0xFFD81B60)  // Magenta
)

@Composable
fun ColorMixPanel(
    colorMix: ColorMixParams,
    onUpdateMixLive: (ColorMixParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetMix: () -> Unit,
    onDone: () -> Unit
) {
    var selectedBandIdx by remember { mutableIntStateOf(0) }
    val band = colorMix.bandAt(selectedBandIdx)
    val bandColor = HslBandColors[selectedBandIdx]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.mix_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (colorMix.isModified) {
                    TextButton(onClick = onResetMix) {
                        Text(str(R.string.reset_action), color = TextSecondary)
                    }
                }
                Surface(
                    onClick = onDone,
                    shape = RoundedCornerShape(10.dp),
                    color = ApertureGold
                ) {
                    Text(
                        text = str(R.string.done),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 8 Hue Circles (Red .. Magenta)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HslBandColors.forEachIndexed { idx, col ->
                val isSelected = idx == selectedBandIdx
                val isBandModified = colorMix.bandAt(idx).isModified
                Surface(
                    onClick = { selectedBandIdx = idx },
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(if (isSelected) 2.5.dp else 1.dp, if (isSelected) Color.White else HairlineBorder),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .background(col, CircleShape)
                        )
                        if (isBandModified) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .size(5.dp)
                                    .background(Color.White, CircleShape)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        ExposureSlider(
            label = str(R.string.mix_hue),
            value = band.hue,
            valueRange = -100f..100f,
            formattedValue = formatSigned(band.hue),
            onValueChange = { v -> onUpdateMixLive(colorMix.updateAt(selectedBandIdx, band.copy(hue = v))) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.mix_saturation),
            value = band.saturation,
            valueRange = -100f..100f,
            formattedValue = formatSigned(band.saturation),
            trackColors = listOf(Color(0xFF7A7D85), bandColor),
            onValueChange = { v -> onUpdateMixLive(colorMix.updateAt(selectedBandIdx, band.copy(saturation = v))) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.mix_luminance),
            value = band.luminance,
            valueRange = -100f..100f,
            formattedValue = formatSigned(band.luminance),
            trackColors = listOf(Color.Black, bandColor, Color.White),
            onValueChange = { v -> onUpdateMixLive(colorMix.updateAt(selectedBandIdx, band.copy(luminance = v))) },
            onValueChangeFinished = onChangeFinished
        )
    }
}

@Composable
fun ColorGradingPanel(
    grading: ColorGradingParams,
    onUpdateGradingLive: (ColorGradingParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetGrading: () -> Unit,
    onDone: () -> Unit
) {
    var wheelIdx by remember { mutableIntStateOf(0) } // 0=Shadows, 1=Midtones, 2=Highlights, 3=Global
    val activeWheel = when (wheelIdx) {
        0 -> grading.shadows
        1 -> grading.midtones
        2 -> grading.highlights
        else -> grading.global
    }

    fun applyWheel(nextWheel: ColorWheelValue) {
        val next = when (wheelIdx) {
            0 -> grading.copy(shadows = nextWheel)
            1 -> grading.copy(midtones = nextWheel)
            2 -> grading.copy(highlights = nextWheel)
            else -> grading.copy(global = nextWheel)
        }
        onUpdateGradingLive(next)
    }

    val latestWheel by rememberUpdatedState(activeWheel)
    val latestGrading by rememberUpdatedState(grading)
    val latestWheelIdx by rememberUpdatedState(wheelIdx)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.btn_grading),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (grading.isModified) {
                    TextButton(onClick = onResetGrading) {
                        Text(str(R.string.reset_action), color = TextSecondary)
                    }
                }
                Surface(
                    onClick = onDone,
                    shape = RoundedCornerShape(10.dp),
                    color = ApertureGold
                ) {
                    Text(
                        text = str(R.string.done),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // 4 wheel mode chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                0 to str(R.string.grading_shadows),
                1 to str(R.string.grading_midtones),
                2 to str(R.string.grading_highlights),
                3 to str(R.string.grading_global)
            ).forEach { (idx, label) ->
                val selected = wheelIdx == idx
                Surface(
                    onClick = { wheelIdx = idx },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ApertureGold else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.height(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) ObsidianBg else TextPrimary
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Color Wheel
            Box(
                modifier = Modifier.size(124.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    val w = ColorWheelValue(0f, 0f, latestWheel.luminance)
                                    val next = when (latestWheelIdx) {
                                        0 -> latestGrading.copy(shadows = w)
                                        1 -> latestGrading.copy(midtones = w)
                                        2 -> latestGrading.copy(highlights = w)
                                        else -> latestGrading.copy(global = w)
                                    }
                                    onUpdateGradingLive(next)
                                    onChangeFinished()
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDrag = { change, _ ->
                                    change.consume()
                                    val cx = size.width / 2f
                                    val cy = size.height / 2f
                                    val r = (minOf(cx, cy) - 6.dp.toPx()).coerceAtLeast(1f)
                                    val dx = change.position.x - cx
                                    val dy = change.position.y - cy
                                    val dist = (hypot(dx.toDouble(), dy.toDouble()).toFloat() / r).coerceIn(0f, 1f)
                                    val angleDeg = (((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 360f) % 360f)
                                    val nextWheel = latestWheel.copy(hue = angleDeg, saturation = dist * 100f)
                                    val next = when (latestWheelIdx) {
                                        0 -> latestGrading.copy(shadows = nextWheel)
                                        1 -> latestGrading.copy(midtones = nextWheel)
                                        2 -> latestGrading.copy(highlights = nextWheel)
                                        else -> latestGrading.copy(global = nextWheel)
                                    }
                                    onUpdateGradingLive(next)
                                },
                                onDragEnd = { onChangeFinished() },
                                onDragCancel = { onChangeFinished() }
                            )
                        }
                ) {
                    val radius = (minOf(size.width, size.height) / 2f) - 6.dp.toPx()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val sweep = Brush.sweepGradient(
                        colors = listOf(
                            Color.Red, Color.Yellow, Color.Green, Color.Cyan,
                            Color.Blue, Color.Magenta, Color.Red
                        ),
                        center = center
                    )
                    drawCircle(brush = sweep, radius = radius, center = center)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF888C94), Color.Transparent),
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center
                    )
                    drawCircle(HairlineBorder, radius = radius, center = center, style = Stroke(width = 1.5.dp.toPx()))

                    // Handle indicator
                    val rad = activeWheel.hue * (PI.toFloat() / 180f)
                    val mag = (activeWheel.saturation / 100f).coerceIn(0f, 1f) * radius
                    val knob = Offset(center.x + cos(rad) * mag, center.y + sin(rad) * mag)
                    drawCircle(Color.White, radius = 6.dp.toPx(), center = knob, style = Stroke(width = 2.dp.toPx()))
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                ExposureSlider(
                    label = str(R.string.grading_luminance),
                    value = activeWheel.luminance,
                    valueRange = -100f..100f,
                    formattedValue = formatSigned(activeWheel.luminance),
                    onValueChange = { v -> applyWheel(activeWheel.copy(luminance = v)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.grading_blending),
                    value = grading.blending,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = grading.blending.roundToInt().toString(),
                    onValueChange = { v -> onUpdateGradingLive(grading.copy(blending = v)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
        }

        ExposureSlider(
            label = str(R.string.grading_balance),
            value = grading.balance,
            valueRange = -100f..100f,
            formattedValue = formatSigned(grading.balance),
            onValueChange = { v -> onUpdateGradingLive(grading.copy(balance = v)) },
            onValueChangeFinished = onChangeFinished
        )
    }
}

private fun formatSigned(v: Float): String {
    val i = v.roundToInt()
    return if (i > 0) "+$i" else i.toString()
}
