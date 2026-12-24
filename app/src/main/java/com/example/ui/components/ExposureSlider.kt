package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs

@Composable
fun ExposureSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    defaultValue: Float = 0f,
    formattedValue: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    trackColors: List<Color>? = null,
    testTag: String = ""
) {
    val haptic = LocalHapticFeedback.current
    var widthPx by remember { mutableFloatStateOf(1f) }
    val minV = valueRange.start
    val maxV = valueRange.endInclusive
    val span = (maxV - minV).coerceAtLeast(0.0001f)
    val normValue = ((value - minV) / span).coerceIn(0f, 1f)
    val normDefault = ((defaultValue - minV) / span).coerceIn(0f, 1f)
    val isModified = abs(value - defaultValue) > span * 0.004f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .pointerInput(defaultValue) {
                detectTapGestures(
                    onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onValueChange(defaultValue)
                        onValueChangeFinished()
                    }
                )
            }
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isModified) TextPrimary else TextSecondary
            )
            Box(
                modifier = Modifier
                    .background(
                        color = if (isModified) ApertureGold.copy(alpha = 0.16f) else PanelElevated,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isModified) ApertureGold else TextSecondary
                )
            }
        }

        // 48.dp minimum interactive touch height
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(minV, maxV) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                            val next = minV + frac * span
                            onValueChange(snapNearZero(next, defaultValue, span))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                            val next = minV + frac * span
                            val snapped = snapNearZero(next, defaultValue, span)
                            if (snapped == defaultValue && value != defaultValue) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onValueChange(snapped)
                        },
                        onDragEnd = { onValueChangeFinished() },
                        onDragCancel = { onValueChangeFinished() }
                    )
                }
                .pointerInput(minV, maxV) {
                    detectTapGestures(
                        onTap = { offset ->
                            val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                            val next = snapNearZero(minV + frac * span, defaultValue, span)
                            onValueChange(next)
                            onValueChangeFinished()
                        },
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onValueChange(defaultValue)
                            onValueChangeFinished()
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                val trackH = 4.dp.toPx()
                val cy = size.height / 2f
                val pad = 8.dp.toPx()
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)

                if (trackColors != null && trackColors.size >= 2) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = trackColors.map { it.copy(alpha = 0.72f) },
                            startX = pad,
                            endX = pad + usableW
                        ),
                        topLeft = Offset(pad, cy - trackH / 2f),
                        size = Size(usableW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    )
                } else {
                    drawRoundRect(
                        color = HairlineBorder,
                        topLeft = Offset(pad, cy - trackH / 2f),
                        size = Size(usableW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    )

                    val startFrac = minOf(normDefault, normValue)
                    val endFrac = maxOf(normDefault, normValue)
                    val fillStartX = pad + startFrac * usableW
                    val fillW = ((endFrac - startFrac) * usableW).coerceAtLeast(0f)
                    if (fillW > 0.5f) {
                        drawRoundRect(
                            color = ApertureGold,
                            topLeft = Offset(fillStartX, cy - trackH / 2f),
                            size = Size(fillW, trackH),
                            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                        )
                    }
                }

                // Center zero tick
                val zeroX = pad + normDefault * usableW
                drawLine(
                    color = TextSecondary.copy(alpha = 0.65f),
                    start = Offset(zeroX, cy - 6.dp.toPx()),
                    end = Offset(zeroX, cy + 6.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )

                // Thumb
                val thumbX = pad + normValue * usableW
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = 9.5.dp.toPx(),
                    center = Offset(thumbX, cy + 1.dp.toPx())
                )
                drawCircle(
                    color = if (isModified) ApertureGold else TextPrimary,
                    radius = 8.dp.toPx(),
                    center = Offset(thumbX, cy)
                )
                drawCircle(
                    color = Color(0xFF0A0B0E),
                    radius = 3.dp.toPx(),
                    center = Offset(thumbX, cy)
                )
            }
        }
    }
}

private fun snapNearZero(value: Float, defaultValue: Float, span: Float): Float {
    return if (abs(value - defaultValue) < span * 0.012f) defaultValue else value
}
