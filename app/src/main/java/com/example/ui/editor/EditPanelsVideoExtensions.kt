package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.BlurDebugView
import com.example.domain.model.BlurParams
import com.example.domain.model.BlurRefineBrushMode
import com.example.domain.model.BokehShape
import com.example.domain.model.DetailParams
import com.example.domain.model.EditParams
import com.example.domain.model.EffectsParams
import com.example.domain.model.GeometryParams
import com.example.domain.model.OpticsParams
import com.example.domain.model.ProfileId
import com.example.domain.model.ProfileParams
import com.example.domain.model.ProfilePresets
import com.example.ui.components.ExposureSlider
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun BlurPanel(
    blur: BlurParams,
    debugView: BlurDebugView,
    zoomRightEdge: Boolean,
    refineActive: Boolean,
    refineMode: BlurRefineBrushMode,
    refineSize: Float,
    refineFeather: Float,
    hasRefineStrokes: Boolean,
    isGeneratingMatte: Boolean,
    blurStatusNotice: BlurStatusNotice?,
    onAmountChange: (Float) -> Unit,
    onShapeSelected: (BokehShape) -> Unit,
    onDebugViewSelected: (BlurDebugView) -> Unit,
    onToggleZoomRightEdge: () -> Unit,
    onToggleRefineEdge: () -> Unit,
    onRefineModeSelected: (BlurRefineBrushMode) -> Unit,
    onRefineSizeChange: (Float) -> Unit,
    onRefineFeatherChange: (Float) -> Unit,
    onClearRefineStrokes: () -> Unit,
    onToggleFocusSubject: () -> Unit,
    onToggleOnlineAi: (Boolean) -> Unit,
    onOpenWorkerSetup: () -> Unit,
    onRefreshMatte: () -> Unit,
    onResetBlur: () -> Unit,
    onSliderFinished: () -> Unit
) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = str(R.string.blur_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                if (isGeneratingMatte) {
                    Spacer(modifier = Modifier.width(8.dp))
                    CircularProgressIndicator(
                        color = ApertureGold,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenWorkerSetup,
                    modifier = Modifier.testTag("blur_worker_setup_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = str(R.string.blur_worker_setup),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onRefreshMatte,
                    enabled = !isGeneratingMatte,
                    modifier = Modifier.testTag("blur_refresh_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = str(R.string.blur_refresh_matte),
                        tint = ApertureGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (blur.isModified) {
                    TextButton(onClick = onResetBlur) {
                        Text(str(R.string.reset_action), color = ApertureGold)
                    }
                }
            }
        }

        // Status / Fallback banner (Online Cloudflare vs On-Device fallback reason)
        if (blurStatusNotice != null) {
            val (statusText, isWarning) = when (blurStatusNotice) {
                BlurStatusNotice.ONLINE_CLOUDFLARE_WITH_DEPTH -> str(R.string.blur_status_online_depth) to false
                BlurStatusNotice.ON_DEVICE_WITH_DEPTH -> str(R.string.blur_status_ondevice_depth) to false
                BlurStatusNotice.FALLBACK_OFFLINE -> str(R.string.blur_status_offline) to true
                BlurStatusNotice.FALLBACK_LIMIT_9422 -> str(R.string.blur_status_limit_9422) to true
                BlurStatusNotice.FALLBACK_NOT_CONFIGURED -> str(R.string.blur_status_not_configured) to true
                BlurStatusNotice.FALLBACK_CONSENT_DECLINED -> str(R.string.blur_status_consent_declined) to true
                BlurStatusNotice.FALLBACK_ONLINE_ERROR -> str(R.string.blur_status_online_error) to true
                BlurStatusNotice.DEPTH_OFFLINE_UNAVAILABLE -> str(R.string.blur_status_depth_offline) to true
            }
            val accent = if (isWarning) Color(0xFFF59E0B) else Color(0xFF34D399)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (blur.matteSource == "cloudflare") Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        ExposureSlider(
            label = str(R.string.blur_amount),
            value = blur.amount,
            valueRange = 0f..100f,
            formattedValue = blur.amount.roundToInt().toString(),
            onValueChange = onAmountChange,
            onValueChangeFinished = onSliderFinished,
            testTag = "slider_blur_amount"
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Bokeh Shapes row (Circle, Bubble, 5-blade, Ring, Oval, Cat eye)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                BokehShape.CIRCLE to str(R.string.blur_bokeh_circle),
                BokehShape.BUBBLE to str(R.string.blur_bokeh_bubble),
                BokehShape.FIVE_BLADE to str(R.string.blur_bokeh_5blade),
                BokehShape.RING to str(R.string.blur_bokeh_ring),
                BokehShape.OVAL to str(R.string.blur_bokeh_oval),
                BokehShape.CAT_EYE to str(R.string.blur_bokeh_cateye)
            ).forEach { (shape, label) ->
                val selected = blur.bokehShape == shape
                Surface(
                    onClick = { onShapeSelected(shape) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) ApertureGold.copy(alpha = 0.16f) else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.width(72.dp).height(62.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(4.dp)
                    ) {
                        BokehShapePreviewIcon(shape = shape, tint = if (selected) ApertureGold else TextPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) ApertureGold else TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Focus target toggle (Subject Focus vs Background Focus)
        Surface(
            onClick = onToggleFocusSubject,
            shape = RoundedCornerShape(12.dp),
            color = PanelElevated,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusStrong,
                        contentDescription = null,
                        tint = ApertureGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = str(R.string.blur_focus),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
                Text(
                    text = if (blur.focusSubject) str(R.string.blur_focus_subject) else str(R.string.blur_focus_bg),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = ApertureGold
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Online Cloudflare AI Matte toggle
        Surface(
            onClick = { onToggleOnlineAi(!blur.useOnlineAi) },
            shape = RoundedCornerShape(12.dp),
            color = PanelElevated,
            border = BorderStroke(1.dp, if (blur.useOnlineAi) ApertureGold.copy(alpha = 0.55f) else HairlineBorder),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("blur_online_ai_toggle")
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDone,
                        contentDescription = null,
                        tint = if (blur.useOnlineAi) ApertureGold else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = str(R.string.blur_online_ai_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
                Switch(
                    checked = blur.useOnlineAi,
                    onCheckedChange = onToggleOnlineAi,
                    colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ApertureGold)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Debug layer inspection selector (Final / Alpha Matte / Depth Map / Inpainted BG / Blurred Layer) + Zoom Right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.blur_debug_view_label),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Surface(
                onClick = onToggleZoomRightEdge,
                shape = RoundedCornerShape(10.dp),
                color = if (zoomRightEdge) ApertureGold.copy(alpha = 0.18f) else PanelElevated,
                border = BorderStroke(1.dp, if (zoomRightEdge) ApertureGold else HairlineBorder),
                modifier = Modifier.height(48.dp).testTag("blur_zoom_right_btn")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomIn,
                        contentDescription = null,
                        tint = if (zoomRightEdge) ApertureGold else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.blur_zoom_right),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (zoomRightEdge) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (zoomRightEdge) ApertureGold else TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                Triple(BlurDebugView.FINAL, str(R.string.blur_debug_final), "blur_debug_final"),
                Triple(BlurDebugView.ALPHA_MATTE, str(R.string.blur_debug_matte), "blur_debug_matte"),
                Triple(BlurDebugView.DEPTH_MAP, str(R.string.blur_debug_depth), "blur_debug_depth"),
                Triple(BlurDebugView.INPAINTED_BG, str(R.string.blur_debug_inpaint), "blur_debug_inpaint"),
                Triple(BlurDebugView.BLURRED_LAYER, str(R.string.blur_debug_layer), "blur_debug_layer")
            ).forEach { (mode, label, tag) ->
                val selected = debugView == mode
                Surface(
                    onClick = { onDebugViewSelected(mode) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ApertureGold.copy(alpha = 0.16f) else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.height(48.dp).testTag(tag)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (selected) ApertureGold else TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Manual Refine Edge brush toggle + Add / Erase / Feather controls
        Surface(
            onClick = onToggleRefineEdge,
            shape = RoundedCornerShape(12.dp),
            color = if (refineActive) ApertureGold.copy(alpha = 0.16f) else PanelElevated,
            border = BorderStroke(1.dp, if (refineActive) ApertureGold else HairlineBorder),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("blur_refine_edge_toggle")
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Brush,
                        contentDescription = null,
                        tint = if (refineActive) ApertureGold else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = str(R.string.blur_refine_edge),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (refineActive) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (refineActive) ApertureGold else TextPrimary
                    )
                }
                if (hasRefineStrokes) {
                    Text(
                        text = "${blur.refineStrokes.size}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ApertureGold
                    )
                }
            }
        }

        if (refineActive) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    Triple(BlurRefineBrushMode.ADD, str(R.string.blur_refine_add), "blur_refine_add"),
                    Triple(BlurRefineBrushMode.ERASE, str(R.string.blur_refine_erase), "blur_refine_erase"),
                    Triple(BlurRefineBrushMode.FEATHER, str(R.string.blur_refine_feather), "blur_refine_feather")
                ).forEach { (mode, label, tag) ->
                    val selected = refineMode == mode
                    Surface(
                        onClick = { onRefineModeSelected(mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) ApertureGold.copy(alpha = 0.18f) else PanelElevated,
                        border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                        modifier = Modifier.height(48.dp).testTag(tag)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) ApertureGold else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (hasRefineStrokes) {
                    TextButton(
                        onClick = onClearRefineStrokes,
                        modifier = Modifier.height(48.dp).testTag("blur_refine_clear_btn")
                    ) {
                        Text(str(R.string.blur_refine_clear), color = ApertureGold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            ExposureSlider(
                label = str(R.string.param_size),
                value = refineSize,
                valueRange = 0.015f..0.18f,
                formattedValue = "${(refineSize * 100f).roundToInt()}",
                onValueChange = onRefineSizeChange,
                onValueChangeFinished = {},
                testTag = "slider_blur_refine_size"
            )
            ExposureSlider(
                label = str(R.string.param_feather),
                value = refineFeather,
                valueRange = 0.05f..1f,
                formattedValue = "${(refineFeather * 100f).roundToInt()}%",
                onValueChange = onRefineFeatherChange,
                onValueChangeFinished = {},
                testTag = "slider_blur_refine_feather"
            )
        }
    }
}

@Composable
fun OnlineBlurConsentDialog(
    onAllow: () -> Unit,
    onDeclineUseOnDevice: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDeclineUseOnDevice,
        containerColor = StudioSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Text(
                text = str(R.string.blur_consent_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Text(
                text = str(R.string.blur_consent_body),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onAllow,
                colors = ButtonDefaults.buttonColors(containerColor = ApertureGold, contentColor = ObsidianBg),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_consent_allow_btn")
            ) {
                Text(str(R.string.blur_consent_allow))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDeclineUseOnDevice,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_consent_ondevice_btn")
            ) {
                Text(str(R.string.blur_consent_ondevice), color = TextSecondary)
            }
        }
    )
}

@Composable
fun WorkerSetupDialog(
    currentUrl: String,
    onSaveAndAnalyze: (String) -> Unit,
    onUseOnDevice: () -> Unit,
    onDismiss: () -> Unit
) {
    var urlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Text(
                text = str(R.string.blur_worker_dialog_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = str(R.string.blur_worker_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text(str(R.string.blur_worker_url_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("blur_worker_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveAndAnalyze(urlInput) },
                enabled = urlInput.trim().startsWith("https://"),
                colors = ButtonDefaults.buttonColors(containerColor = ApertureGold, contentColor = ObsidianBg),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_worker_save_btn")
            ) {
                Text(str(R.string.blur_worker_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onUseOnDevice,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_worker_ondevice_btn")
            ) {
                Text(str(R.string.blur_worker_use_local), color = TextSecondary)
            }
        }
    )
}

@Composable
private fun BokehShapePreviewIcon(shape: BokehShape, tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.38f
        when (shape) {
            BokehShape.CIRCLE -> drawCircle(tint, radius = r, center = Offset(cx, cy))
            BokehShape.BUBBLE -> {
                drawCircle(tint.copy(alpha = 0.25f), radius = r, center = Offset(cx, cy))
                drawCircle(tint, radius = r, center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
            }
            BokehShape.FIVE_BLADE -> {
                val p = Path()
                for (i in 0 until 5) {
                    val a = (-90f + i * 72f) * (PI.toFloat() / 180f)
                    val x = cx + cos(a) * r
                    val y = cy + sin(a) * r
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                drawPath(p, tint)
            }
            BokehShape.RING -> drawCircle(tint, radius = r, center = Offset(cx, cy), style = Stroke(width = 3.2.dp.toPx()))
            BokehShape.OVAL -> drawOval(tint, topLeft = Offset(cx - r * 0.65f, cy - r), size = Size(r * 1.3f, r * 2f))
            BokehShape.CAT_EYE -> {
                val p = Path().apply {
                    moveTo(cx - r * 0.9f, cy)
                    quadraticTo(cx, cy - r * 1.15f, cx + r * 0.9f, cy)
                    quadraticTo(cx, cy + r * 1.15f, cx - r * 0.9f, cy)
                    close()
                }
                drawPath(p, tint)
            }
        }
    }
}

@Composable
fun EffectsPanel(
    effects: EffectsParams,
    onUpdateEffectsLive: (EffectsParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetEffects: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Effects, 1=Vignette, 2=Grain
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0 to str(R.string.tool_effects),
                    1 to str(R.string.effects_vignette),
                    2 to str(R.string.effects_grain)
                ).forEach { (idx, label) ->
                    SubTabChip(label = label, selected = subTab == idx, onClick = { subTab = idx })
                }
            }
            if (effects.isModified) {
                TextButton(onClick = onResetEffects) {
                    Text(str(R.string.reset_action), color = ApertureGold)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (subTab) {
            0 -> {
                ExposureSlider(
                    label = str(R.string.param_texture),
                    value = effects.texture,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.texture),
                    onValueChange = { onUpdateEffectsLive(effects.copy(texture = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_clarity),
                    value = effects.clarity,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.clarity),
                    onValueChange = { onUpdateEffectsLive(effects.copy(clarity = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_dehaze),
                    value = effects.dehaze,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.dehaze),
                    onValueChange = { onUpdateEffectsLive(effects.copy(dehaze = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            1 -> {
                ExposureSlider(
                    label = str(R.string.param_amount),
                    value = effects.vignetteAmount,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.vignetteAmount),
                    onValueChange = { onUpdateEffectsLive(effects.copy(vignetteAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_midpoint),
                    value = effects.vignetteMidpoint,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = effects.vignetteMidpoint.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(vignetteMidpoint = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_feather),
                    value = effects.vignetteFeather,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = effects.vignetteFeather.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(vignetteFeather = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            else -> {
                ExposureSlider(
                    label = str(R.string.param_amount),
                    value = effects.grainAmount,
                    valueRange = 0f..100f,
                    formattedValue = effects.grainAmount.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(grainAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_size),
                    value = effects.grainSize,
                    valueRange = 0f..100f,
                    defaultValue = 25f,
                    formattedValue = effects.grainSize.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(grainSize = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_roughness),
                    value = effects.grainRoughness,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = effects.grainRoughness.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(grainRoughness = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
        }
    }
}

@Composable
fun DetailPanel(
    detail: DetailParams,
    onUpdateDetailLive: (DetailParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetDetail: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0=Sharpening, 1=Noise, 2=Color noise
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
            ) {
                listOf(
                    0 to str(R.string.detail_sharpening),
                    1 to str(R.string.detail_noise),
                    2 to str(R.string.detail_color_noise)
                ).forEach { (idx, label) ->
                    SubTabChip(label = label, selected = subTab == idx, onClick = { subTab = idx })
                }
            }
            if (detail.isModified) {
                TextButton(onClick = onResetDetail) {
                    Text(str(R.string.reset_action), color = ApertureGold)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (subTab) {
            0 -> {
                ExposureSlider(
                    label = str(R.string.detail_sharpening),
                    value = detail.sharpeningAmount,
                    valueRange = 0f..150f,
                    formattedValue = detail.sharpeningAmount.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_radius),
                    value = detail.sharpeningRadius,
                    valueRange = 0.5f..3.0f,
                    defaultValue = 1.0f,
                    formattedValue = String.format("%.1f", detail.sharpeningRadius),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningRadius = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_detail),
                    value = detail.sharpeningDetail,
                    valueRange = 0f..100f,
                    defaultValue = 25f,
                    formattedValue = detail.sharpeningDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_masking),
                    value = detail.sharpeningMasking,
                    valueRange = 0f..100f,
                    formattedValue = detail.sharpeningMasking.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningMasking = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            1 -> {
                ExposureSlider(
                    label = str(R.string.param_noise_reduction),
                    value = detail.noiseReduction,
                    valueRange = 0f..100f,
                    formattedValue = detail.noiseReduction.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseReduction = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_detail),
                    value = detail.noiseDetail,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = detail.noiseDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_contrast),
                    value = detail.noiseContrast,
                    valueRange = 0f..100f,
                    formattedValue = detail.noiseContrast.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseContrast = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            else -> {
                ExposureSlider(
                    label = str(R.string.param_color_noise_reduction),
                    value = detail.colorNoiseReduction,
                    valueRange = 0f..100f,
                    formattedValue = detail.colorNoiseReduction.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(colorNoiseReduction = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_detail),
                    value = detail.colorNoiseDetail,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = detail.colorNoiseDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(colorNoiseDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                ExposureSlider(
                    label = str(R.string.param_smoothness),
                    value = detail.colorNoiseSmoothness,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = detail.colorNoiseSmoothness.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(colorNoiseSmoothness = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
        }
    }
}

@Composable
fun OpticsPanel(
    optics: OpticsParams,
    onToggleRemoveCa: () -> Unit,
    onToggleLensCorr: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OpticsToggleRow(
            title = str(R.string.optics_ca),
            checked = optics.removeChromaticAberration,
            onToggle = onToggleRemoveCa
        )
        OpticsToggleRow(
            title = str(R.string.optics_lens),
            checked = optics.enableLensCorrections,
            onToggle = onToggleLensCorr
        )
    }
}

@Composable
private fun OpticsToggleRow(title: String, checked: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(12.dp),
        color = PanelElevated,
        border = BorderStroke(1.dp, if (checked) ApertureGold else HairlineBorder),
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ApertureGold)
            )
        }
    }
}

@Composable
fun ProfilesPanel(
    profile: ProfileParams,
    onSelectProfile: (ProfileId) -> Unit,
    onAmountChange: (Float) -> Unit,
    onSliderFinished: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        if (profile.profileId != ProfileId.NONE) {
            ExposureSlider(
                label = str(R.string.profiles_amount),
                value = profile.amount,
                valueRange = 0f..200f,
                defaultValue = 100f,
                formattedValue = "${profile.amount.roundToInt()}%",
                onValueChange = onAmountChange,
                onValueChangeFinished = onSliderFinished
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfilePresets.all.forEach { spec ->
                val selected = profile.profileId == spec.id
                Surface(
                    onClick = { onSelectProfile(spec.id) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) ApertureGold else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.height(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            text = str(spec.nameRes),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) ObsidianBg else TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PresetsPanel(
    currentProfile: ProfileParams,
    onApplyPreset: (EditParams) -> Unit
) {
    val items = listOf(
        Triple(str(R.string.preset_original), EditParams(), Color(0xFF6B7280)),
        Triple(
            str(R.string.preset_golden_portrait),
            EditParams(exposure = 0.25f, contrast = 12f, highlights = -24f, shadows = 26f, temperature = 14f, vibrance = 18f,
                profile = ProfileParams(ProfileId.PORTRAIT_SOFT, 100f)),
            Color(0xFFF5A623)
        ),
        Triple(
            str(R.string.preset_clean_crisp),
            EditParams(contrast = 18f, highlights = -18f, shadows = 16f, whites = 15f, vibrance = 16f,
                profile = ProfileParams(ProfileId.CRISP_LANDSCAPE, 100f)),
            Color(0xFF38BDF8)
        ),
        Triple(
            str(R.string.preset_moody_cinema),
            EditParams(contrast = 22f, shadows = -12f, blacks = 14f, temperature = -12f, saturation = -10f,
                profile = ProfileParams(ProfileId.CINEMATIC, 115f)),
            Color(0xFF2DD4BF)
        ),
        Triple(
            str(R.string.preset_warm_film),
            EditParams(exposure = 0.15f, shadows = 22f, blacks = 18f, temperature = 16f,
                profile = ProfileParams(ProfileId.WARM_FILM, 110f)),
            Color(0xFFFB923C)
        ),
        Triple(
            str(R.string.preset_bw_noir),
            EditParams(contrast = 38f, highlights = -10f, whites = 24f, blacks = -18f, isBlackAndWhite = true),
            Color(0xFFE5E7EB)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = str(R.string.presets_title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items.forEach { (name, presetParams, accent) ->
                val selected = presetParams.profile.profileId != ProfileId.NONE &&
                    currentProfile.profileId == presetParams.profile.profileId
                Surface(
                    onClick = { onApplyPreset(presetParams) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) ApertureGold.copy(alpha = 0.16f) else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.width(108.dp).height(76.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .background(accent, RoundedCornerShape(4.dp))
                        )
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) ApertureGold else TextPrimary,
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GeometryPanel(
    geometry: GeometryParams,
    onAutoGeometry: () -> Unit,
    onUpdateGeometryLive: (GeometryParams) -> Unit,
    onChangeFinished: () -> Unit,
    onResetGeometry: () -> Unit,
    onDone: () -> Unit
) {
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
                text = str(R.string.geometry_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (geometry.isModified) {
                    TextButton(onClick = onResetGeometry) {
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

        // Quick upright buttons: Auto, Level, Vertical, Full
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onAutoGeometry,
                shape = RoundedCornerShape(10.dp),
                color = PanelElevated,
                border = BorderStroke(1.dp, ApertureGold),
                modifier = Modifier.height(40.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = ApertureGold, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.geometry_auto), style = MaterialTheme.typography.labelMedium, color = ApertureGold)
                }
            }
            SubTabChip(
                label = str(R.string.geometry_level),
                selected = false,
                onClick = { onAutoGeometry() }
            )
            SubTabChip(
                label = str(R.string.geometry_vertical_mode),
                selected = kotlin.math.abs(geometry.vertical) > 0.5f,
                onClick = {
                    onUpdateGeometryLive(geometry.copy(vertical = if (geometry.vertical == 0f) -18f else 0f))
                    onChangeFinished()
                }
            )
            SubTabChip(
                label = str(R.string.geometry_full),
                selected = geometry.constrainCrop,
                onClick = {
                    onUpdateGeometryLive(geometry.copy(constrainCrop = !geometry.constrainCrop))
                    onChangeFinished()
                }
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(str(R.string.geometry_constrain), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = geometry.constrainCrop,
                onCheckedChange = {
                    onUpdateGeometryLive(geometry.copy(constrainCrop = it))
                    onChangeFinished()
                },
                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ApertureGold)
            )
        }

        ExposureSlider(
            label = str(R.string.geometry_distortion),
            value = geometry.distortion,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.distortion),
            onValueChange = { onUpdateGeometryLive(geometry.copy(distortion = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_vertical),
            value = geometry.vertical,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.vertical),
            onValueChange = { onUpdateGeometryLive(geometry.copy(vertical = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_horizontal),
            value = geometry.horizontal,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.horizontal),
            onValueChange = { onUpdateGeometryLive(geometry.copy(horizontal = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.crop_rotate),
            value = geometry.rotate,
            valueRange = -45f..45f,
            formattedValue = "${String.format("%.1f", geometry.rotate)}°",
            onValueChange = { onUpdateGeometryLive(geometry.copy(rotate = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_aspect),
            value = geometry.aspect,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.aspect),
            onValueChange = { onUpdateGeometryLive(geometry.copy(aspect = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_scale),
            value = geometry.scale,
            valueRange = 50f..150f,
            defaultValue = 100f,
            formattedValue = geometry.scale.roundToInt().toString(),
            onValueChange = { onUpdateGeometryLive(geometry.copy(scale = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_x_offset),
            value = geometry.xOffset,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.xOffset),
            onValueChange = { onUpdateGeometryLive(geometry.copy(xOffset = it)) },
            onValueChangeFinished = onChangeFinished
        )
        ExposureSlider(
            label = str(R.string.geometry_y_offset),
            value = geometry.yOffset,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.yOffset),
            onValueChange = { onUpdateGeometryLive(geometry.copy(yOffset = it)) },
            onValueChangeFinished = onChangeFinished
        )
    }
}

@Composable
fun GeometryGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val cols = 10
        val rows = 10
        val colW = size.width / cols
        val rowH = size.height / rows
        val color = Color.White.copy(alpha = 0.28f)
        val stroke = 0.9.dp.toPx()
        for (c in 1 until cols) {
            drawLine(color, Offset(c * colW, 0f), Offset(c * colW, size.height), strokeWidth = stroke)
        }
        for (r in 1 until rows) {
            drawLine(color, Offset(0f, r * rowH), Offset(size.width, r * rowH), strokeWidth = stroke)
        }
    }
}

@Composable
private fun SubTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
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

private fun signedInt(v: Float): String {
    val i = v.roundToInt()
    return if (i > 0) "+$i" else i.toString()
}
