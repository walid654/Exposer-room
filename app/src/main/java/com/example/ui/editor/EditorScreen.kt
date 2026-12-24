package com.example.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BlurCircular
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.components.HistogramOverlay
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroAppBackground
import com.example.ui.components.RetroBackIcon
import com.example.ui.components.RetroButton
import com.example.ui.components.RetroChip
import com.example.ui.components.RetroDockItem
import com.example.ui.components.RetroPanelCard
import com.example.ui.components.RetroSlider
import com.example.ui.components.RetroThemeToggleButton
import com.example.ui.components.RetroUndoIcon
import com.example.ui.i18n.str
import com.example.ui.theme.CoolCyan
import com.example.ui.theme.GreenTint
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.MagentaTint
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.WarmHighlight
import com.example.ui.theme.retroBodyFontFamily
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit
) {
    val c = RetroTheme.colors
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val showHistogram by viewModel.showHistogram.collectAsStateWithLifecycle()
    val languageCode by viewModel.languageCode.collectAsStateWithLifecycle()
    val isDarkTheme by viewModel.isDarkTheme.collectAsStateWithLifecycle()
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

    RetroAppBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // ===== EXACT RETRO EDITOR TOP BAR: Back, Undo, After/Before, Theme, Export =====
            RetroEditorTopBar(
                canUndo = uiState.canUndo,
                compareBefore = uiState.compareBefore,
                isDarkTheme = isDarkTheme,
                onBack = onBack,
                onUndo = viewModel::undo,
                onToggleCompare = { viewModel.setCompareBefore(!uiState.compareBefore) },
                onToggleTheme = viewModel::toggleTheme,
                onExport = { viewModel.setShowExportSheet(true) }
            )

            if (uiState.isLoading || uiState.asset == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = c.accentOrange, strokeWidth = 3.dp)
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

                val photoFrameContent: @Composable (Modifier) -> Unit = { frameMod ->
                    RetroPanelCard(
                        modifier = frameMod.padding(horizontal = 10.dp, vertical = 4.dp),
                        cornerRadius = 18.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.photoBg)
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
                                                    onLongPress = { viewModel.setCompareBefore(true) },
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

                            // Zoom reset badge
                            if (zoomScale > 1.05f && !inCropBoxMode) {
                                RetroButton(
                                    onClick = {
                                        zoomScale = 1f
                                        panX = 0f
                                        panY = 0f
                                    },
                                    minHeight = 32.dp,
                                    cornerRadius = 8.dp,
                                    edgeDepth = 2.dp,
                                    contentPaddingHorizontal = 9.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        text = "${String.format("%.1f", zoomScale)}×",
                                        fontFamily = IbmPlexMonoFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        color = c.accentOrange
                                    )
                                }
                            }

                            // Live RGB + Luminance Histogram
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showHistogram && !inCropBoxMode,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                            ) {
                                HistogramOverlay(data = uiState.histogram)
                            }

                            // Eyedropper hint
                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.eyedropperActive,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.goldTop)
                                        .border(1.dp, c.goldEdge, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = str(R.string.wb_eyedropper_hint),
                                        fontFamily = retroBodyFontFamily(),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        color = c.goldInk
                                    )
                                }
                            }

                            // Depth / Blur analysis pill
                            androidx.compose.animation.AnimatedVisibility(
                                visible = uiState.isGeneratingBlurMatte && !uiState.eyedropperActive,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.photoBg.copy(alpha = 0.88f))
                                        .border(1.dp, c.accentLed.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(
                                        color = c.accentLed,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = str(R.string.blur_detecting_depth),
                                        fontFamily = retroBodyFontFamily(),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.sp,
                                        color = Color(0xFFEEE9DF)
                                    )
                                }
                            }

                            if (uiState.isDetectingAiMask) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(c.photoBg.copy(alpha = 0.72f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(color = c.accentLed, strokeWidth = 3.dp)
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = str(R.string.mask_detecting),
                                            fontFamily = retroBodyFontFamily(),
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = Color(0xFFEEE9DF)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val controlsPanelContent: @Composable (Modifier) -> Unit = { panelMod ->
                    Column(modifier = panelMod) {
                        RetroPanelCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            cornerRadius = 18.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Tool chips row when in EDIT mode (exact template order: LIGHT, COLOR, BLUR, EFFECTS, DETAIL, OPTICS + AUTO, PROFILES)
                                if (uiState.primaryTab == PrimaryNavTab.EDIT) {
                                    RetroEditToolChipsRow(
                                        selected = uiState.editSubTab,
                                        onSelect = viewModel::selectEditSubTab
                                    )
                                }

                                // Preserved secondary utility actions (Redo, Reset All, Histogram, Info, Language)
                                RetroEditorUtilityStrip(
                                    canRedo = uiState.canRedo,
                                    hasEdits = uiState.editParams.isEdited,
                                    showHistogram = showHistogram,
                                    languageCode = languageCode,
                                    onRedo = viewModel::redo,
                                    onResetAll = viewModel::resetAll,
                                    onToggleHistogram = viewModel::toggleHistogram,
                                    onShowInfo = { viewModel.setShowExifSheet(true) },
                                    onToggleLanguage = viewModel::toggleLanguage
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                ) {
                                    ToolPanelContent(
                                        uiState = uiState,
                                        params = params,
                                        viewModel = viewModel
                                    )
                                }
                            }
                        }

                        RetroEditorBottomDock(
                            activeTab = uiState.primaryTab,
                            onSelectTab = viewModel::selectPrimaryTab
                        )
                    }
                }

                if (isWide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        photoFrameContent(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        controlsPanelContent(
                            Modifier
                                .width(380.dp)
                                .fillMaxHeight()
                        )
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        photoFrameContent(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        controlsPanelContent(
                            Modifier
                                .fillMaxWidth()
                                .height(352.dp)
                        )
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
private fun RetroEditorTopBar(
    canUndo: Boolean,
    compareBefore: Boolean,
    isDarkTheme: Boolean,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onToggleCompare: () -> Unit,
    onToggleTheme: () -> Unit,
    onExport: () -> Unit
) {
    val c = RetroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        RetroButton(
            onClick = onBack,
            minHeight = 40.dp,
            cornerRadius = 10.dp,
            edgeDepth = 3.dp,
            contentPaddingHorizontal = 10.dp,
            testTag = "editor_back_button",
            contentDescription = str(R.string.back_to_library)
        ) {
            RetroBackIcon(color = c.ink, size = 18.dp)
        }

        RetroButton(
            onClick = onUndo,
            enabled = canUndo,
            minHeight = 40.dp,
            cornerRadius = 10.dp,
            edgeDepth = 3.dp,
            contentPaddingHorizontal = 10.dp,
            testTag = "editor_undo_button",
            contentDescription = str(R.string.undo)
        ) {
            RetroUndoIcon(color = if (canUndo) c.ink else c.muted.copy(alpha = 0.5f), size = 18.dp)
        }

        RetroButton(
            onClick = onToggleCompare,
            minHeight = 40.dp,
            cornerRadius = 10.dp,
            edgeDepth = 3.dp,
            topColor = if (compareBefore) c.goldTop else null,
            bottomColor = if (compareBefore) c.goldBottom else null,
            edgeColor = if (compareBefore) c.goldEdge else null,
            contentPaddingHorizontal = 10.dp,
            testTag = "compare_before_after_button"
        ) {
            Text(
                text = if (compareBefore) str(R.string.before_label) else str(R.string.after_label),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                letterSpacing = 0.7.sp,
                color = if (compareBefore) c.goldInk else c.ink,
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        RetroThemeToggleButton(
            isDark = isDarkTheme,
            onToggle = onToggleTheme,
            compact = true,
            testTag = "editor_theme_toggle"
        )

        RetroAmberButton(
            onClick = onExport,
            minHeight = 40.dp,
            cornerRadius = 10.dp,
            contentPaddingHorizontal = 12.dp,
            testTag = "editor_export_button"
        ) {
            Text(
                text = str(R.string.export_action).uppercase(),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 0.7.sp,
                color = c.amberInk,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RetroEditToolChipsRow(
    selected: EditSubTab,
    onSelect: (EditSubTab) -> Unit
) {
    // Exact template tool order first, then existing Auto & Profiles
    val items = listOf(
        EditSubTab.LIGHT to str(R.string.tool_light),
        EditSubTab.COLOR to str(R.string.tool_color),
        EditSubTab.BLUR to str(R.string.tool_blur),
        EditSubTab.EFFECTS to str(R.string.tool_effects),
        EditSubTab.DETAIL to str(R.string.tool_detail),
        EditSubTab.OPTICS to str(R.string.tool_optics),
        EditSubTab.AUTO to str(R.string.tool_auto),
        EditSubTab.PROFILES to str(R.string.tool_profiles)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (tab, label) ->
            RetroChip(
                label = label,
                selected = selected == tab && tab != EditSubTab.AUTO,
                minHeight = 36.dp,
                fontSize = 10.sp,
                horizontalPadding = 11.dp,
                testTag = "subtab_${tab.name.lowercase()}",
                onClick = { onSelect(tab) }
            )
        }
    }
}

@Composable
private fun RetroEditorUtilityStrip(
    canRedo: Boolean,
    hasEdits: Boolean,
    showHistogram: Boolean,
    languageCode: String,
    onRedo: () -> Unit,
    onResetAll: () -> Unit,
    onToggleHistogram: () -> Unit,
    onShowInfo: () -> Unit,
    onToggleLanguage: () -> Unit
) {
    val c = RetroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.inset)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.testTag("editor_redo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Redo,
                    contentDescription = str(R.string.redo),
                    tint = if (canRedo) c.ink else c.muted.copy(alpha = 0.45f),
                    modifier = Modifier.size(18.dp)
                )
            }
            if (hasEdits) {
                IconButton(
                    onClick = onResetAll,
                    modifier = Modifier.testTag("action_reset_all")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = str(R.string.reset_all),
                        tint = c.accentOrange,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleHistogram,
                modifier = Modifier.testTag("editor_histogram_toggle")
            ) {
                Icon(
                    imageVector = Icons.Outlined.BarChart,
                    contentDescription = str(R.string.histogram),
                    tint = if (showHistogram) c.accentOrange else c.muted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onShowInfo,
                modifier = Modifier.testTag("editor_info_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = str(R.string.photo_info),
                    tint = c.ink,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onToggleLanguage,
                modifier = Modifier.testTag("editor_language_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Translate,
                    contentDescription = if (languageCode == "en") "বাংলা" else "English",
                    tint = c.muted,
                    modifier = Modifier.size(18.dp)
                )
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
                            onUpdateCurveLive = { cv -> viewModel.onSliderLiveChange { it.copy(toneCurve = cv) } },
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
                        geometry = params.geometry,
                        effects = params.effects,
                        optics = params.optics,
                        onUpdateDistortionLive = { d ->
                            viewModel.onSliderLiveChange { it.copy(geometry = it.geometry.copy(distortion = d)) }
                        },
                        onUpdateVignetteLive = { v ->
                            viewModel.onSliderLiveChange { it.copy(effects = it.effects.copy(vignetteAmount = v)) }
                        },
                        onChangeFinished = viewModel::onSliderChangeFinished,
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
    val c = RetroTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        RetroSlider(
            label = str(R.string.param_exposure),
            value = params.exposure,
            valueRange = -5f..5f,
            formattedValue = formatSignedFloat(params.exposure),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(exposure = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_exposure"
        )
        RetroSlider(
            label = str(R.string.param_contrast),
            value = params.contrast,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.contrast),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(contrast = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_contrast"
        )
        RetroSlider(
            label = str(R.string.param_highlights),
            value = params.highlights,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.highlights),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(highlights = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_highlights"
        )
        RetroSlider(
            label = str(R.string.param_shadows),
            value = params.shadows,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.shadows),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(shadows = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_shadows"
        )
        RetroSlider(
            label = str(R.string.param_whites),
            value = params.whites,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.whites),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(whites = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_whites"
        )
        RetroSlider(
            label = str(R.string.param_blacks),
            value = params.blacks,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.blacks),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(blacks = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_blacks"
        )

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RetroChip(
                label = str(R.string.btn_curve),
                selected = params.toneCurve.isModified,
                minHeight = 38.dp,
                testTag = "btn_open_curve",
                onClick = onOpenCurve,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.ShowChart,
                        contentDescription = null,
                        tint = if (params.toneCurve.isModified) c.goldInk else c.ink,
                        modifier = Modifier.size(14.dp)
                    )
                }
            )
            if (params.hasLightEdits) {
                TextButton(onClick = viewModel::resetLight) {
                    Text(
                        text = str(R.string.reset_light).uppercase(),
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
private fun ColorToolPanel(
    params: EditParams,
    eyedropperActive: Boolean,
    onOpenMix: () -> Unit,
    onOpenGrading: () -> Unit,
    viewModel: EditorViewModel
) {
    val c = RetroTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        RetroSlider(
            label = str(R.string.param_temp),
            value = params.temperature,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.temperature),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(temperature = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            trackColors = listOf(CoolCyan, Color(0xFF9CA3AF), WarmHighlight),
            testTag = "slider_temperature"
        )
        RetroSlider(
            label = str(R.string.param_tint),
            value = params.tint,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.tint),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(tint = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            trackColors = listOf(GreenTint, Color(0xFF9CA3AF), MagentaTint),
            testTag = "slider_tint"
        )
        RetroSlider(
            label = str(R.string.param_vibrance),
            value = params.vibrance,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.vibrance),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(vibrance = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_vibrance"
        )
        RetroSlider(
            label = str(R.string.param_saturation),
            value = params.saturation,
            valueRange = -100f..100f,
            formattedValue = formatSignedInt(params.saturation),
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(saturation = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_saturation"
        )

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RetroChip(
                label = str(R.string.btn_bw),
                selected = params.isBlackAndWhite,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = { viewModel.commitImmediateChange { it.copy(isBlackAndWhite = !it.isBlackAndWhite) } }
            )
            RetroChip(
                label = str(R.string.btn_grading),
                selected = params.colorGrading.isModified,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = onOpenGrading
            )
            RetroChip(
                label = str(R.string.btn_mix),
                selected = params.colorMix.isModified,
                minHeight = 36.dp,
                fontSize = 10.sp,
                onClick = onOpenMix
            )
            RetroChip(
                label = "WB",
                selected = eyedropperActive,
                minHeight = 36.dp,
                fontSize = 10.sp,
                testTag = "wb_eyedropper_button",
                onClick = viewModel::toggleEyedropper,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Colorize,
                        contentDescription = str(R.string.wb_eyedropper),
                        tint = if (eyedropperActive) c.goldInk else c.ink,
                        modifier = Modifier.size(14.dp)
                    )
                }
            )
            if (params.hasColorEdits) {
                TextButton(onClick = viewModel::resetColor) {
                    Text(
                        text = str(R.string.reset_color).uppercase(),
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
private fun CropToolPanel(
    params: EditParams,
    onAutoGeometry: () -> Unit,
    onOpenGeometry: () -> Unit,
    viewModel: EditorViewModel
) {
    val c = RetroTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Exact template Crop action row: AUTO GEOMETRY, ⟲ 90°, ⟳ 90°, FLIP (+ existing Flip V / Geometry / Reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RetroAmberButton(
                onClick = onAutoGeometry,
                minHeight = 40.dp,
                contentPaddingHorizontal = 12.dp,
                testTag = "crop_auto_geometry_btn"
            ) {
                Text(
                    text = str(R.string.crop_auto_geometry).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.6.sp,
                    color = c.amberInk
                )
            }
            RetroButton(
                onClick = viewModel::rotateLeft90,
                minHeight = 40.dp,
                contentPaddingHorizontal = 12.dp,
                contentDescription = str(R.string.crop_rotate_left)
            ) {
                Text("⟲ 90°", fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = c.ink)
            }
            RetroButton(
                onClick = viewModel::rotateRight90,
                minHeight = 40.dp,
                contentPaddingHorizontal = 12.dp,
                contentDescription = str(R.string.crop_rotate_right)
            ) {
                Text("⟳ 90°", fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = c.ink)
            }
            RetroChip(
                label = "FLIP",
                selected = params.flipHorizontal,
                minHeight = 40.dp,
                fontSize = 10.sp,
                onClick = viewModel::flipHorizontal
            )
            RetroChip(
                label = "FLIP V",
                selected = params.flipVertical,
                minHeight = 40.dp,
                fontSize = 10.sp,
                onClick = viewModel::flipVertical
            )
            RetroChip(
                label = str(R.string.geometry_title),
                selected = params.geometry.isModified,
                minHeight = 40.dp,
                fontSize = 10.sp,
                testTag = "btn_open_geometry",
                onClick = onOpenGeometry
            )
            if (params.hasCropEdits) {
                TextButton(onClick = viewModel::resetCrop) {
                    Text(
                        text = str(R.string.crop_reset).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.accentOrange
                    )
                }
            }
        }

        // Aspect ratios: exact 8 from template + existing 2:3 & 9:16
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                CropAspectRatio.ORIGINAL to str(R.string.crop_aspect_original),
                CropAspectRatio.FREE to str(R.string.crop_aspect_free),
                CropAspectRatio.SQUARE_1_1 to "1:1",
                CropAspectRatio.PORTRAIT_4_5 to "4:5",
                CropAspectRatio.PORTRAIT_3_4 to "3:4",
                CropAspectRatio.LANDSCAPE_4_3 to "4:3",
                CropAspectRatio.LANDSCAPE_3_2 to "3:2",
                CropAspectRatio.LANDSCAPE_16_9 to "16:9",
                CropAspectRatio.PORTRAIT_2_3 to "2:3",
                CropAspectRatio.PORTRAIT_9_16 to "9:16"
            ).forEach { (preset, label) ->
                RetroChip(
                    label = label,
                    selected = params.aspectRatioPreset == preset,
                    minHeight = 40.dp,
                    fontSize = 11.sp,
                    onClick = { viewModel.setAspectRatio(preset) }
                )
            }
        }

        RetroSlider(
            label = str(R.string.crop_straighten),
            value = params.straightenDegrees,
            valueRange = -45f..45f,
            formattedValue = "${formatSignedFloat(params.straightenDegrees, decimals = 1)}°",
            onValueChange = { v -> viewModel.onSliderLiveChange { it.copy(straightenDegrees = v) } },
            onValueChangeFinished = viewModel::onSliderChangeFinished,
            testTag = "slider_straighten"
        )
    }
}

@Composable
private fun RetroEditorBottomDock(
    activeTab: PrimaryNavTab,
    onSelectTab: (PrimaryNavTab) -> Unit
) {
    val c = RetroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.dock)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RetroDockItem(
            label = str(R.string.nav_presets),
            selected = activeTab == PrimaryNavTab.PRESETS,
            onClick = { onSelectTab(PrimaryNavTab.PRESETS) },
            testTag = "tab_presets",
            modifier = Modifier.weight(1f)
        ) { tint ->
            Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        RetroDockItem(
            label = str(R.string.tool_crop),
            selected = activeTab == PrimaryNavTab.CROP,
            onClick = { onSelectTab(PrimaryNavTab.CROP) },
            testTag = "tab_crop",
            modifier = Modifier.weight(1f)
        ) { tint ->
            Icon(Icons.Outlined.Crop, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        RetroDockItem(
            label = str(R.string.nav_edit),
            selected = activeTab == PrimaryNavTab.EDIT,
            onClick = { onSelectTab(PrimaryNavTab.EDIT) },
            testTag = "tab_edit",
            modifier = Modifier.weight(1f)
        ) { tint ->
            Icon(Icons.Outlined.Tune, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        RetroDockItem(
            label = "MASK",
            selected = activeTab == PrimaryNavTab.MASKING,
            onClick = { onSelectTab(PrimaryNavTab.MASKING) },
            testTag = "tab_masking",
            modifier = Modifier.weight(1f)
        ) { tint ->
            Icon(Icons.Outlined.BlurCircular, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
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
            BlurRefineBrushMode.ADD -> Color(0xFFF5901E)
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
