package com.example.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.FrauncesFontFamily
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen 160° warm tactile background gradient matching Exposure Retro UI.
 */
@Composable
fun RetroAppBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val c = RetroTheme.colors
    Box(
        modifier = modifier.drawBehind {
            val angleRad = (160.0 * PI / 180.0)
            val dx = sin(angleRad).toFloat()
            val dy = -cos(angleRad).toFloat()
            val halfW = size.width / 2f
            val halfH = size.height / 2f
            val len = min(size.width, size.height) * 0.85f
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(c.bgTop, c.bgBottom),
                    start = Offset(halfW - dx * len, halfH - dy * len),
                    end = Offset(halfW + dx * len, halfH + dy * len)
                )
            )
        },
        content = content
    )
}

/**
 * Fraunces 900 "exposure" wordmark with signature orange "u" (#d8720c).
 */
@Composable
fun RetroWordmark(
    fontSize: TextUnit = 34.sp,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = c.ink)) { append("expos") }
            withStyle(SpanStyle(color = c.accentOrange)) { append("u") }
            withStyle(SpanStyle(color = c.ink)) { append("re") }
        },
        fontFamily = FrauncesFontFamily,
        fontWeight = FontWeight.Black,
        fontSize = fontSize,
        lineHeight = fontSize,
        letterSpacing = (-0.03f * fontSize.value).sp,
        modifier = modifier
    )
}

/**
 * Beveled panel container matching `.th` darkroom panel:
 * radius 22.dp, top highlight `hi`, drop shadow `0 10px 22px rgba(60,50,30,.18)`.
 */
@Composable
fun RetroPanelCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val c = RetroTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (c.isDark) 12.dp else 10.dp,
                shape = shape,
                ambientColor = c.panelShadow,
                spotColor = c.panelShadow
            )
            .clip(shape)
            .background(c.panel)
            .drawBehind {
                // Crisp top inner bevel highlight
                drawLine(
                    color = c.hi,
                    start = Offset(cornerRadius.toPx() * 0.6f, 1.dp.toPx()),
                    end = Offset(size.width - cornerRadius.toPx() * 0.6f, 1.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            },
        content = content
    )
}

/**
 * Raised tactile beveled button with hard bottom 3D edge shadow.
 */
@Composable
fun RetroButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 10.dp,
    edgeDepth: Dp = 3.dp,
    minHeight: Dp = 44.dp,
    topColor: Color? = null,
    bottomColor: Color? = null,
    edgeColor: Color? = null,
    contentPaddingHorizontal: Dp = 12.dp,
    testTag: String = "",
    contentDescription: String? = null,
    content: @Composable RowScope.() -> Unit
) {
    val c = RetroTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val shiftY by animateDpAsState(
        targetValue = if (pressed && enabled) (edgeDepth - 1.dp).coerceAtLeast(1.dp) else 0.dp,
        animationSpec = tween(durationMillis = 60),
        label = "retroBtnShift"
    )
    val tColor = topColor ?: c.btnTop
    val bColor = bottomColor ?: c.btnBottom
    val eColor = edgeColor ?: c.edge
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(bottom = edgeDepth)
    ) {
        // Hard bottom edge lip
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = edgeDepth)
                .clip(shape)
                .background(if (enabled) eColor else eColor.copy(alpha = 0.45f))
        )
        // Raised face
        Row(
            modifier = Modifier
                .offset(y = shiftY)
                .defaultMinSize(minHeight = minHeight)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        if (enabled) listOf(tColor, bColor)
                        else listOf(tColor.copy(alpha = 0.55f), bColor.copy(alpha = 0.55f))
                    )
                )
                .drawBehind {
                    drawLine(
                        color = if (topColor != null) Color.White.copy(alpha = 0.28f) else c.hi.copy(alpha = 0.65f),
                        start = Offset(cornerRadius.toPx() * 0.4f, 0.8.dp.toPx()),
                        end = Offset(size.width - cornerRadius.toPx() * 0.4f, 0.8.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(horizontal = contentPaddingHorizontal),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * Primary Amber CTA button (#ffb84f -> #f7941f, edge #b96308, text #2b1700).
 */
@Composable
fun RetroAmberButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 10.dp,
    minHeight: Dp = 44.dp,
    contentPaddingHorizontal: Dp = 14.dp,
    testTag: String = "",
    content: @Composable RowScope.() -> Unit
) {
    val c = RetroTheme.colors
    RetroButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = cornerRadius,
        edgeDepth = 3.dp,
        minHeight = minHeight,
        topColor = c.amberTop,
        bottomColor = c.amberBottom,
        edgeColor = c.amberEdge,
        contentPaddingHorizontal = contentPaddingHorizontal,
        testTag = testTag,
        content = content
    )
}

/**
 * Active/selected golden hardware chip (#fbd98c -> #f0bb58, edge #b9893f, text #33200a).
 */
@Composable
fun RetroChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 40.dp,
    fontSize: TextUnit = 11.sp,
    horizontalPadding: Dp = 12.dp,
    testTag: String = "",
    leadingContent: (@Composable () -> Unit)? = null
) {
    val c = RetroTheme.colors
    val textColor = if (selected) c.goldInk else c.ink
    RetroButton(
        onClick = onClick,
        modifier = modifier,
        cornerRadius = 9.dp,
        edgeDepth = 2.5.dp,
        minHeight = minHeight,
        topColor = if (selected) c.goldTop else null,
        bottomColor = if (selected) c.goldBottom else null,
        edgeColor = if (selected) c.goldEdge else null,
        contentPaddingHorizontal = horizontalPadding,
        testTag = testTag
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label.uppercase(),
            fontFamily = retroBodyFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            letterSpacing = 0.7.sp,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Theme toggle button matching template (`DARK`/`LIGHT` + crescent moon SVG).
 */
@Composable
fun RetroThemeToggleButton(
    isDark: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    testTag: String = "theme_toggle_button"
) {
    val c = RetroTheme.colors
    val label = if (isDark) "LIGHT" else "DARK"
    RetroButton(
        onClick = onToggle,
        modifier = modifier,
        cornerRadius = 10.dp,
        edgeDepth = 3.dp,
        minHeight = if (compact) 40.dp else 44.dp,
        contentPaddingHorizontal = if (compact) 8.dp else 10.dp,
        testTag = testTag,
        contentDescription = "Toggle dark mode"
    ) {
        RetroMoonIcon(
            color = c.ink,
            size = if (compact) 13.dp else 14.dp
        )
        Spacer(modifier = Modifier.width(if (compact) 4.dp else 6.dp))
        Text(
            text = label,
            fontFamily = IbmPlexMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 10.sp else 12.sp,
            letterSpacing = 0.4.sp,
            color = c.ink,
            maxLines = 1
        )
    }
}

/**
 * Recessed darkroom slider matching the exact Exposure Retro UI hardware fader:
 * - Track height 8.dp, rounded 4.dp, inner dark shadow + bottom highlight
 * - Thumb 22x28.dp, radius 6.dp, 1.dp #b9b4aa border, gradient #fffefb -> #dcd9d2,
 *   centered 2.dp vertical #f5901e stripe
 * - Value badge bg #f6c56a, text #33200a, radius 5.dp, minWidth 48.dp
 */
@Composable
fun RetroSlider(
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
    val c = RetroTheme.colors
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
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label.uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 0.9.sp,
                color = if (isModified) c.ink else c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .background(
                        color = c.badgeBg,
                        shape = RoundedCornerShape(5.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = formattedValue,
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.badgeInk,
                    textAlign = TextAlign.Center,
                    maxLines = 1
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
                            val padPx = 11.dp.toPx()
                            val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                            val next = minV + frac * span
                            onValueChange(snapSliderZero(next, defaultValue, span))
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val padPx = 11.dp.toPx()
                            val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                            val next = minV + frac * span
                            val snapped = snapSliderZero(next, defaultValue, span)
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
                            val padPx = 11.dp.toPx()
                            val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                            val next = snapSliderZero(minV + frac * span, defaultValue, span)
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
                    .height(34.dp)
            ) {
                val trackH = 8.dp.toPx()
                val cy = size.height / 2f
                val thumbW = 22.dp.toPx()
                val thumbH = 28.dp.toPx()
                val pad = thumbW / 2f
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)

                // Track bottom highlight (carved bevel)
                drawRoundRect(
                    color = c.hi.copy(alpha = if (c.isDark) 0.14f else 0.85f),
                    topLeft = Offset(pad - 2.dp.toPx(), cy - trackH / 2f + 1.2.dp.toPx()),
                    size = Size(usableW + 4.dp.toPx(), trackH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )

                // Recessed track body
                if (trackColors != null && trackColors.size >= 2) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = trackColors,
                            startX = pad - 2.dp.toPx(),
                            endX = pad + usableW + 2.dp.toPx()
                        ),
                        topLeft = Offset(pad - 2.dp.toPx(), cy - trackH / 2f),
                        size = Size(usableW + 4.dp.toPx(), trackH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                } else {
                    drawRoundRect(
                        color = c.track,
                        topLeft = Offset(pad - 2.dp.toPx(), cy - trackH / 2f),
                        size = Size(usableW + 4.dp.toPx(), trackH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                    // Subtle orange active fill from default to current
                    val startFrac = minOf(normDefault, normValue)
                    val endFrac = maxOf(normDefault, normValue)
                    val fillStartX = pad + startFrac * usableW
                    val fillW = (endFrac - startFrac) * usableW
                    if (fillW > 1f) {
                        drawRoundRect(
                            color = c.accentLed.copy(alpha = 0.85f),
                            topLeft = Offset(fillStartX, cy - trackH / 2f),
                            size = Size(fillW, trackH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }

                // Inner dark groove shadow along top of track
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.40f),
                    topLeft = Offset(pad - 2.dp.toPx(), cy - trackH / 2f),
                    size = Size(usableW + 4.dp.toPx(), 2.5.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )

                // Zero / default tick mark
                val zeroX = pad + normDefault * usableW
                drawLine(
                    color = c.hi.copy(alpha = 0.7f),
                    start = Offset(zeroX, cy - trackH / 2f - 3.dp.toPx()),
                    end = Offset(zeroX, cy + trackH / 2f + 3.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )

                // Hardware notched thumb (22 x 28 dp)
                val thumbX = pad + normValue * usableW
                val thumbLeft = thumbX - thumbW / 2f
                val thumbTop = cy - thumbH / 2f
                val thumbRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                // Drop shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.30f),
                    topLeft = Offset(thumbLeft, thumbTop + 2.dp.toPx()),
                    size = Size(thumbW, thumbH),
                    cornerRadius = thumbRadius
                )
                // Brushed cream/silver gradient face
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(c.thumbTop, c.thumbBottom),
                        startY = thumbTop,
                        endY = thumbTop + thumbH
                    ),
                    topLeft = Offset(thumbLeft, thumbTop),
                    size = Size(thumbW, thumbH),
                    cornerRadius = thumbRadius
                )
                // Border
                drawRoundRect(
                    color = c.thumbBorder,
                    topLeft = Offset(thumbLeft, thumbTop),
                    size = Size(thumbW, thumbH),
                    cornerRadius = thumbRadius,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Centered 2.dp orange indicator stripe
                val stripeW = 2.dp.toPx()
                drawRoundRect(
                    color = c.accentLed,
                    topLeft = Offset(thumbX - stripeW / 2f, thumbTop + 5.dp.toPx()),
                    size = Size(stripeW, thumbH - 10.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }
        }
    }
}

private fun snapSliderZero(value: Float, defaultValue: Float, span: Float): Float {
    return if (abs(value - defaultValue) < span * 0.012f) defaultValue else value
}

/**
 * Recessed toggle switch row (e.g., Exposure Watermark, Lens Corrections).
 */
@Composable
fun RetroToggleRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
    testTag: String = ""
) {
    val c = RetroTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.inset)
            .border(1.dp, c.hi.copy(alpha = if (c.isDark) 0.08f else 0.7f), RoundedCornerShape(10.dp))
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onToggle, role = Role.Switch)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = title,
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        RetroSwitchPill(checked = checked)
    }
}

/**
 * Compact tactile hardware toggle indicator pill with #f5901e active LED fill.
 */
@Composable
fun RetroSwitchPill(
    checked: Boolean,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = tween(durationMillis = 120),
        label = "retroSwitchKnob"
    )
    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (checked) c.accentLed else c.track)
            .border(1.dp, if (checked) c.amberEdge else Color.Black.copy(alpha = 0.25f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(22.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(c.thumbTop, c.thumbBottom)))
                .border(0.8.dp, c.thumbBorder, CircleShape)
        )
    }
}

/**
 * Bottom hardware dock bar with 4 LED indicator buttons (Presets, Crop, Edit, Mask).
 */
@Composable
fun RetroDockItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "",
    icon: @Composable (Color) -> Unit
) {
    val c = RetroTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val contentColor = if (selected) c.ink else c.muted

    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .clip(shape)
            .background(if (selected) c.dockOn else Color.Transparent)
            .then(
                if (selected) {
                    Modifier.border(
                        width = 1.dp,
                        color = c.hi.copy(alpha = if (c.isDark) 0.14f else 0.75f),
                        shape = shape
                    )
                } else Modifier
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = c.accentLed.copy(alpha = 0.2f)),
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Hardware LED indicator bar (#f5901e active, #c4c0b8 inactive)
        Box(
            modifier = Modifier
                .width(22.dp)
                .height(3.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) c.accentLed else c.ledOff)
        )
        Spacer(modifier = Modifier.height(6.dp))
        icon(contentColor)
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label.uppercase(),
            fontFamily = retroBodyFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            letterSpacing = 0.7.sp,
            color = contentColor,
            maxLines = 1
        )
    }
}

/**
 * Status LED dot with soft halo ring (used next to "DARKROOM" and "● AI").
 */
@Composable
fun RetroStatusDot(
    color: Color? = null,
    haloColor: Color? = null,
    size: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    val dot = color ?: c.accentOrange
    val halo = haloColor ?: c.dotHalo
    Box(
        modifier = modifier
            .size(size + 6.dp)
            .background(halo, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .background(dot, CircleShape)
        )
    }
}

/**
 * Exact 6-blade geometric aperture emblem from the Exposure Retro UI Darkroom card.
 */
@Composable
fun RetroApertureIcon(
    modifier: Modifier = Modifier,
    strokeColor: Color? = null,
    innerFillColor: Color? = null
) {
    val c = RetroTheme.colors
    val sColor = strokeColor ?: c.darkroomLogo
    val iColor = innerFillColor ?: c.darkroomBottom
    Canvas(modifier = modifier) {
        val sx = size.width / 100f
        val sy = size.height / 100f
        val stroke = Stroke(width = 7f * min(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = 50f * sx
        val cy = 50f * sy

        // Outer ring
        drawCircle(color = sColor, radius = 44f * min(sx, sy), center = Offset(cx, cy), style = stroke)
        // Blades
        drawLine(sColor, Offset(50f * sx, 6f * sy), Offset(72f * sx, 44f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(sColor, Offset(88f * sx, 28f * sy), Offset(56f * sx, 60f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(sColor, Offset(88f * sx, 72f * sy), Offset(44f * sx, 72f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(sColor, Offset(50f * sx, 94f * sy), Offset(28f * sx, 56f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(sColor, Offset(12f * sx, 72f * sy), Offset(44f * sx, 40f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(sColor, Offset(12f * sx, 28f * sy), Offset(56f * sx, 28f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
        // Inner aperture hole
        drawCircle(color = iColor, radius = 16f * min(sx, sy), center = Offset(cx, cy))
        drawCircle(color = sColor, radius = 16f * min(sx, sy), center = Offset(cx, cy), style = stroke)
    }
}

// ==================== TEMPLATE SVG ICONS ====================

@Composable
fun RetroMoonIcon(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val p = Path().apply {
            moveTo(20f * sx, 14.5f * sy)
            cubicTo(19f * sx, 14.8f * sy, 18f * sx, 15f * sy, 17f * sx, 15f * sy)
            cubicTo(12.3f * sx, 15f * sy, 8.5f * sx, 11.2f * sy, 8.5f * sx, 6.5f * sy)
            cubicTo(8.5f * sx, 5.6f * sy, 8.8f * sx, 4.7f * sy, 9.5f * sx, 4f * sy)
            cubicTo(5.6f * sx, 4.5f * sy, 2.8f * sx, 7.9f * sy, 2.8f * sx, 12f * sy)
            cubicTo(2.8f * sx, 16.7f * sy, 6.6f * sx, 20.5f * sy, 11.3f * sx, 20.5f * sy)
            cubicTo(15.3f * sx, 20.5f * sy, 18.8f * sx, 18.1f * sy, 20f * sx, 14.5f * sy)
            close()
        }
        drawPath(
            path = p,
            color = color,
            style = Stroke(width = 2.2f * min(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun RetroFolderIcon(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val p = Path().apply {
            moveTo(3f * sx, 6f * sy)
            lineTo(9f * sx, 6f * sy)
            lineTo(11f * sx, 8f * sy)
            lineTo(21f * sx, 8f * sy)
            lineTo(21f * sx, 19f * sy)
            lineTo(3f * sx, 19f * sy)
            close()
        }
        drawPath(
            path = p,
            color = color,
            style = Stroke(width = 2f * min(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun RetroBackIcon(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val stroke = Stroke(width = 2.2f * min(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val chevron = Path().apply {
            moveTo(15f * sx, 6f * sy)
            lineTo(9f * sx, 12f * sy)
            lineTo(15f * sx, 18f * sy)
        }
        drawPath(chevron, color = color, style = stroke)
    }
}

@Composable
fun RetroUndoIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val stroke = Stroke(width = 2f * min(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val head = Path().apply {
            moveTo(9f * sx, 7f * sy)
            lineTo(4f * sx, 11f * sy)
            lineTo(9f * sx, 15f * sy)
        }
        drawPath(head, color = color, style = stroke)
        val curve = Path().apply {
            moveTo(4f * sx, 11f * sy)
            lineTo(14.5f * sx, 11f * sy)
            cubicTo(17.8f * sx, 11f * sy, 20f * sx, 13.2f * sy, 20f * sx, 16f * sy)
            cubicTo(20f * sx, 18f * sy, 18.8f * sx, 19f * sy, 17f * sx, 19.5f * sy)
        }
        drawPath(curve, color = color, style = stroke)
    }
}

@Composable
fun RetroCloseIcon(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val w = 2.2f * min(sx, sy)
        drawLine(color, Offset(6f * sx, 6f * sy), Offset(18f * sx, 18f * sy), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(color, Offset(18f * sx, 6f * sy), Offset(6f * sx, 18f * sy), strokeWidth = w, cap = StrokeCap.Round)
    }
}

@Composable
fun RetroComingSoonBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(c.inset)
            .border(1.dp, c.accentOrange.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(c.accentOrange, CircleShape)
        )
        Text(
            text = message,
            fontFamily = retroBodyFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = c.ink
        )
    }
}
