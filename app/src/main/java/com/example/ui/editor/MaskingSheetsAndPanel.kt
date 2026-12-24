package com.example.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.EditMask
import com.example.domain.model.MaskCombineOp
import com.example.domain.model.MaskComponent
import com.example.domain.model.MaskToolType
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroButton
import com.example.ui.components.RetroChip
import com.example.ui.components.RetroCloseIcon
import com.example.ui.components.RetroSlider
import com.example.ui.i18n.str
import com.example.ui.theme.CoolCyan
import com.example.ui.theme.FrauncesFontFamily
import com.example.ui.theme.GreenTint
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.MagentaTint
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.WarmHighlight
import com.example.ui.theme.retroBodyFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateMaskSheet(
    combineOp: MaskCombineOp,
    isAddingToExisting: Boolean,
    onSelectTool: (MaskToolType, String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = RetroTheme.colors
    val title = when {
        !isAddingToExisting -> "New Mask"
        combineOp == MaskCombineOp.SUBTRACT -> str(R.string.mask_subtract_title)
        combineOp == MaskCombineOp.INTERSECT -> str(R.string.mask_intersect_title)
        else -> str(R.string.mask_add_title)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.panel,
        contentColor = c.ink,
        scrimColor = c.sheetBackdrop,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Fraunces 900 title + Close X
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontFamily = FrauncesFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 22.sp,
                    color = c.ink
                )
                RetroButton(
                    onClick = onDismiss,
                    minHeight = 40.dp,
                    cornerRadius = 10.dp,
                    contentPaddingHorizontal = 10.dp,
                    contentDescription = str(R.string.close)
                ) {
                    RetroCloseIcon(color = c.ink, size = 16.dp)
                }
            }

            // 2x2 golden AI mask buttons (● AI + People, Subject, Sky, Background)
            val sPeople = "People"
            val sSubject = "Subject"
            val sSky = "Sky"
            val sBackground = "Background"

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                AiMaskGridButton(
                    label = sPeople,
                    tag = "mask_opt_people",
                    onClick = { onSelectTool(MaskToolType.PEOPLE, sPeople) },
                    modifier = Modifier.weight(1f)
                )
                AiMaskGridButton(
                    label = sSubject,
                    tag = "mask_opt_subject",
                    onClick = { onSelectTool(MaskToolType.SELECT_SUBJECT, sSubject) },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                AiMaskGridButton(
                    label = sSky,
                    tag = "mask_opt_sky",
                    onClick = { onSelectTool(MaskToolType.SELECT_SKY, sSky) },
                    modifier = Modifier.weight(1f)
                )
                AiMaskGridButton(
                    label = sBackground,
                    tag = "mask_opt_background",
                    onClick = { onSelectTool(MaskToolType.SELECT_BACKGROUND, sBackground) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "MANUAL & RANGE",
                fontFamily = IbmPlexMonoFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
                color = c.muted
            )

            val manualItems = listOf(
                Triple(Icons.Outlined.Brush, str(R.string.mask_brush), MaskToolType.BRUSH to "mask_opt_brush"),
                Triple(Icons.Outlined.Gradient, str(R.string.mask_linear_gradient), MaskToolType.LINEAR_GRADIENT to "mask_opt_linear"),
                Triple(Icons.Outlined.RadioButtonChecked, str(R.string.mask_radial_gradient), MaskToolType.RADIAL_GRADIENT to "mask_opt_radial"),
                Triple(Icons.Outlined.Colorize, str(R.string.mask_color_range), MaskToolType.COLOR_RANGE to "mask_opt_color_range"),
                Triple(Icons.Outlined.WbSunny, str(R.string.mask_luminance_range), MaskToolType.LUMINANCE_RANGE to "mask_opt_luma_range")
            )
            manualItems.forEach { (icon, label, pair) ->
                val (type, tag) = pair
                ManualMaskRowButton(
                    icon = icon,
                    label = label,
                    tag = tag,
                    onClick = { onSelectTool(type, label) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AiMaskGridButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    RetroButton(
        onClick = onClick,
        modifier = modifier,
        cornerRadius = 11.dp,
        edgeDepth = 3.dp,
        minHeight = 62.dp,
        topColor = c.goldTop,
        bottomColor = c.goldBottom,
        edgeColor = c.goldEdge,
        contentPaddingHorizontal = 12.dp,
        testTag = tag
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(c.accentOrange, CircleShape)
                )
                Text(
                    text = "AI",
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 9.sp,
                    letterSpacing = 1.sp,
                    color = c.goldInk.copy(alpha = 0.85f)
                )
            }
            Text(
                text = label,
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = c.goldInk
            )
        }
    }
}

@Composable
private fun ManualMaskRowButton(
    icon: ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    val c = RetroTheme.colors
    RetroButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 10.dp,
        edgeDepth = 2.5.dp,
        minHeight = 48.dp,
        contentPaddingHorizontal = 14.dp,
        testTag = tag
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c.accentOrange,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = c.ink
            )
        }
    }
}

@Composable
fun MaskingToolPanel(
    uiState: EditorUiState,
    viewModel: EditorViewModel
) {
    val c = RetroTheme.colors
    val masks = uiState.editParams.masks
    val selectedMask = uiState.selectedMask

    if (masks.isEmpty() || selectedMask == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Layers,
                contentDescription = null,
                tint = c.accentOrange,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = str(R.string.mask_empty_title),
                fontFamily = FrauncesFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 18.sp,
                color = c.ink
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = str(R.string.mask_empty_body),
                fontFamily = retroBodyFontFamily(),
                fontSize = 11.sp,
                color = c.muted,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            RetroAmberButton(
                onClick = viewModel::openCreateNewMaskSheet,
                minHeight = 44.dp,
                testTag = "mask_empty_create_button"
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = c.amberInk, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "NEW MASK",
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    letterSpacing = 0.8.sp,
                    color = c.amberInk
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Mask layer selector row + add button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            masks.forEach { mask ->
                RetroChip(
                    label = mask.name,
                    selected = mask.id == selectedMask.id,
                    minHeight = 38.dp,
                    fontSize = 10.sp,
                    onClick = { viewModel.selectMask(mask.id) }
                )
            }
            if (masks.size < 6) {
                RetroAmberButton(
                    onClick = viewModel::openCreateNewMaskSheet,
                    minHeight = 38.dp,
                    contentPaddingHorizontal = 10.dp,
                    testTag = "mask_add_new_layer"
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = str(R.string.mask_create_title),
                        tint = c.amberInk,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Actions row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RetroChip(
                label = str(R.string.mask_overlay_toggle),
                selected = uiState.showMaskOverlay,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = viewModel::toggleMaskOverlay
            )
            RetroChip(
                label = str(R.string.mask_invert),
                selected = selectedMask.inverted,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = viewModel::toggleSelectedMaskInvert
            )
            RetroChip(
                label = "+ ${str(R.string.mask_add_btn)}",
                selected = false,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = { viewModel.openAddSubtractMaskSheet(MaskCombineOp.ADD) }
            )
            RetroChip(
                label = "− ${str(R.string.mask_subtract_btn)}",
                selected = false,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = { viewModel.openAddSubtractMaskSheet(MaskCombineOp.SUBTRACT) }
            )
            IconButton(onClick = viewModel::toggleSelectedMaskVisibility) {
                Icon(
                    imageVector = if (selectedMask.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = null,
                    tint = if (selectedMask.visible) c.ink else c.muted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = viewModel::deleteSelectedMask) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = str(R.string.mask_delete),
                    tint = c.danger,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Adjust vs Refine Tool tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RetroChip(
                label = str(R.string.mask_tab_adjust),
                selected = uiState.maskPanelMode == MaskPanelMode.ADJUST,
                minHeight = 38.dp,
                fontSize = 11.sp,
                onClick = { viewModel.setMaskPanelMode(MaskPanelMode.ADJUST) },
                modifier = Modifier.weight(1f)
            )
            RetroChip(
                label = str(R.string.mask_tab_refine),
                selected = uiState.maskPanelMode == MaskPanelMode.TOOL,
                minHeight = 38.dp,
                fontSize = 11.sp,
                onClick = { viewModel.setMaskPanelMode(MaskPanelMode.TOOL) },
                modifier = Modifier.weight(1f)
            )
        }

        if (uiState.maskPanelMode == MaskPanelMode.ADJUST) {
            MaskAdjustmentsSection(mask = selectedMask, viewModel = viewModel)
        } else {
            MaskToolRefinementSection(
                mask = selectedMask,
                selectedComp = uiState.selectedComponent,
                uiState = uiState,
                viewModel = viewModel
            )
        }
    }
}

@Composable
private fun MaskAdjustmentsSection(
    mask: EditMask,
    viewModel: EditorViewModel
) {
    val adj = mask.adjustments
    RetroSlider(
        label = str(R.string.param_exposure),
        value = adj.exposure,
        valueRange = -5f..5f,
        formattedValue = fmtFloat(adj.exposure),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(exposure = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_contrast),
        value = adj.contrast,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.contrast),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(contrast = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_highlights),
        value = adj.highlights,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.highlights),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(highlights = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_shadows),
        value = adj.shadows,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.shadows),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(shadows = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_whites),
        value = adj.whites,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.whites),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(whites = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_blacks),
        value = adj.blacks,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.blacks),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(blacks = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_temp),
        value = adj.temperature,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.temperature),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(temperature = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished,
        trackColors = listOf(CoolCyan, Color(0xFF9CA3AF), WarmHighlight)
    )
    RetroSlider(
        label = str(R.string.param_tint),
        value = adj.tint,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.tint),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(tint = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished,
        trackColors = listOf(GreenTint, Color(0xFF9CA3AF), MagentaTint)
    )
    RetroSlider(
        label = str(R.string.param_vibrance),
        value = adj.vibrance,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.vibrance),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(vibrance = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    RetroSlider(
        label = str(R.string.param_saturation),
        value = adj.saturation,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.saturation),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(saturation = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
}

@Composable
private fun MaskToolRefinementSection(
    mask: EditMask,
    selectedComp: MaskComponent?,
    uiState: EditorUiState,
    viewModel: EditorViewModel
) {
    val c = RetroTheme.colors
    if (mask.components.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            mask.components.forEach { comp ->
                val isSel = comp.id == selectedComp?.id
                val prefix = when (comp.operation) {
                    MaskCombineOp.ADD -> "+"
                    MaskCombineOp.SUBTRACT -> "−"
                    MaskCombineOp.INTERSECT -> "∩"
                }
                RetroButton(
                    onClick = { viewModel.selectMaskComponent(comp.id) },
                    minHeight = 36.dp,
                    topColor = if (isSel) c.goldTop else null,
                    bottomColor = if (isSel) c.goldBottom else null,
                    edgeColor = if (isSel) c.goldEdge else null,
                    contentPaddingHorizontal = 10.dp
                ) {
                    Text(
                        text = "$prefix ${componentShortName(comp.type)}",
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        color = if (isSel) c.goldInk else c.ink
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(18.dp)
                            .clickable { viewModel.deleteComponent(comp.id) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Remove,
                            contentDescription = str(R.string.remove),
                            tint = c.danger,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }

    val comp = selectedComp ?: return
    when (comp.type) {
        MaskToolType.BRUSH -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RetroChip(
                    label = str(R.string.mask_brush_paint),
                    selected = !uiState.brushIsEraser,
                    minHeight = 36.dp,
                    onClick = { viewModel.setBrushParams(isEraser = false) }
                )
                RetroChip(
                    label = str(R.string.mask_brush_erase),
                    selected = uiState.brushIsEraser,
                    minHeight = 36.dp,
                    onClick = { viewModel.setBrushParams(isEraser = true) }
                )
            }
            RetroSlider(
                label = str(R.string.mask_brush_size),
                value = uiState.brushSize * 100f,
                valueRange = 2f..22f,
                defaultValue = 7f,
                formattedValue = "${(uiState.brushSize * 100f).roundToInt()}",
                onValueChange = { viewModel.setBrushParams(size = it / 100f) },
                onValueChangeFinished = {}
            )
            RetroSlider(
                label = str(R.string.mask_brush_feather),
                value = uiState.brushFeather * 100f,
                valueRange = 5f..100f,
                defaultValue = 55f,
                formattedValue = "${(uiState.brushFeather * 100f).roundToInt()}%",
                onValueChange = { viewModel.setBrushParams(feather = it / 100f) },
                onValueChangeFinished = {}
            )
            RetroSlider(
                label = str(R.string.mask_brush_flow),
                value = uiState.brushFlow * 100f,
                valueRange = 10f..100f,
                defaultValue = 100f,
                formattedValue = "${(uiState.brushFlow * 100f).roundToInt()}%",
                onValueChange = { viewModel.setBrushParams(flow = it / 100f) },
                onValueChangeFinished = {}
            )
        }

        MaskToolType.RADIAL_GRADIENT -> {
            RetroSlider(
                label = str(R.string.mask_radial_feather),
                value = comp.radialFeather * 100f,
                valueRange = 5f..100f,
                defaultValue = 50f,
                formattedValue = "${(comp.radialFeather * 100f).roundToInt()}%",
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(radialFeather = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
        }

        MaskToolType.COLOR_RANGE -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(
                            if (comp.colorSampled) Color(comp.colorSampleR, comp.colorSampleG, comp.colorSampleB)
                            else c.inset
                        )
                        .border(1.dp, c.ink, CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = str(R.string.mask_color_pick_hint),
                    fontFamily = retroBodyFontFamily(),
                    fontSize = 11.sp,
                    color = c.muted
                )
            }
            RetroSlider(
                label = str(R.string.mask_color_tolerance),
                value = comp.colorTolerance * 100f,
                valueRange = 5f..90f,
                defaultValue = 26f,
                formattedValue = "${(comp.colorTolerance * 100f).roundToInt()}%",
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(colorTolerance = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
        }

        MaskToolType.LUMINANCE_RANGE -> {
            RetroSlider(
                label = str(R.string.mask_luma_min),
                value = comp.lumaMin * 100f,
                valueRange = 0f..95f,
                defaultValue = 15f,
                formattedValue = "${(comp.lumaMin * 100f).roundToInt()}%",
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(lumaMin = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
            RetroSlider(
                label = str(R.string.mask_luma_max),
                value = comp.lumaMax * 100f,
                valueRange = 5f..100f,
                defaultValue = 85f,
                formattedValue = "${(comp.lumaMax * 100f).roundToInt()}%",
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(lumaMax = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
            RetroSlider(
                label = str(R.string.mask_luma_falloff),
                value = comp.lumaFalloff * 100f,
                valueRange = 2f..45f,
                defaultValue = 15f,
                formattedValue = "${(comp.lumaFalloff * 100f).roundToInt()}%",
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(lumaFalloff = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
        }

        MaskToolType.PEOPLE,
        MaskToolType.SELECT_SUBJECT,
        MaskToolType.SELECT_SKY,
        MaskToolType.SELECT_BACKGROUND -> {
            RetroSlider(
                label = str(R.string.mask_ai_edge_refine),
                value = comp.aiRefineFeather * 100f,
                valueRange = -100f..100f,
                defaultValue = 0f,
                formattedValue = fmtInt(comp.aiRefineFeather * 100f),
                onValueChange = { v ->
                    viewModel.updateSelectedComponentLive { it.copy(aiRefineFeather = v / 100f) }
                },
                onValueChangeFinished = viewModel::onSliderChangeFinished
            )
        }

        MaskToolType.LINEAR_GRADIENT -> {
            Text(
                text = "Drag handles on the photo to adjust angle and falloff.",
                fontFamily = retroBodyFontFamily(),
                fontSize = 11.sp,
                color = c.muted,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun componentShortName(type: MaskToolType): String = when (type) {
    MaskToolType.PEOPLE -> "People"
    MaskToolType.SELECT_SUBJECT -> "Subject"
    MaskToolType.SELECT_SKY -> "Sky"
    MaskToolType.SELECT_BACKGROUND -> "Background"
    MaskToolType.BRUSH -> str(R.string.mask_brush)
    MaskToolType.LINEAR_GRADIENT -> str(R.string.mask_linear_gradient)
    MaskToolType.RADIAL_GRADIENT -> str(R.string.mask_radial_gradient)
    MaskToolType.COLOR_RANGE -> str(R.string.mask_color_range)
    MaskToolType.LUMINANCE_RANGE -> str(R.string.mask_luminance_range)
}

private fun fmtFloat(value: Float): String {
    val rounded = String.format("%.2f", value)
    return if (value > 0.005f) "+$rounded" else rounded
}

private fun fmtInt(value: Float): String {
    val intVal = value.roundToInt()
    return if (intVal > 0) "+$intVal" else intVal.toString()
}
