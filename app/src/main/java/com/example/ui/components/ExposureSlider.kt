package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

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
    RetroSlider(
        label = label,
        value = value,
        valueRange = valueRange,
        defaultValue = defaultValue,
        formattedValue = formattedValue,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
        trackColors = trackColors,
        testTag = testTag
    )
}
