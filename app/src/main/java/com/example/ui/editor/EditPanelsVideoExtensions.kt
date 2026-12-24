package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroButton
import com.example.ui.components.RetroChip
import com.example.ui.components.RetroComingSoonBanner
import com.example.ui.components.RetroSlider
import com.example.ui.components.RetroToggleRow
import com.example.ui.i18n.str
import com.example.ui.theme.FrauncesFontFamily
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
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
    val c = RetroTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RetroSlider(
            label = str(R.string.blur_amount),
            value = blur.amount,
            valueRange = 0f..100f,
            formattedValue = blur.amount.roundToInt().toString(),
            onValueChange = onAmountChange,
            onValueChangeFinished = onSliderFinished,
            testTag = "slider_blur_amount"
        )

        // Bokeh shapes — exact 4 from template first (CIRCLE, BUBBLE, 5-BLADE, RING) + OVAL, CAT EYE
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
                RetroButton(
                    onClick = { onShapeSelected(shape) },
                    cornerRadius = 10.dp,
                    edgeDepth = 2.5.dp,
                    minHeight = 56.dp,
                    topColor = if (selected) c.goldTop else null,
                    bottomColor = if (selected) c.goldBottom else null,
                    edgeColor = if (selected) c.goldEdge else null,
                    contentPaddingHorizontal = 10.dp,
                    testTag = "blur_shape_${shape.name.lowercase()}"
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        BokehShapePreviewIcon(
                            shape = shape,
                            tint = if (selected) c.goldInk else c.ink
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = label.uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            letterSpacing = 0.5.sp,
                            color = if (selected) c.goldInk else c.ink,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Status banner if active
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
            val accent = if (isWarning) c.accentOrange else c.success
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(c.inset)
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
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
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    color = c.ink,
                    modifier = Modifier.weight(1f)
                )
                if (isGeneratingMatte) {
                    Spacer(modifier = Modifier.width(6.dp))
                    CircularProgressIndicator(color = c.accentOrange, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                }
            }
        }

        // Utility controls header row: Worker URL, Refresh, Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = onOpenWorkerSetup,
                    modifier = Modifier.testTag("blur_worker_setup_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = str(R.string.blur_worker_setup),
                        tint = c.muted,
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
                        tint = c.accentOrange,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (blur.isModified) {
                TextButton(onClick = onResetBlur) {
                    Text(
                        text = str(R.string.reset_action).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.accentOrange
                    )
                }
            }
        }

        // Focus target toggle
        RetroButton(
            onClick = onToggleFocusSubject,
            modifier = Modifier.fillMaxWidth(),
            minHeight = 46.dp,
            testTag = "blur_focus_toggle"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusStrong,
                        contentDescription = null,
                        tint = c.accentOrange,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = str(R.string.blur_focus).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.ink
                    )
                }
                Text(
                    text = if (blur.focusSubject) str(R.string.blur_focus_subject).uppercase()
                    else str(R.string.blur_focus_bg).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.accentOrange
                )
            }
        }

        // Online Cloudflare AI Matte toggle
        RetroToggleRow(
            title = str(R.string.blur_online_ai_label),
            checked = blur.useOnlineAi,
            onToggle = { onToggleOnlineAi(!blur.useOnlineAi) },
            leadingContent = {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = null,
                    tint = if (blur.useOnlineAi) c.accentOrange else c.muted,
                    modifier = Modifier.size(18.dp)
                )
            },
            testTag = "blur_online_ai_toggle"
        )

        // Inspect Layer debug views + Zoom Right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = str(R.string.blur_debug_view_label).uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = c.muted
            )
            RetroChip(
                label = str(R.string.blur_zoom_right),
                selected = zoomRightEdge,
                minHeight = 36.dp,
                fontSize = 10.sp,
                testTag = "blur_zoom_right_btn",
                onClick = onToggleZoomRightEdge,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.ZoomIn,
                        contentDescription = null,
                        tint = if (zoomRightEdge) c.goldInk else c.ink,
                        modifier = Modifier.size(14.dp)
                    )
                }
            )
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
                RetroChip(
                    label = label,
                    selected = debugView == mode,
                    minHeight = 38.dp,
                    fontSize = 10.sp,
                    testTag = tag,
                    onClick = { onDebugViewSelected(mode) }
                )
            }
        }

        // Refine Edge brush toggle
        RetroButton(
            onClick = onToggleRefineEdge,
            modifier = Modifier.fillMaxWidth(),
            minHeight = 44.dp,
            topColor = if (refineActive) c.goldTop else null,
            bottomColor = if (refineActive) c.goldBottom else null,
            edgeColor = if (refineActive) c.goldEdge else null,
            testTag = "blur_refine_edge_toggle"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Brush,
                        contentDescription = null,
                        tint = if (refineActive) c.goldInk else c.ink,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = str(R.string.blur_refine_edge).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = if (refineActive) c.goldInk else c.ink
                    )
                }
                if (hasRefineStrokes) {
                    Text(
                        text = "${blur.refineStrokes.size}",
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = if (refineActive) c.goldInk else c.accentOrange
                    )
                }
            }
        }

        if (refineActive) {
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
                    RetroChip(
                        label = label,
                        selected = refineMode == mode,
                        minHeight = 38.dp,
                        fontSize = 10.sp,
                        testTag = tag,
                        onClick = { onRefineModeSelected(mode) }
                    )
                }
                if (hasRefineStrokes) {
                    TextButton(
                        onClick = onClearRefineStrokes,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_refine_clear_btn")
                    ) {
                        Text(
                            text = str(R.string.blur_refine_clear).uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = c.accentOrange
                        )
                    }
                }
            }
            RetroSlider(
                label = str(R.string.param_size),
                value = refineSize,
                valueRange = 0.015f..0.18f,
                formattedValue = "${(refineSize * 100f).roundToInt()}",
                onValueChange = onRefineSizeChange,
                onValueChangeFinished = {},
                testTag = "slider_blur_refine_size"
            )
            RetroSlider(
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
    val c = RetroTheme.colors
    AlertDialog(
        onDismissRequest = onDeclineUseOnDevice,
        containerColor = c.panel,
        titleContentColor = c.ink,
        textContentColor = c.muted,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = str(R.string.blur_consent_title),
                fontFamily = FrauncesFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp,
                color = c.ink
            )
        },
        text = {
            Text(
                text = str(R.string.blur_consent_body),
                fontFamily = retroBodyFontFamily(),
                fontSize = 12.sp,
                color = c.muted
            )
        },
        confirmButton = {
            RetroAmberButton(
                onClick = onAllow,
                minHeight = 40.dp,
                testTag = "blur_consent_allow_btn"
            ) {
                Text(
                    text = str(R.string.blur_consent_allow).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.amberInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDeclineUseOnDevice,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_consent_ondevice_btn")
            ) {
                Text(
                    text = str(R.string.blur_consent_ondevice).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.muted
                )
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
    val c = RetroTheme.colors
    var urlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.panel,
        titleContentColor = c.ink,
        textContentColor = c.muted,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = str(R.string.blur_worker_dialog_title),
                fontFamily = FrauncesFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp,
                color = c.ink
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = str(R.string.blur_worker_dialog_body),
                    fontFamily = retroBodyFontFamily(),
                    fontSize = 12.sp,
                    color = c.muted
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text(str(R.string.blur_worker_url_hint), fontFamily = IbmPlexMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("blur_worker_url_input")
                )
            }
        },
        confirmButton = {
            RetroAmberButton(
                onClick = { onSaveAndAnalyze(urlInput) },
                enabled = urlInput.trim().startsWith("https://"),
                minHeight = 40.dp,
                testTag = "blur_worker_save_btn"
            ) {
                Text(
                    text = str(R.string.blur_worker_save).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.amberInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onUseOnDevice,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("blur_worker_ondevice_btn")
            ) {
                Text(
                    text = str(R.string.blur_worker_use_local).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = c.muted
                )
            }
        }
    )
}

@Composable
private fun BokehShapePreviewIcon(shape: BokehShape, tint: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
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
            BokehShape.RING -> drawCircle(tint, radius = r, center = Offset(cx, cy), style = Stroke(width = 3.dp.toPx()))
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
    val c = RetroTheme.colors
    var subTab by remember { mutableIntStateOf(0) } // 0=Effects, 1=Vignette, 2=Grain
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        when (subTab) {
            0 -> {
                RetroSlider(
                    label = str(R.string.param_texture),
                    value = effects.texture,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.texture),
                    onValueChange = { onUpdateEffectsLive(effects.copy(texture = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_clarity),
                    value = effects.clarity,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.clarity),
                    onValueChange = { onUpdateEffectsLive(effects.copy(clarity = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_dehaze),
                    value = effects.dehaze,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.dehaze),
                    onValueChange = { onUpdateEffectsLive(effects.copy(dehaze = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            1 -> {
                RetroSlider(
                    label = str(R.string.param_amount),
                    value = effects.vignetteAmount,
                    valueRange = -100f..100f,
                    formattedValue = signedInt(effects.vignetteAmount),
                    onValueChange = { onUpdateEffectsLive(effects.copy(vignetteAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_midpoint),
                    value = effects.vignetteMidpoint,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = effects.vignetteMidpoint.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(vignetteMidpoint = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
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
                RetroSlider(
                    label = str(R.string.param_amount),
                    value = effects.grainAmount,
                    valueRange = 0f..100f,
                    formattedValue = effects.grainAmount.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(grainAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_size),
                    value = effects.grainSize,
                    valueRange = 0f..100f,
                    defaultValue = 25f,
                    formattedValue = effects.grainSize.roundToInt().toString(),
                    onValueChange = { onUpdateEffectsLive(effects.copy(grainSize = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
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

        Spacer(modifier = Modifier.height(6.dp))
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
                    0 to str(R.string.tool_effects),
                    1 to str(R.string.effects_vignette),
                    2 to str(R.string.effects_grain)
                ).forEach { (idx, label) ->
                    RetroChip(
                        label = label,
                        selected = subTab == idx,
                        minHeight = 36.dp,
                        fontSize = 10.sp,
                        onClick = { subTab = idx }
                    )
                }
            }
            if (effects.isModified) {
                TextButton(onClick = onResetEffects) {
                    Text(
                        text = str(R.string.reset_action).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.accentOrange
                    )
                }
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
    val c = RetroTheme.colors
    var subTab by remember { mutableIntStateOf(0) } // 0=Sharpening, 1=Noise, 2=Color noise
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        when (subTab) {
            0 -> {
                RetroSlider(
                    label = str(R.string.detail_sharpening),
                    value = detail.sharpeningAmount,
                    valueRange = 0f..150f,
                    formattedValue = detail.sharpeningAmount.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningAmount = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_radius),
                    value = detail.sharpeningRadius,
                    valueRange = 0.5f..3.0f,
                    defaultValue = 1.0f,
                    formattedValue = String.format("%.1f", detail.sharpeningRadius),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningRadius = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_detail),
                    value = detail.sharpeningDetail,
                    valueRange = 0f..100f,
                    defaultValue = 25f,
                    formattedValue = detail.sharpeningDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_masking),
                    value = detail.sharpeningMasking,
                    valueRange = 0f..100f,
                    formattedValue = detail.sharpeningMasking.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(sharpeningMasking = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            1 -> {
                RetroSlider(
                    label = str(R.string.param_noise_reduction),
                    value = detail.noiseReduction,
                    valueRange = 0f..100f,
                    formattedValue = detail.noiseReduction.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseReduction = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_detail),
                    value = detail.noiseDetail,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = detail.noiseDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_contrast),
                    value = detail.noiseContrast,
                    valueRange = 0f..100f,
                    formattedValue = detail.noiseContrast.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(noiseContrast = it)) },
                    onValueChangeFinished = onChangeFinished
                )
            }
            else -> {
                RetroSlider(
                    label = str(R.string.param_color_noise_reduction),
                    value = detail.colorNoiseReduction,
                    valueRange = 0f..100f,
                    formattedValue = detail.colorNoiseReduction.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(colorNoiseReduction = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
                    label = str(R.string.param_detail),
                    value = detail.colorNoiseDetail,
                    valueRange = 0f..100f,
                    defaultValue = 50f,
                    formattedValue = detail.colorNoiseDetail.roundToInt().toString(),
                    onValueChange = { onUpdateDetailLive(detail.copy(colorNoiseDetail = it)) },
                    onValueChangeFinished = onChangeFinished
                )
                RetroSlider(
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

        Spacer(modifier = Modifier.height(6.dp))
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
                    RetroChip(
                        label = label,
                        selected = subTab == idx,
                        minHeight = 36.dp,
                        fontSize = 10.sp,
                        onClick = { subTab = idx }
                    )
                }
            }
            if (detail.isModified) {
                TextButton(onClick = onResetDetail) {
                    Text(
                        text = str(R.string.reset_action).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.accentOrange
                    )
                }
            }
        }
    }
}

@Composable
fun OpticsPanel(
    geometry: GeometryParams,
    effects: EffectsParams,
    optics: OpticsParams,
    onUpdateDistortionLive: (Float) -> Unit,
    onUpdateVignetteLive: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    onToggleRemoveCa: () -> Unit,
    onToggleLensCorr: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Template Optics sliders wired to real Distortion & Vignette parameters
        RetroSlider(
            label = str(R.string.geometry_distortion),
            value = geometry.distortion,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.distortion),
            onValueChange = onUpdateDistortionLive,
            onValueChangeFinished = onChangeFinished,
            testTag = "slider_optics_distortion"
        )
        RetroSlider(
            label = str(R.string.effects_vignette),
            value = effects.vignetteAmount,
            valueRange = -100f..100f,
            formattedValue = signedInt(effects.vignetteAmount),
            onValueChange = onUpdateVignetteLive,
            onValueChangeFinished = onChangeFinished,
            testTag = "slider_optics_vignette"
        )
        // Defringe numeric slider is not implemented in the shader yet — show honest Coming soon notice
        RetroComingSoonBanner(
            message = "DEFRINGE SLIDER: Coming soon (use Chromatic Aberration toggle below)"
        )
        // Existing real GPU toggles
        RetroToggleRow(
            title = str(R.string.optics_ca),
            checked = optics.removeChromaticAberration,
            onToggle = onToggleRemoveCa,
            testTag = "optics_ca_toggle"
        )
        RetroToggleRow(
            title = str(R.string.optics_lens),
            checked = optics.enableLensCorrections,
            onToggle = onToggleLensCorr,
            testTag = "optics_lens_toggle"
        )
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
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        if (profile.profileId != ProfileId.NONE) {
            RetroSlider(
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
                RetroChip(
                    label = str(spec.nameRes),
                    selected = selected,
                    minHeight = 46.dp,
                    fontSize = 11.sp,
                    onClick = { onSelectProfile(spec.id) }
                )
            }
        }
    }
}

@Composable
fun PresetsPanel(
    currentProfile: ProfileParams,
    onApplyPreset: (EditParams) -> Unit
) {
    val c = RetroTheme.colors
    val items = listOf(
        Triple(str(R.string.preset_original), EditParams(), Color(0xFF7B766E)),
        Triple(
            str(R.string.preset_golden_portrait),
            EditParams(
                exposure = 0.25f, contrast = 12f, highlights = -24f, shadows = 26f, temperature = 14f, vibrance = 18f,
                profile = ProfileParams(ProfileId.PORTRAIT_SOFT, 100f)
            ),
            Color(0xFFF5A623)
        ),
        Triple(
            str(R.string.preset_clean_crisp),
            EditParams(
                contrast = 18f, highlights = -18f, shadows = 16f, whites = 15f, vibrance = 16f,
                profile = ProfileParams(ProfileId.CRISP_LANDSCAPE, 100f)
            ),
            Color(0xFF38A3C7)
        ),
        Triple(
            str(R.string.preset_moody_cinema),
            EditParams(
                contrast = 22f, shadows = -12f, blacks = 14f, temperature = -12f, saturation = -10f,
                profile = ProfileParams(ProfileId.CINEMATIC, 115f)
            ),
            Color(0xFF2A9D8F)
        ),
        Triple(
            str(R.string.preset_warm_film),
            EditParams(
                exposure = 0.15f, shadows = 22f, blacks = 18f, temperature = 16f,
                profile = ProfileParams(ProfileId.WARM_FILM, 110f)
            ),
            Color(0xFFD8720C)
        ),
        Triple(
            str(R.string.preset_bw_noir),
            EditParams(contrast = 38f, highlights = -10f, whites = 24f, blacks = -18f, isBlackAndWhite = true),
            Color(0xFF3F3A33)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(
            text = str(R.string.presets_title).uppercase(),
            fontFamily = retroBodyFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            color = c.muted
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
                RetroButton(
                    onClick = { onApplyPreset(presetParams) },
                    cornerRadius = 11.dp,
                    edgeDepth = 3.dp,
                    minHeight = 76.dp,
                    topColor = if (selected) c.goldTop else null,
                    bottomColor = if (selected) c.goldBottom else null,
                    edgeColor = if (selected) c.goldEdge else null,
                    contentPaddingHorizontal = 12.dp
                ) {
                    Column(
                        modifier = Modifier.width(98.dp).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent)
                                .border(0.8.dp, Color.Black.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                        )
                        Text(
                            text = name.uppercase(),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = if (selected) c.goldInk else c.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
    val c = RetroTheme.colors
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
                text = str(R.string.geometry_title).uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                color = c.ink
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (geometry.isModified) {
                    TextButton(onClick = onResetGeometry) {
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
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RetroAmberButton(
                onClick = onAutoGeometry,
                minHeight = 38.dp,
                contentPaddingHorizontal = 12.dp
            ) {
                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = c.amberInk, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = str(R.string.geometry_auto).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    color = c.amberInk
                )
            }
            RetroChip(
                label = str(R.string.geometry_level),
                selected = false,
                minHeight = 38.dp,
                fontSize = 10.sp,
                onClick = onAutoGeometry
            )
            RetroChip(
                label = str(R.string.geometry_vertical_mode),
                selected = kotlin.math.abs(geometry.vertical) > 0.5f,
                minHeight = 38.dp,
                fontSize = 10.sp,
                onClick = {
                    onUpdateGeometryLive(geometry.copy(vertical = if (geometry.vertical == 0f) -18f else 0f))
                    onChangeFinished()
                }
            )
            RetroChip(
                label = str(R.string.geometry_full),
                selected = geometry.constrainCrop,
                minHeight = 38.dp,
                fontSize = 10.sp,
                onClick = {
                    onUpdateGeometryLive(geometry.copy(constrainCrop = !geometry.constrainCrop))
                    onChangeFinished()
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        RetroToggleRow(
            title = str(R.string.geometry_constrain),
            checked = geometry.constrainCrop,
            onToggle = {
                onUpdateGeometryLive(geometry.copy(constrainCrop = !geometry.constrainCrop))
                onChangeFinished()
            }
        )

        Spacer(modifier = Modifier.height(4.dp))

        RetroSlider(
            label = str(R.string.geometry_distortion),
            value = geometry.distortion,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.distortion),
            onValueChange = { onUpdateGeometryLive(geometry.copy(distortion = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.geometry_vertical),
            value = geometry.vertical,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.vertical),
            onValueChange = { onUpdateGeometryLive(geometry.copy(vertical = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.geometry_horizontal),
            value = geometry.horizontal,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.horizontal),
            onValueChange = { onUpdateGeometryLive(geometry.copy(horizontal = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.crop_rotate),
            value = geometry.rotate,
            valueRange = -45f..45f,
            formattedValue = "${String.format("%.1f", geometry.rotate)}°",
            onValueChange = { onUpdateGeometryLive(geometry.copy(rotate = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.geometry_aspect),
            value = geometry.aspect,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.aspect),
            onValueChange = { onUpdateGeometryLive(geometry.copy(aspect = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.geometry_scale),
            value = geometry.scale,
            valueRange = 50f..150f,
            defaultValue = 100f,
            formattedValue = geometry.scale.roundToInt().toString(),
            onValueChange = { onUpdateGeometryLive(geometry.copy(scale = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
            label = str(R.string.geometry_x_offset),
            value = geometry.xOffset,
            valueRange = -100f..100f,
            formattedValue = signedInt(geometry.xOffset),
            onValueChange = { onUpdateGeometryLive(geometry.copy(xOffset = it)) },
            onValueChangeFinished = onChangeFinished
        )
        RetroSlider(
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

private fun signedInt(v: Float): String {
    val i = v.roundToInt()
    return if (i > 0) "+$i" else i.toString()
}
