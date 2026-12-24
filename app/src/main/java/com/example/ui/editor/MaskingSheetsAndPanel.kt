package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FilterHdr
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.InvertColors
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.EditMask
import com.example.domain.model.MaskCombineOp
import com.example.domain.model.MaskComponent
import com.example.domain.model.MaskToolType
import com.example.ui.components.ExposureSlider
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.CoolCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GreenTint
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MagentaTint
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.PanelSurfaceVariant
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmHighlight
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateMaskSheet(
    combineOp: MaskCombineOp,
    isAddingToExisting: Boolean,
    onSelectTool: (MaskToolType, String) -> Unit,
    onDismiss: () -> Unit
) {
    val title = when {
        !isAddingToExisting -> str(R.string.mask_create_title)
        combineOp == MaskCombineOp.SUBTRACT -> str(R.string.mask_subtract_title)
        combineOp == MaskCombineOp.INTERSECT -> str(R.string.mask_intersect_title)
        else -> str(R.string.mask_add_title)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StudioSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )

            // AI Selection Group
            val sPeople = str(R.string.mask_people)
            MaskOptionTile(
                icon = Icons.Outlined.PersonSearch,
                title = sPeople,
                subtitle = str(R.string.mask_people_sub),
                accentDot = true,
                tag = "mask_opt_people",
                onClick = { onSelectTool(MaskToolType.PEOPLE, sPeople) }
            )
            val sSubject = str(R.string.mask_select_subject)
            MaskOptionTile(
                icon = Icons.Outlined.AutoFixHigh,
                title = sSubject,
                accentDot = true,
                tag = "mask_opt_subject",
                onClick = { onSelectTool(MaskToolType.SELECT_SUBJECT, sSubject) }
            )
            val sSky = str(R.string.mask_select_sky)
            MaskOptionTile(
                icon = Icons.Outlined.FilterHdr,
                title = sSky,
                accentDot = true,
                tag = "mask_opt_sky",
                onClick = { onSelectTool(MaskToolType.SELECT_SKY, sSky) }
            )
            val sBackground = str(R.string.mask_select_background)
            MaskOptionTile(
                icon = Icons.Outlined.FlipToBack,
                title = sBackground,
                accentDot = true,
                tag = "mask_opt_background",
                onClick = { onSelectTool(MaskToolType.SELECT_BACKGROUND, sBackground) }
            )

            HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 2.dp))

            // Manual & Gradient Group
            val sBrush = str(R.string.mask_brush)
            MaskOptionTile(
                icon = Icons.Outlined.Brush,
                title = sBrush,
                tag = "mask_opt_brush",
                onClick = { onSelectTool(MaskToolType.BRUSH, sBrush) }
            )
            val sLinear = str(R.string.mask_linear_gradient)
            MaskOptionTile(
                icon = Icons.Outlined.Gradient,
                title = sLinear,
                tag = "mask_opt_linear",
                onClick = { onSelectTool(MaskToolType.LINEAR_GRADIENT, sLinear) }
            )
            val sRadial = str(R.string.mask_radial_gradient)
            MaskOptionTile(
                icon = Icons.Outlined.RadioButtonChecked,
                title = sRadial,
                tag = "mask_opt_radial",
                onClick = { onSelectTool(MaskToolType.RADIAL_GRADIENT, sRadial) }
            )

            HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 2.dp))

            // Range Selection Group
            val sColorRange = str(R.string.mask_color_range)
            MaskOptionTile(
                icon = Icons.Outlined.Colorize,
                title = sColorRange,
                tag = "mask_opt_color_range",
                onClick = { onSelectTool(MaskToolType.COLOR_RANGE, sColorRange) }
            )
            val sLumaRange = str(R.string.mask_luminance_range)
            MaskOptionTile(
                icon = Icons.Outlined.WbSunny,
                title = sLumaRange,
                tag = "mask_opt_luma_range",
                onClick = { onSelectTool(MaskToolType.LUMINANCE_RANGE, sLumaRange) }
            )

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun MaskOptionTile(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    accentDot: Boolean = false,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = PanelElevated,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(if (subtitle != null) 58.dp else 52.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (accentDot) ApertureGold else TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = TextPrimary
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
            if (accentDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ApertureGold)
                )
            }
        }
    }
}

@Composable
fun MaskingToolPanel(
    uiState: EditorUiState,
    viewModel: EditorViewModel
) {
    val masks = uiState.editParams.masks
    val selectedMask = uiState.selectedMask

    if (masks.isEmpty() || selectedMask == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Layers,
                contentDescription = null,
                tint = ApertureGold,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = str(R.string.mask_empty_title),
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = str(R.string.mask_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                onClick = viewModel::openCreateNewMaskSheet,
                shape = RoundedCornerShape(12.dp),
                color = ApertureGold,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("mask_empty_create_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = ObsidianBg)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.mask_create_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = ObsidianBg
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        // 1. Mask Layer Chips + Create (+) button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            masks.forEach { mask ->
                val isSelected = mask.id == selectedMask.id
                Surface(
                    onClick = { viewModel.selectMask(mask.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) ApertureGold else PanelElevated,
                    border = BorderStroke(1.dp, if (isSelected) ApertureGold else HairlineBorder),
                    modifier = Modifier.height(40.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = mask.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) ObsidianBg else TextPrimary
                        )
                    }
                }
            }

            if (masks.size < 6) {
                Surface(
                    onClick = viewModel::openCreateNewMaskSheet,
                    shape = CircleShape,
                    color = PanelSurfaceVariant,
                    border = BorderStroke(1.dp, ApertureGold),
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("mask_add_new_layer")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = str(R.string.mask_create_title),
                            tint = ApertureGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 2. Mask Actions Row: Overlay, Invert, Add, Subtract, Visibility, Delete
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionChip(
                label = str(R.string.mask_overlay_toggle),
                active = uiState.showMaskOverlay,
                onClick = viewModel::toggleMaskOverlay
            )
            ActionChip(
                label = str(R.string.mask_invert),
                active = selectedMask.inverted,
                onClick = viewModel::toggleSelectedMaskInvert
            )
            ActionChip(
                label = "+ ${str(R.string.mask_add_btn)}",
                active = false,
                onClick = { viewModel.openAddSubtractMaskSheet(MaskCombineOp.ADD) }
            )
            ActionChip(
                label = "− ${str(R.string.mask_subtract_btn)}",
                active = false,
                onClick = { viewModel.openAddSubtractMaskSheet(MaskCombineOp.SUBTRACT) }
            )
            IconButton(onClick = viewModel::toggleSelectedMaskVisibility) {
                Icon(
                    imageVector = if (selectedMask.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = null,
                    tint = if (selectedMask.visible) TextPrimary else TextMuted
                )
            }
            IconButton(onClick = viewModel::deleteSelectedMask) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = str(R.string.mask_delete),
                    tint = ErrorRed
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 3. Sub-mode selector: Adjust (Light/Color) vs Mask Tool (Brush/Range/Refinement)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModePill(
                label = str(R.string.mask_tab_adjust),
                selected = uiState.maskPanelMode == MaskPanelMode.ADJUST,
                onClick = { viewModel.setMaskPanelMode(MaskPanelMode.ADJUST) },
                modifier = Modifier.weight(1f)
            )
            ModePill(
                label = str(R.string.mask_tab_refine),
                selected = uiState.maskPanelMode == MaskPanelMode.TOOL,
                onClick = { viewModel.setMaskPanelMode(MaskPanelMode.TOOL) },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.maskPanelMode == MaskPanelMode.ADJUST) {
            MaskAdjustmentsSection(
                mask = selectedMask,
                viewModel = viewModel
            )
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
    ExposureSlider(
        label = str(R.string.param_exposure),
        value = adj.exposure,
        valueRange = -5f..5f,
        formattedValue = fmtFloat(adj.exposure),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(exposure = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_contrast),
        value = adj.contrast,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.contrast),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(contrast = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_highlights),
        value = adj.highlights,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.highlights),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(highlights = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_shadows),
        value = adj.shadows,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.shadows),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(shadows = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_whites),
        value = adj.whites,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.whites),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(whites = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_blacks),
        value = adj.blacks,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.blacks),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(blacks = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
        label = str(R.string.param_temp),
        value = adj.temperature,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.temperature),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(temperature = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished,
        trackColors = listOf(CoolCyan, Color(0xFF9CA3AF), WarmHighlight)
    )
    ExposureSlider(
        label = str(R.string.param_tint),
        value = adj.tint,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.tint),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(tint = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished,
        trackColors = listOf(GreenTint, Color(0xFF9CA3AF), MagentaTint)
    )
    ExposureSlider(
        label = str(R.string.param_vibrance),
        value = adj.vibrance,
        valueRange = -100f..100f,
        formattedValue = fmtInt(adj.vibrance),
        onValueChange = { v -> viewModel.onMaskAdjustmentLive { it.copy(vibrance = v) } },
        onValueChangeFinished = viewModel::onSliderChangeFinished
    )
    ExposureSlider(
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
    // Component selector pills (useful when Add/Subtract components exist)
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
                Surface(
                    onClick = { viewModel.selectMaskComponent(comp.id) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSel) PanelSurfaceVariant else PanelElevated,
                    border = BorderStroke(1.dp, if (isSel) ApertureGold else HairlineBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$prefix ${componentShortName(comp.type)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSel) ApertureGold else TextPrimary
                        )
                        if (mask.components.size > 1) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Outlined.Remove,
                                contentDescription = str(R.string.remove),
                                tint = ErrorRed,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { viewModel.deleteComponent(comp.id) }
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    val comp = selectedComp ?: return
    when (comp.type) {
        MaskToolType.BRUSH -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionChip(
                    label = str(R.string.mask_brush_paint),
                    active = !uiState.brushIsEraser,
                    onClick = { viewModel.setBrushParams(isEraser = false) }
                )
                ActionChip(
                    label = str(R.string.mask_brush_erase),
                    active = uiState.brushIsEraser,
                    onClick = { viewModel.setBrushParams(isEraser = true) }
                )
            }
            ExposureSlider(
                label = str(R.string.mask_brush_size),
                value = uiState.brushSize * 100f,
                valueRange = 2f..22f,
                defaultValue = 7f,
                formattedValue = "${(uiState.brushSize * 100f).roundToInt()}",
                onValueChange = { viewModel.setBrushParams(size = it / 100f) },
                onValueChangeFinished = {}
            )
            ExposureSlider(
                label = str(R.string.mask_brush_feather),
                value = uiState.brushFeather * 100f,
                valueRange = 5f..100f,
                defaultValue = 55f,
                formattedValue = "${(uiState.brushFeather * 100f).roundToInt()}%",
                onValueChange = { viewModel.setBrushParams(feather = it / 100f) },
                onValueChangeFinished = {}
            )
            ExposureSlider(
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
            ExposureSlider(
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
                            else PanelSurfaceVariant
                        )
                        .border(1.dp, TextPrimary, CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = str(R.string.mask_color_pick_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            ExposureSlider(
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
            ExposureSlider(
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
            ExposureSlider(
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
            ExposureSlider(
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
            ExposureSlider(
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
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ActionChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) ApertureGold.copy(alpha = 0.2f) else PanelElevated,
        border = BorderStroke(1.dp, if (active) ApertureGold else HairlineBorder),
        modifier = Modifier.height(48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) ApertureGold else TextPrimary
            )
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) PanelSurfaceVariant else PanelElevated,
        border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) ApertureGold else TextSecondary
            )
        }
    }
}

@Composable
private fun componentShortName(type: MaskToolType): String = when (type) {
    MaskToolType.PEOPLE -> str(R.string.mask_people)
    MaskToolType.SELECT_SUBJECT -> str(R.string.mask_select_subject)
    MaskToolType.SELECT_SKY -> str(R.string.mask_select_sky)
    MaskToolType.SELECT_BACKGROUND -> str(R.string.mask_select_background)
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
