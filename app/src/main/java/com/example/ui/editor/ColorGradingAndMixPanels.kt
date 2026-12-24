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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.ColorGradingParams
import com.example.domain.model.ColorMixParams
import com.example.domain.model.ColorWheelValue
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroChip
import com.example.ui.components.RetroSlider
import com.example.ui.i18n.str
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val HslBandColors = listOf(
    Color(0xFFE53935),
    Color(0xFFFB8C00),
    Color(0xFFFDD835),
    Color(0xFF43A047),
    Color(0xFF00ACC1),
    Color(0xFF1E88E5),
    Color(0xFF8E24AA),
    Color(0xFFD81B60)
)

@Composable
fun ColorMixPanel(
    colorMix: ColorMixParams,
    onUpdateMixLive: (ColorMixParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetMix: () -> Unit,
    onDone: () -> Unit
) {
    val c = RetroTheme.colors
    var selectedBandIdx by remember { mutableIntStateOf(0) }
    val band = colorMix.bandAt(selectedBandIdx)
    val bandColor = HslBandColors[selectedBandIdx]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.mix_title).uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = c.ink
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (colorMix.isModified) {
                    TextButton(onClick = onResetMix) {
                        Text(
                            text = str(R.string.reset_action).uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = c.accentOrange
                        )
                    }
                }
                RetroAmberButton(
                    onClick = onDone,
                    minHeight = 36.dp,
                    contentPaddingHorizontal = 14.dp
                ) {
                    Text(
                        text = str(R.string.done).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.amberInk
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HslBandColors.forEachIndexed { idx, col ->
                val isSelected = idx == selectedBandIdx
                val isBandModified = colorMix.bandAt(idx).isModified
                Surface(
                    onClick = { selectedBandIdx = idx },
                    shape = CircleShape,
                    color = if (isSelected) c.goldTop else c.inset,
                    border = BorderStroke(
                        if (isSelected) 2.dp else 1.dp,
                        if (isSelected) c.accentOrange else c.edge
                    ),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp)) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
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

        RetroSlider(
            label = str(R.string.mix_hue),
            value = band.hue,
            valueRange = -100f..100f,
            formattedValue = formatSigned(band.hue),
            onValueChange = { v -> onUpdateMixLive(colorMix.updateAt(selectedBandIdx, band.copy(hue = v))) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.mix_saturation),
            value = band.saturation,
            valueRange = -100f..100f,
            formattedValue = formatSigned(band.saturation),
            trackColors = listOf(Color(0xFF7A7D85), bandColor),
            onValueChange = { v -> onUpdateMixLive(colorMix.updateAt(selectedBandIdx, band.copy(saturation = v))) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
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
    val c = RetroTheme.colors
    var wheelIdx by remember { mutableIntStateOf(0) }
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
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.btn_grading).uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = c.ink
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (grading.isModified) {
                    TextButton(onClick = onResetGrading) {
                        Text(
                            text = str(R.string.reset_action).uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = c.accentOrange
                        )
                    }
                }
                RetroAmberButton(
                    onClick = onDone,
                    minHeight = 36.dp,
                    contentPaddingHorizontal = 14.dp
                ) {
                    Text(
                        text = str(R.string.done).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.amberInk
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to str(R.string.grading_shadows),
                1 to str(R.string.grading_midtones),
                2 to str(R.string.grading_highlights),
                3 to str(R.string.grading_global)
            ).forEach { (idx, label) ->
                RetroChip(
                    label = label,
                    selected = wheelIdx == idx,
                    minHeight = 36.dp,
                    fontSize = 10.sp,
                    onClick = { wheelIdx = idx }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(116.dp),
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
                    drawCircle(c.edge, radius = radius, center = center, style = Stroke(width = 2.dp.toPx()))

                    val rad = activeWheel.hue * (PI.toFloat() / 180f)
                    val mag = (activeWheel.saturation / 100f).coerceIn(0f, 1f) * radius
                    val knob = Offset(center.x + cos(rad) * mag, center.y + sin(rad) * mag)
                    drawCircle(Color.White, radius = 6.dp.toPx(), center = knob, style = Stroke(width = 2.2.dp.toPx()))
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                RetroSlider(
                    label = str(R.string.grading_luminance),
                    value = activeWheel.luminance,
                    valueRange = -100f..100f,
                    formattedValue = formatSigned(activeWheel.luminance),
                    onValueChange = { v -> applyWheel(activeWheel.copy(luminance = v)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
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

        RetroSlider(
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
