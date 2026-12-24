package com.example.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BlurCircular
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Details
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.BlurDebugView
import com.example.domain.model.BlurRefineBrushMode
import com.example.domain.model.CropAspectRatio
import com.example.domain.model.EditParams
import com.example.domain.model.MaskToolType
import com.example.engine.ExposureGLPreview
import com.example.engine.ExposureGLRenderer
import com.example.ui.components.CropOverlay
import com.example.ui.components.ExposureSlider
import com.example.ui.components.HistogramOverlay
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.CoolCyan
import com.example.ui.theme.GreenTint
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MagentaTint
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmHighlight
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val showHistogram by viewModel.showHistogram.collectAsStateWithLifecycle()
    val languageCode by viewModel.languageCode.collectAsStateWithLifecycle()
    val cloudflareWorkerUrl by viewModel.cloudflareWorkerUrl.collectAsStateWithLifecycle()
    val renderer = remember { ExposureGLRenderer() }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

    LaunchedEffect(uiState.blurZoomRightEdge) {
        if (uiState.blurZoomRightEdge) {
            zoomScale = 2.6f
            panX = -0.78f
            panY = -0.02f
        } else {
            zoomScale = 1f
            panX = 0f
            panY = 0f
        }
    }

    // Graceful sub-panel Back navigation
    val hasActiveSubMode = uiState.inCurveMode ||
        uiState.colorSubMode != ColorSubMode.MAIN ||
        uiState.inGeometryMode ||
        uiState.blurRefineActive ||
        uiState.primaryTab != PrimaryNavTab.EDIT
    BackHandler(enabled = hasActiveSubMode) {
        when {
            uiState.inCurveMode -> viewModel.setInCurveMode(false)
            uiState.colorSubMode != ColorSubMode.MAIN -> viewModel.setColorSubMode(ColorSubMode.MAIN)
            uiState.inGeometryMode -> viewModel.setInGeometryMode(false)
            uiState.blurRefineActive -> viewModel.toggleBlurRefineEdge()
            else -> viewModel.selectPrimaryTab(PrimaryNavTab.EDIT)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        EditorTopBar(
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            hasEdits = uiState.editParams.isEdited,
            showHistogram = showHistogram,
            languageCode = languageCode,
            onBack = onBack,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onResetAll = viewModel::resetAll,
            onToggleHistogram = viewModel::toggleHistogram,
            onToggleLanguage = viewModel::toggleLanguage,
            onShowInfo = { viewModel.setShowExifSheet(true) },
            onExport = { viewModel.setShowExportSheet(true) }
        )

        if (uiState.isLoading || uiState.asset == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = ApertureGold)
            }
            return@Column
        }

        val asset = uiState.asset!!
        val params = uiState.editParams
        val inCropBoxMode = uiState.primaryTab == PrimaryNavTab.CROP && !uiState.inGeometryMode
        val inGeometryGridMode = uiState.primaryTab == PrimaryNavTab.CROP && uiState.inGeometryMode
        val inMaskMode = uiState.primaryTab == PrimaryNavTab.MASKING
        val maskOverlayIdx = if (inMaskMode && uiState.showMaskOverlay) uiState.selectedMaskIndex else -1
        val maskNeedsCanvasTouch = inMaskMode && uiState.selectedComponent?.type in setOf(
            MaskToolType.BRUSH,
            MaskToolType.LINEAR_GRADIENT,
            MaskToolType.RADIAL_GRADIENT,
            MaskToolType.COLOR_RANGE
        )
        val blurRefineNeedsCanvasTouch =
            uiState.primaryTab == PrimaryNavTab.EDIT &&
                uiState.editSubTab == EditSubTab.BLUR &&
                uiState.blurRefineActive

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val isWide = maxWidth >= 700.dp

            val previewContent: @Composable (Modifier) -> Unit = { boxMod ->
                Box(
                    modifier = boxMod
                        .background(ObsidianBg)
                        .onSizeChanged { canvasSize = it }
                        .then(
                            if (!inCropBoxMode && !uiState.eyedropperActive && !maskNeedsCanvasTouch && !blurRefineNeedsCanvasTouch) {
                                Modifier
                                    .pointerInput(Unit) {
                                        detectTransformGestures { _, pan, zoom, _ ->
                                            val nextZoom = (zoomScale * zoom).coerceIn(1f, 8f)
                                            zoomScale = nextZoom
                                            if (nextZoom <= 1.02f) {
                                                zoomScale = 1f
                                                panX = 0f
                                                panY = 0f
                                            } else {
                                                val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                                                val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                                                val maxPan = (nextZoom - 1f)
                                                panX = (panX + (pan.x * 2f / w)).coerceIn(-maxPan, maxPan)
                                                panY = (panY + (pan.y * 2f / h)).coerceIn(-maxPan, maxPan)
                                            }
                                        }
                                    }
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                if (zoomScale > 1.1f) {
                                                    zoomScale = 1f
                                                    panX = 0f
                                                    panY = 0f
                                                } else {
                                                    zoomScale = 2.4f
                                                }
                                            },
                                            onLongPress = {
                                                viewModel.setCompareBefore(true)
                                            },
                                            onPress = {
                                                tryAwaitRelease()
                                                if (uiState.compareBefore) {
                                                    viewModel.setCompareBefore(false)
                                                }
                                            }
                                        )
                                    }
                            } else if (uiState.eyedropperActive) {
                                Modifier.pointerInput(params, canvasSize) {
                                    detectTapGestures { tap ->
                                        val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                                        val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                                        val quad = renderer.computeDisplayedQuadNorm(w, h, params, isCropMode = false)
                                        val nx = ((tap.x / w) - quad.left) / max(0.01f, quad.right - quad.left)
                                        val ny = ((tap.y / h) - quad.top) / max(0.01f, quad.bottom - quad.top)
                                        if (nx in 0f..1f && ny in 0f..1f) {
                                            viewModel.applyEyedropperAt(nx, ny)
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                ) {
                    ExposureGLPreview(
                        proxyBitmap = uiState.proxyBitmap,
                        packedMasks = uiState.packedMasks,
                        blurMatteBitmap = uiState.blurMatteBitmap,
                        editParams = params,
                        blurDebugView = if (uiState.primaryTab == PrimaryNavTab.EDIT && uiState.editSubTab == EditSubTab.BLUR) {
                            uiState.blurDebugView
                        } else {
                            BlurDebugView.FINAL
                        },
                        inCropMode = inCropBoxMode,
                        compareBefore = uiState.compareBefore,
                        overlayMaskIndex = maskOverlayIdx,
                        zoomScale = zoomScale,
                        panX = panX,
                        panY = panY,
                        renderer = renderer,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (inMaskMode && uiState.selectedComponent != null) {
                        val quad = renderer.computeDisplayedQuadNorm(
                            canvasSize.width.toFloat(),
                            canvasSize.height.toFloat(),
                            params,
                            isCropMode = false,
                            zoom = zoomScale,
                            offsetX = panX,
                            offsetY = panY
                        )
                        MaskCanvasOverlay(
                            component = uiState.selectedComponent,
                            quadBounds = quad,
                            brushSize = uiState.brushSize,
                            brushIsEraser = uiState.brushIsEraser,
                            viewportToOriented = viewModel::viewportToOrientedImageNorm,
                            orientedToViewport = viewModel::orientedImageToViewportNorm,
                            onUpdateComponentLive = viewModel::updateSelectedComponentLive,
                            onChangeFinished = viewModel::onSliderChangeFinished,
                            onBrushStart = viewModel::startBrushStroke,
                            onBrushMove = viewModel::appendBrushPoint,
                            onBrushEnd = viewModel::endBrushStroke,
                            onPickColorAt = viewModel::pickColorRangeAt,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (blurRefineNeedsCanvasTouch) {
                        val quad = renderer.computeDisplayedQuadNorm(
                            canvasSize.width.toFloat(),
                            canvasSize.height.toFloat(),
                            params,
                            isCropMode = false,
                            zoom = zoomScale,
                            offsetX = panX,
                            offsetY = panY
                        )
                        BlurRefineCanvasOverlay(
                            quadBounds = quad,
                            brushSize = uiState.blurRefineBrushSize,
                            brushMode = uiState.blurRefineBrushMode,
                            onBrushStart = viewModel::startBlurRefineStroke,
                            onBrushMove = viewModel::appendBlurRefinePoint,
                            onBrushEnd = viewModel::endBlurRefineStroke,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (inCropBoxMode) {
                        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
                        val rotW = if (normRot == 90 || normRot == 270) asset.height.toFloat() else asset.width.toFloat()
                        val rotH = if (normRot == 90 || normRot == 270) asset.width.toFloat() else asset.height.toFloat()
                        val quad = renderer.computeDisplayedQuadNorm(
                            canvasSize.width.toFloat(),
                            canvasSize.height.toFloat(),
                            params,
                            isCropMode = true
                        )
                        CropOverlay(
                            editParams = params,
                            quadBounds = quad,
                            rotatedImageAspect = rotW / max(1f, rotH),
                            onCropChangeLive = viewModel::updateCropRectLive,
                            onCropChangeFinished = viewModel::onSliderChangeFinished,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (inGeometryGridMode) {
                        GeometryGridOverlay(modifier = Modifier.fillMaxSize())
                    }

                    // Before / After compare pill & zoom badge
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { viewModel.setCompareBefore(!uiState.compareBefore) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (uiState.compareBefore) ApertureGold else ObsidianBg.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, if (uiState.compareBefore) ApertureGold else HairlineBorder),
                            modifier = Modifier.testTag("compare_before_after_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Compare,
                                    contentDescription = str(R.string.before_after),
                                    tint = if (uiState.compareBefore) ObsidianBg else TextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.compareBefore) str(R.string.before_label) else str(R.string.after_label),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (uiState.compareBefore) ObsidianBg else TextPrimary
                                )
                            }
                        }

                        if (zoomScale > 1.05f && !inCropBoxMode) {
                            Surface(
                                onClick = {
                                    zoomScale = 1f
                                    panX = 0f
                                    panY = 0f
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBg.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, HairlineBorder)
                            ) {
                                Text(
                                    text = "${String.format("%.1f", zoomScale)}×",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ApertureGold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    // Live RGB + Luminance Histogram
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showHistogram && !inCropBoxMode,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                    ) {
                        HistogramOverlay(data = uiState.histogram)
                    }

                    // Eyedropper instruction pill
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.eyedropperActive,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = ApertureGold,
                            shadowElevation = 4.dp
                        ) {
                            Text(
                                text = str(R.string.wb_eyedropper_hint),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = ObsidianBg,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Lens Blur AI matte + depth analysis pill
                    androidx.compose.animation.AnimatedVisibility(
                        visible = uiState.isGeneratingBlurMatte && !uiState.eyedropperActive,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = ObsidianBg.copy(alpha = 0.86f),
                            border = BorderStroke(1.dp, ApertureGold.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    color = ApertureGold,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(R.string.blur_detecting_depth),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (uiState.isDetectingAiMask) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ObsidianBg.copy(alpha = 0.68f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = ApertureGold)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = str(R.string.mask_detecting),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    previewContent(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .fillMaxHeight()
                            .background(StudioSurface)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            ToolPanelContent(uiState = uiState, params = params, viewModel = viewModel)
                        }
                        if (uiState.primaryTab == PrimaryNavTab.EDIT) {
                            EditSecondaryStrip(
                                selected = uiState.editSubTab,
                                onSelect = viewModel::selectEditSubTab
                            )
                        }
                        EditorBottomBar(
                            activeTab = uiState.primaryTab,
                            onSelectTab = viewModel::selectPrimaryTab
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    previewContent(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    Surface(
                        color = StudioSurface,
                        tonalElevation = 2.dp
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = HairlineBorder)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(238.dp)
                            ) {
                                ToolPanelContent(uiState = uiState, params = params, viewModel = viewModel)
                            }
                            if (uiState.primaryTab == PrimaryNavTab.EDIT) {
                                HorizontalDivider(color = HairlineBorder)
                                EditSecondaryStrip(
                                    selected = uiState.editSubTab,
                                    onSelect = viewModel::selectEditSubTab
                                )
                            }
                            HorizontalDivider(color = HairlineBorder)
                            EditorBottomBar(
                                activeTab = uiState.primaryTab,
                                onSelectTab = viewModel::selectPrimaryTab
                            )
                        }
                    }
                }
            }
        }
    }

    if (uiState.showCreateMaskSheet) {
        CreateMaskSheet(
            combineOp = uiState.pendingCombineOp,
            isAddingToExisting = uiState.isCreatingMaskComponentForExisting,
            onSelectTool = viewModel::createMaskWithTool,
            onDismiss = viewModel::dismissCreateMaskSheet
        )
    }

    if (uiState.showExifSheet && uiState.asset != null) {
        ExifInfoSheet(
            asset = uiState.asset!!,
            onDismiss = { viewModel.setShowExifSheet(false) }
        )
    }

    if (uiState.showExportSheet && uiState.asset != null) {
        ExportSheet(
            asset = uiState.asset!!,
            exportStatus = uiState.exportStatus,
            onExportGallery = viewModel::exportToGallery,
            onExportShare = viewModel::exportForShare,
            onClearStatus = viewModel::clearExportStatus,
            onDismiss = { viewModel.setShowExportSheet(false) }
        )
    }

    if (uiState.showOnlineBlurConsentDialog) {
        OnlineBlurConsentDialog(
            onAllow = viewModel::grantOnlineBlurConsent,
            onDeclineUseOnDevice = viewModel::declineOnlineBlurConsent
        )
    }

    if (uiState.showWorkerSetupDialog) {
        WorkerSetupDialog(
            currentUrl = cloudflareWorkerUrl,
            onSaveAndAnalyze = viewModel::saveWorkerUrlAndAnalyze,
            onUseOnDevice = viewModel::declineOnlineBlurConsent,
            onDismiss = viewModel::dismissWorkerSetupDialog
        )
    }
}

@Composable
private fun EditorTopBar(
    canUndo: Boolean,
    canRedo: Boolean,
    hasEdits: Boolean,
    showHistogram: Boolean,
    languageCode: String,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onResetAll: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLanguage: () -> Unit,
    onShowInfo: () -> Unit,
    onExport: () -> Unit
) {
    Surface(color = StudioSurface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("editor_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = str(R.string.back_to_library), tint = TextPrimary)
                }
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("editor_undo_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = str(R.string.undo), tint = if (canUndo) TextPrimary else TextMuted)
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.testTag("editor_redo_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = str(R.string.redo), tint = if (canRedo) TextPrimary else TextMuted)
                }
                if (hasEdits) {
                    IconButton(
                        onClick = onResetAll,
                        modifier = Modifier.testTag("action_reset_all")
                    ) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = str(R.string.reset_all), tint = TextSecondary)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleHistogram,
                    modifier = Modifier.testTag("editor_histogram_toggle")
                ) {
                    Icon(Icons.Outlined.BarChart, contentDescription = str(R.string.histogram), tint = if (showHistogram) ApertureGold else TextSecondary)
                }
                IconButton(
                    onClick = onShowInfo,
                    modifier = Modifier.testTag("editor_info_button")
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = str(R.string.photo_info), tint = TextPrimary)
                }
                IconButton(
                    onClick = onToggleLanguage,
                    modifier = Modifier.testTag("editor_language_button")
                ) {
                    Icon(Icons.Outlined.Translate, contentDescription = if (languageCode == "en") "বাংলা" else "English", tint = TextSecondary)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    onClick = onExport,
                    shape = RoundedCornerShape(10.dp),
                    color = ApertureGold,
                    modifier = Modifier.testTag("editor_export_button")
                ) {
                    Text(
                        text = str(R.string.export_action),
                        style = MaterialTheme.typography.labelLarge,
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolPanelContent(
    uiState: EditorUiState,
    params: EditParams,
    viewModel: EditorViewModel
) {
    when (uiState.primaryTab) {
        PrimaryNavTab.PRESETS -> {
            PresetsPanel(
                currentProfile = params.profile,
                onApplyPreset = viewModel::applyPreset
            )
        }
        PrimaryNavTab.MASKING -> {
            MaskingToolPanel(uiState = uiState, viewModel = viewModel)
        }
        PrimaryNavTab.CROP -> {
            if (uiState.inGeometryMode) {
                GeometryPanel(
                    geometry = params.geometry,
                    onAutoGeometry = viewModel::runAutoGeometry,
                    onUpdateGeometryLive = { nextG ->
                        viewModel.onSliderLiveChange { it.copy(geometry = nextG) }
                    },
                    onChangeFinished = viewModel::onSliderChangeFinished,
                    onResetGeometry = viewModel::resetGeometry,
                    onDone = { viewModel.setInGeometryMode(false) }
                )
            } else {
                CropToolPanel(
                    params = params,
                    onAutoGeometry = viewModel::runAutoGeometry,
                    onOpenGeometry = { viewModel.setInGeometryMode(true) },
                    viewModel = viewModel
                )
            }
        }
        PrimaryNavTab.EDIT -> {
            when (uiState.editSubTab) {
                EditSubTab.AUTO,
                EditSubTab.LIGHT -> {
                    if (uiState.inCurveMode) {
                        ToneCurveEditor(
                            curve = params.toneCurve,
                            onUpdateCurveLive = { c -> viewModel.onSliderLiveChange { it.copy(toneCurve = c) } },
                            onChangeFinished = viewModel::onSliderChangeFinished,
                            onResetCurve = viewModel::resetCurve,
                            onDone = { viewModel.setInCurveMode(false) }
                        )
                    } else {
                        LightToolPanel(
                            params = params,
                            onOpenCurve = { viewModel.setInCurveMode(true) },
                            viewModel = viewModel
                        )
                    }
                }
                EditSubTab.COLOR -> {
                    when (uiState.colorSubMode) {
                        ColorSubMode.MIX -> {
                            ColorMixPanel(
                                colorMix = params.colorMix,
                                onUpdateMixLive = { mix -> viewModel.onSliderLiveChange { it.copy(colorMix = mix) } },
                                onChangeFinished = viewModel::onSliderChangeFinished,
                                onResetMix = viewModel::resetColorMix,
                                onDone = { viewModel.setColorSubMode(ColorSubMode.MAIN) }
                            )
                        }
                        ColorSubMode.GRADING -> {
                            ColorGradingPanel(
                                grading = params.colorGrading,
                                onUpdateGradingLive = { cg -> viewModel.onSliderLiveChange { it.copy(colorGrading = cg) } },
                                onChangeFinished = viewModel::onSliderChangeFinished,
                                onResetGrading = viewModel::resetColorGrading,
                                onDone = { viewModel.setColorSubMode(ColorSubMode.MAIN) }
                            )
                        }
                        ColorSubMode.MAIN -> {
                            ColorToolPanel(
                                params = params,
                                eyedropperActive = uiState.eyedropperActive,
                                onOpenMix = { viewModel.setColorSubMode(ColorSubMode.MIX) },
                                onOpenGrading = { viewModel.setColorSubMode(ColorSubMode.GRADING) },
                                viewModel = viewModel
                            )
                        }
                    }
                }
                EditSubTab.BLUR -> {
                    BlurPanel(
                        blur = params.blur,
                        debugView = uiState.blurDebugView,
                        zoomRightEdge = uiState.blurZoomRightEdge,
                        refineActive = uiState.blurRefineActive,
                        refineMode = uiState.blurRefineBrushMode,
                        refineSize = uiState.blurRefineBrushSize,
                        refineFeather = uiState.blurRefineBrushFeather,
                        hasRefineStrokes = params.blur.refineStrokes.isNotEmpty(),
                        isGeneratingMatte = uiState.isGeneratingBlurMatte,
                        blurStatusNotice = uiState.blurStatusNotice,
                        onAmountChange = viewModel::onBlurAmountLive,
                        onShapeSelected = viewModel::selectBokehShape,
                        onDebugViewSelected = viewModel::selectBlurDebugView,
                        onToggleZoomRightEdge = viewModel::toggleBlurZoomRightEdge,
                        onToggleRefineEdge = viewModel::toggleBlurRefineEdge,
                        onRefineModeSelected = viewModel::setBlurRefineMode,
                        onRefineSizeChange = viewModel::setBlurRefineSize,
                        onRefineFeatherChange = viewModel::setBlurRefineFeather,
                        onClearRefineStrokes = viewModel::clearBlurRefineStrokes,
                        onToggleFocusSubject = viewModel::toggleBlurFocusTarget,
                        onToggleOnlineAi = viewModel::toggleOnlineAiBlur,
                        onOpenWorkerSetup = viewModel::openWorkerSetupDialog,
                        onRefreshMatte = viewModel::refreshBlurMatte,
                        onResetBlur = viewModel::resetBlur,
                        onSliderFinished = viewModel::onSliderChangeFinished
                    )
                }
                EditSubTab.EFFECTS -> {
                    EffectsPanel(
                        effects = params.effects,
                        onUpdateEffectsLive = { ef -> viewModel.onSliderLiveChange { it.copy(effects = ef) } },
                        onChangeFinished = viewModel::onSliderChangeFinished,
                        onResetEffects = viewModel::resetEffects
                    )
                }
                EditSubTab.DETAIL -> {
                    DetailPanel(
                        detail = params.detail,
                        onUpdateDetailLive = { dt -> viewModel.onSliderLiveChange { it.copy(detail = dt) } },
                        onChangeFinished = viewModel::onSliderChangeFinished,
                        onResetDetail = viewModel::resetDetail
                    )
                }
                EditSubTab.OPTICS -> {
                    OpticsPanel(
                        optics = params.optics,
                        onToggleRemoveCa = {
                            viewModel.commitImmediateChange {
                                it.copy(optics = it.optics.copy(removeChromaticAberration = !it.optics.removeChromaticAberration))
                            }
                        },
                        onToggleLensCorr = {
                            viewModel.commitImmediateChange {
                                it.copy(optics = it.optics.copy(enableLensCorrections = !it.optics.enableLensCorrections))
                            }
                        }
                    )
                }
                EditSubTab.PROFILES -> {
                    ProfilesPanel(
                        profile = params.profile,
                        onSelectProfile = viewModel::selectProfile,
                        onAmountChange = { a -> viewModel.onSliderLiveChange { it.copy(profile = it.profile.copy(amount = a)) } },
                        onSliderFinished = viewModel::onSliderChangeFinished
                    )
                }
            }
        }
    }
}

@Composable
private fun LightToolPanel(
    params: EditParams,
    onOpenCurve: () -> Unit,
    viewModel: EditorViewModel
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
            Surface(
                onClick = onOpenCurve,
                shape = RoundedCornerShape(10.dp),
                color = if (params.toneCurve.isModified) ApertureGold.copy(alpha = 0.20f) else PanelElevated,
                border = BorderStroke(1.dp, if (params.toneCurve.isModified) ApertureGold else HairlineBorder),
                modifier = Modifier.testTag("btn_open_curve")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ShowChart,
                        contentDescription = str(R.string.btn_curve),
                        tint = if (params.toneCurve.isModified) ApertureGold else TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.btn_curve),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (params.toneCurve.isModified) ApertureGold else TextPrimary
                    )
                }
            }

            if (params.hasLightEdits) {
                TextButton(onClick = viewModel::resetLight) {
                    Text(str(R.string.reset_light), color = ApertureGold)
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        ExposureSlider(
            label = str(R.string.param_exposure),
            value = params.exposure,
            valueRange = -5f..5f,
            formattedValue = formatSignedFloat(params.exposure),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(exposure = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_exposure"
        )
        ExposureSlider(
            label = str(R.string.param_contrast),
            value = params.contrast,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.contrast),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(contrast = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_contrast"
        )
        ExposureSlider(
            label = str(R.string.param_highlights),
            value = params.highlights,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.highlights),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(highlights = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_highlights"
        )
        ExposureSlider(
            label = str(R.string.param_shadows),
            value = params.shadows,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.shadows),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(shadows = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_shadows"
        )
        ExposureSlider(
            label = str(R.string.param_whites),
            value = params.whites,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.whites),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(whites = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_whites"
        )
        ExposureSlider(
            label = str(R.string.param_blacks),
            value = params.blacks,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.blacks),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(blacks = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_blacks"
        )
    }
}

@Composable
private fun ColorToolPanel(
    params: EditParams,
    eyedropperActive: Boolean,
    onOpenMix: () -> Unit,
    onOpenGrading: () -> Unit,
    viewModel: EditorViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Video order top row inside Color: B&W, Grading, Mix, Eyedropper
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { viewModel.commitImmediateChange { it.copy(isBlackAndWhite = !it.isBlackAndWhite) } },
                shape = RoundedCornerShape(10.dp),
                color = if (params.isBlackAndWhite) ApertureGold else PanelElevated,
                border = BorderStroke(1.dp, if (params.isBlackAndWhite) ApertureGold else HairlineBorder)
            ) {
                Text(
                    text = str(R.string.btn_bw),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (params.isBlackAndWhite) ObsidianBg else TextPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }

            Surface(
                onClick = onOpenGrading,
                shape = RoundedCornerShape(10.dp),
                color = if (params.colorGrading.isModified) ApertureGold.copy(alpha = 0.20f) else PanelElevated,
                border = BorderStroke(1.dp, if (params.colorGrading.isModified) ApertureGold else HairlineBorder)
            ) {
                Text(
                    text = str(R.string.btn_grading),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (params.colorGrading.isModified) ApertureGold else TextPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }

            Surface(
                onClick = onOpenMix,
                shape = RoundedCornerShape(10.dp),
                color = if (params.colorMix.isModified) ApertureGold.copy(alpha = 0.20f) else PanelElevated,
                border = BorderStroke(1.dp, if (params.colorMix.isModified) ApertureGold else HairlineBorder)
            ) {
                Text(
                    text = str(R.string.btn_mix),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (params.colorMix.isModified) ApertureGold else TextPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }

            Surface(
                onClick = viewModel::toggleEyedropper,
                shape = RoundedCornerShape(10.dp),
                color = if (eyedropperActive) ApertureGold else PanelElevated,
                border = BorderStroke(1.dp, if (eyedropperActive) ApertureGold else HairlineBorder),
                modifier = Modifier.testTag("wb_eyedropper_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Colorize,
                    contentDescription = str(R.string.wb_eyedropper),
                    tint = if (eyedropperActive) ObsidianBg else TextPrimary,
                    modifier = Modifier.padding(10.dp).size(18.dp)
                )
            }

            if (params.hasColorEdits) {
                TextButton(onClick = viewModel::resetColor) {
                    Text(str(R.string.reset_color), color = ApertureGold)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        ExposureSlider(
            label = str(R.string.param_temp),
            value = params.temperature,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.temperature),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(temperature = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            trackColors = listOf(CoolCyan, Color(0xFF9CA3AF), WarmHighlight),
            testTag = "slider_temperature"
        )
        ExposureSlider(
            label = str(R.string.param_tint),
            value = params.tint,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.tint),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(tint = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            trackColors = listOf(GreenTint, Color(0xFF9CA3AF), MagentaTint),
            testTag = "slider_tint"
        )
        ExposureSlider(
            label = str(R.string.param_vibrance),
            value = params.vibrance,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.vibrance),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(vibrance = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_vibrance"
        )
        ExposureSlider(
            label = str(R.string.param_saturation),
            value = params.saturation,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.saturation),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(saturation = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_saturation"
        )
    }
}

@Composable
private fun CropToolPanel(
    params: EditParams,
    onAutoGeometry: () -> Unit,
    onOpenGeometry: () -> Unit,
    viewModel: EditorViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Auto geometry + Geometry buttons + Rotate/Flip actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onAutoGeometry,
                shape = RoundedCornerShape(10.dp),
                color = PanelElevated,
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = ApertureGold, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.crop_auto_geometry), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }

            Surface(
                onClick = onOpenGeometry,
                shape = RoundedCornerShape(10.dp),
                color = if (params.geometry.isModified) ApertureGold.copy(alpha = 0.20f) else PanelElevated,
                border = BorderStroke(1.dp, if (params.geometry.isModified) ApertureGold else HairlineBorder),
                modifier = Modifier.testTag("btn_open_geometry")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Transform, contentDescription = null, tint = ApertureGold, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str(R.string.geometry_title), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }

            IconButton(onClick = viewModel::rotateLeft90) {
                Icon(Icons.AutoMirrored.Outlined.RotateLeft, contentDescription = str(R.string.crop_rotate_left), tint = TextPrimary)
            }
            IconButton(onClick = viewModel::rotateRight90) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = str(R.string.crop_rotate_right), tint = TextPrimary)
            }
            IconButton(onClick = viewModel::flipHorizontal) {
                Icon(Icons.Outlined.Flip, contentDescription = str(R.string.crop_flip_h), tint = if (params.flipHorizontal) ApertureGold else TextPrimary)
            }
            IconButton(onClick = viewModel::flipVertical) {
                Icon(Icons.Outlined.Refresh, contentDescription = str(R.string.crop_flip_v), tint = if (params.flipVertical) ApertureGold else TextPrimary)
            }
            if (params.hasCropEdits) {
                TextButton(onClick = viewModel::resetCrop) {
                    Text(str(R.string.crop_reset), color = ApertureGold)
                }
            }
        }

        ExposureSlider(
            label = str(R.string.crop_straighten),
            value = params.straightenDegrees,
            valueRange = -45f..45f,
            formattedValue = "${formatSignedFloat(params.straightenDegrees, decimals = 1)}°",
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(straightenDegrees = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_straighten"
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val aspectItems = listOf(
                CropAspectRatio.ORIGINAL to str(R.string.crop_aspect_original),
                CropAspectRatio.FREE to str(R.string.crop_aspect_free),
                CropAspectRatio.SQUARE_1_1 to "1:1",
                CropAspectRatio.PORTRAIT_4_5 to "4:5",
                CropAspectRatio.PORTRAIT_3_4 to "3:4",
                CropAspectRatio.LANDSCAPE_4_3 to "4:3",
                CropAspectRatio.LANDSCAPE_3_2 to "3:2",
                CropAspectRatio.PORTRAIT_2_3 to "2:3",
                CropAspectRatio.LANDSCAPE_16_9 to "16:9",
                CropAspectRatio.PORTRAIT_9_16 to "9:16"
            )
            aspectItems.forEach { (preset, label) ->
                val selected = params.aspectRatioPreset == preset
                Surface(
                    onClick = { viewModel.setAspectRatio(preset) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ApertureGold else PanelElevated,
                    border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                    modifier = Modifier.height(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) ObsidianBg else TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditSecondaryStrip(
    selected: EditSubTab,
    onSelect: (EditSubTab) -> Unit
) {
    // Exact left-to-right video order: Auto, Light, Color, Blur, Effects, Detail, Optics, Profiles
    val items = listOf(
        Triple(EditSubTab.AUTO, Icons.Outlined.AutoAwesome, str(R.string.tool_auto)),
        Triple(EditSubTab.LIGHT, Icons.Outlined.WbSunny, str(R.string.tool_light)),
        Triple(EditSubTab.COLOR, Icons.Outlined.Palette, str(R.string.tool_color)),
        Triple(EditSubTab.BLUR, Icons.Outlined.BlurOn, str(R.string.tool_blur)),
        Triple(EditSubTab.EFFECTS, Icons.Outlined.Style, str(R.string.tool_effects)),
        Triple(EditSubTab.DETAIL, Icons.Outlined.Details, str(R.string.tool_detail)),
        Triple(EditSubTab.OPTICS, Icons.Outlined.Camera, str(R.string.tool_optics)),
        Triple(EditSubTab.PROFILES, Icons.Outlined.Layers, str(R.string.tool_profiles))
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioSurface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (tab, icon, label) ->
            val isSel = selected == tab && tab != EditSubTab.AUTO
            val color = if (isSel) ApertureGold else TextSecondary
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .height(48.dp)
                    .background(
                        color = if (isSel) ApertureGold.copy(alpha = 0.14f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("subtab_${tab.name.lowercase()}")
            ) {
                Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = color
                )
            }
        }
    }
}

@Composable
private fun EditorBottomBar(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit
) {
    // Exact primary bottom bar tabs shown in video: Presets, Crop, Edit, Masking
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioSurface)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BottomToolItem(
            icon = Icons.Outlined.AutoFixHigh,
            label = str(R.string.nav_presets),
            selected = activeTab == PrimaryNavTab.PRESETS,
            onClick = { onSelectTab(PrimaryNavTab.PRESETS) },
            testTag = "tab_presets"
        )
        BottomToolItem(
            icon = Icons.Outlined.Crop,
            label = str(R.string.tool_crop),
            selected = activeTab == PrimaryNavTab.CROP,
            onClick = { onSelectTab(PrimaryNavTab.CROP) },
            testTag = "tab_crop"
        )
        BottomToolItem(
            icon = Icons.Outlined.Tune,
            label = str(R.string.nav_edit),
            selected = activeTab == PrimaryNavTab.EDIT,
            onClick = { onSelectTab(PrimaryNavTab.EDIT) },
            testTag = "tab_edit"
        )
        BottomToolItem(
            icon = Icons.Outlined.BlurCircular,
            label = str(R.string.tool_masking),
            selected = activeTab == PrimaryNavTab.MASKING,
            onClick = { onSelectTab(PrimaryNavTab.MASKING) },
            testTag = "tab_masking"
        )
    }
}

@Composable
private fun BottomToolItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    val contentColor = when {
        !enabled -> TextMuted
        selected -> ApertureGold
        else -> TextSecondary
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .height(52.dp)
            .background(
                color = if (selected) ApertureGold.copy(alpha = 0.14f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = contentColor
        )
    }
}

private fun formatSignedFloat(value: Float, decimals: Int = 2): String {
    val rounded = String.format("%.${decimals}f", value)
    return if (value > 0.005f) "+$rounded" else rounded
}

private fun formatSignedInt(value: Float): String {
    val intVal = value.roundToInt()
    return when {
        intVal > 0 -> "+$intVal"
        else -> intVal.toString()
    }
}

@Composable
private fun BlurRefineCanvasOverlay(
    quadBounds: ExposureGLRenderer.QuadBounds,
    brushSize: Float,
    brushMode: BlurRefineBrushMode,
    onBrushStart: (Float, Float) -> Unit,
    onBrushMove: (Float, Float) -> Unit,
    onBrushEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestQuad by rememberUpdatedState(quadBounds)
    var pointerPos by remember { mutableStateOf<Offset?>(null) }

    Canvas(
        modifier = modifier
            .testTag("blur_refine_canvas_overlay")
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        pointerPos = pos
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val nx = ((pos.x / w) - q.left) / max(0.01f, q.right - q.left)
                        val ny = ((pos.y / h) - q.top) / max(0.01f, q.bottom - q.top)
                        onBrushStart(nx, ny)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        pointerPos = pos
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val q = latestQuad
                        val nx = ((pos.x / w) - q.left) / max(0.01f, q.right - q.left)
                        val ny = ((pos.y / h) - q.top) / max(0.01f, q.bottom - q.top)
                        onBrushMove(nx, ny)
                    },
                    onDragEnd = {
                        pointerPos = null
                        onBrushEnd()
                    },
                    onDragCancel = {
                        pointerPos = null
                        onBrushEnd()
                    }
                )
            }
    ) {
        val pos = pointerPos ?: return@Canvas
        val imgW = (quadBounds.right - quadBounds.left) * size.width
        val imgH = (quadBounds.bottom - quadBounds.top) * size.height
        val radiusPx = (brushSize * min(imgW, imgH)).coerceAtLeast(10f)
        val ringColor = when (brushMode) {
            BlurRefineBrushMode.ADD -> ApertureGold
            BlurRefineBrushMode.ERASE -> Color.White
            BlurRefineBrushMode.FEATHER -> CoolCyan
        }
        drawCircle(
            color = ringColor,
            radius = radiusPx,
            center = pos,
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
