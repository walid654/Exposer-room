package com.example.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.PreferencesRepository
import com.example.data.repository.PhotoRepository
import com.example.domain.model.BlurDebugView
import com.example.domain.model.BlurParams
import com.example.domain.model.BlurRefineBrushMode
import com.example.domain.model.BlurRefineStroke
import com.example.domain.model.BokehShape
import com.example.domain.model.BrushPoint
import com.example.domain.model.BrushStroke
import com.example.domain.model.CropAspectRatio
import com.example.domain.model.EditMask
import com.example.domain.model.EditParams
import com.example.domain.model.ExportConfig
import com.example.domain.model.GeometryParams
import com.example.domain.model.MaskAdjustments
import com.example.domain.model.MaskCombineOp
import com.example.domain.model.MaskComponent
import com.example.domain.model.MaskToolType
import com.example.domain.model.PhotoAsset
import com.example.domain.model.ProfileId
import com.example.domain.model.ToneCurveParams
import com.example.engine.AutoEnhanceEngine
import com.example.engine.ExportEngine
import com.example.engine.HistogramCalculator
import com.example.engine.HistogramData
import com.example.engine.masking.BlurFallbackReason
import com.example.engine.masking.BlurMatteRefiner
import com.example.engine.masking.MaskRasterizer
import com.example.engine.masking.SubjectSegmentationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class PrimaryNavTab {
    PRESETS,
    CROP,
    EDIT,
    MASKING
}

enum class EditSubTab {
    AUTO,
    LIGHT,
    COLOR,
    BLUR,
    EFFECTS,
    DETAIL,
    OPTICS,
    PROFILES
}

enum class ColorSubMode {
    MAIN,
    MIX,
    GRADING
}

enum class MaskPanelMode {
    ADJUST,
    TOOL
}

sealed interface ExportStatus {
    data object Idle : ExportStatus
    data object Exporting : ExportStatus
    data class SavedToGallery(val uri: Uri) : ExportStatus
    data class ReadyToShare(val uri: Uri) : ExportStatus
    data class Error(val message: String) : ExportStatus
}

enum class BlurStatusNotice {
    ONLINE_CLOUDFLARE_WITH_DEPTH,
    ON_DEVICE_WITH_DEPTH,
    FALLBACK_OFFLINE,
    FALLBACK_LIMIT_9422,
    FALLBACK_NOT_CONFIGURED,
    FALLBACK_CONSENT_DECLINED,
    FALLBACK_ONLINE_ERROR,
    DEPTH_OFFLINE_UNAVAILABLE
}

data class EditorUiState(
    val isLoading: Boolean = true,
    val asset: PhotoAsset? = null,
    val proxyBitmap: Bitmap? = null,
    val editParams: EditParams = EditParams(),
    val primaryTab: PrimaryNavTab = PrimaryNavTab.EDIT,
    val editSubTab: EditSubTab = EditSubTab.LIGHT,
    val inCurveMode: Boolean = false,
    val colorSubMode: ColorSubMode = ColorSubMode.MAIN,
    val inGeometryMode: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val compareBefore: Boolean = false,
    val eyedropperActive: Boolean = false,
    val histogram: HistogramData? = null,
    val showExifSheet: Boolean = false,
    val showExportSheet: Boolean = false,
    val exportStatus: ExportStatus = ExportStatus.Idle,

    // Hair-safe Lens Blur matte & depth state
    val baseBlurMatteBitmap: Bitmap? = null,
    val blurMatteBitmap: Bitmap? = null,
    val isGeneratingBlurMatte: Boolean = false,
    val blurStatusNotice: BlurStatusNotice? = null,
    val blurDebugView: BlurDebugView = BlurDebugView.FINAL,
    val blurZoomRightEdge: Boolean = false,
    val blurRefineActive: Boolean = false,
    val blurRefineBrushMode: BlurRefineBrushMode = BlurRefineBrushMode.ADD,
    val blurRefineBrushSize: Float = 0.06f,
    val blurRefineBrushFeather: Float = 0.50f,
    val showOnlineBlurConsentDialog: Boolean = false,
    val showWorkerSetupDialog: Boolean = false,

    // Masking state
    val packedMasks: MaskRasterizer.PackedMasks? = null,
    val selectedMaskId: String? = null,
    val selectedComponentId: String? = null,
    val showMaskOverlay: Boolean = true,
    val maskPanelMode: MaskPanelMode = MaskPanelMode.ADJUST,
    val showCreateMaskSheet: Boolean = false,
    val pendingCombineOp: MaskCombineOp = MaskCombineOp.ADD,
    val isCreatingMaskComponentForExisting: Boolean = false,
    val isDetectingAiMask: Boolean = false,
    val brushSize: Float = 0.07f,
    val brushFeather: Float = 0.55f,
    val brushFlow: Float = 1.0f,
    val brushIsEraser: Boolean = false
) {
    val selectedMask: EditMask?
        get() = editParams.masks.firstOrNull { it.id == selectedMaskId } ?: editParams.masks.firstOrNull()

    val selectedMaskIndex: Int
        get() {
            val idx = editParams.masks.indexOfFirst { it.id == (selectedMask?.id) }
            return if (idx >= 0) idx else -1
        }

    val selectedComponent: MaskComponent?
        get() {
            val mask = selectedMask ?: return null
            return mask.components.firstOrNull { it.id == selectedComponentId } ?: mask.components.lastOrNull()
        }
}

class EditorViewModel(
    private val photoId: String,
    private val photoRepository: PhotoRepository,
    private val preferencesRepository: PreferencesRepository,
    private val exportEngine: ExportEngine,
    private val segmentationEngine: SubjectSegmentationEngine
) : ViewModel() {

    val showHistogram: StateFlow<Boolean> = preferencesRepository.showHistogramFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = true
    )

    val languageCode: StateFlow<String> = preferencesRepository.languageFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "en"
    )

    val isDarkTheme: StateFlow<Boolean> = preferencesRepository.isDarkThemeFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val cloudflareWorkerUrl: StateFlow<String> = preferencesRepository.cloudflareWorkerUrlFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ""
    )

    val onlineBlurConsent: StateFlow<Boolean?> = preferencesRepository.onlineBlurConsentFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private var histogramSampleBitmap: Bitmap? = null
    private val maskRasterizer = MaskRasterizer()
    private val undoStack = ArrayDeque<EditParams>()
    private val redoStack = ArrayDeque<EditParams>()
    private var dragStartSnapshot: EditParams? = null
    private var activeBrushPoints = mutableListOf<BrushPoint>()
    private var activeBlurRefinePoints = mutableListOf<BrushPoint>()
    private var strokeStartRefineBitmap: Bitmap? = null
    private var workingRefineBitmap: Bitmap? = null

    private var persistJob: Job? = null
    private var histogramJob: Job? = null
    private var maskRasterJob: Job? = null
    private var blurRefineSyncJob: Job? = null

    init {
        loadPhoto()
    }

    private fun loadPhoto() {
        viewModelScope.launch {
            val asset = photoRepository.getPhoto(photoId)
            if (asset == null) {
                _uiState.value = _uiState.value.copy(isLoading = false)
                return@launch
            }

            val proxy = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(asset.proxyFilePath)
            }
            val savedBlurMatte = withContext(Dispatchers.IO) {
                asset.editParams.blur.cachedSubjectMaskPath?.let { path ->
                    if (path.contains("_blur_matte_v2") && File(path).exists()) BitmapFactory.decodeFile(path) else null
                }
            }
            val refinedBlurMatte = withContext(Dispatchers.Default) {
                if (savedBlurMatte != null && asset.editParams.blur.refineStrokes.isNotEmpty()) {
                    BlurMatteRefiner.applyRefineStrokes(
                        baseGuide = savedBlurMatte,
                        strokes = asset.editParams.blur.refineStrokes,
                        focalDepth = asset.editParams.blur.focalDepth
                    )
                } else {
                    savedBlurMatte
                }
            }
            val sample = withContext(Dispatchers.Default) {
                proxy?.let {
                    val scale = 160f / max(1, max(it.width, it.height))
                    val sw = max(1, (it.width * scale).roundToInt())
                    val sh = max(1, (it.height * scale).roundToInt())
                    Bitmap.createScaledBitmap(it, sw, sh, true)
                }
            }
            histogramSampleBitmap = sample

            val firstMask = asset.editParams.masks.firstOrNull()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                asset = asset,
                proxyBitmap = proxy,
                baseBlurMatteBitmap = savedBlurMatte,
                blurMatteBitmap = refinedBlurMatte,
                editParams = asset.editParams,
                selectedMaskId = firstMask?.id,
                selectedComponentId = firstMask?.components?.lastOrNull()?.id
            )
            recomputeHistogram(asset.editParams)
            recomputePackedMasks(asset.editParams, immediate = true)
            if (asset.editParams.blur.isModified && refinedBlurMatte == null && proxy != null) {
                ensurePortraitBlurMatte(forceRegenerate = true)
            }
        }
    }

    fun selectPrimaryTab(tab: PrimaryNavTab) {
        val current = _uiState.value
        val openSheet = tab == PrimaryNavTab.MASKING && current.editParams.masks.isEmpty()
        val stayInBlur = tab == PrimaryNavTab.EDIT && current.editSubTab == EditSubTab.BLUR
        _uiState.value = current.copy(
            primaryTab = tab,
            eyedropperActive = false,
            inCurveMode = false,
            colorSubMode = ColorSubMode.MAIN,
            inGeometryMode = false,
            blurDebugView = if (stayInBlur) current.blurDebugView else BlurDebugView.FINAL,
            blurZoomRightEdge = if (stayInBlur) current.blurZoomRightEdge else false,
            blurRefineActive = if (stayInBlur) current.blurRefineActive else false,
            showCreateMaskSheet = openSheet,
            isCreatingMaskComponentForExisting = false,
            pendingCombineOp = MaskCombineOp.ADD
        )
    }

    fun selectEditSubTab(subTab: EditSubTab) {
        if (subTab == EditSubTab.AUTO) {
            runAutoEnhance()
            return
        }
        val stayInBlur = subTab == EditSubTab.BLUR
        _uiState.value = _uiState.value.copy(
            primaryTab = PrimaryNavTab.EDIT,
            editSubTab = subTab,
            eyedropperActive = false,
            inCurveMode = false,
            colorSubMode = ColorSubMode.MAIN,
            blurDebugView = if (stayInBlur) _uiState.value.blurDebugView else BlurDebugView.FINAL,
            blurZoomRightEdge = if (stayInBlur) _uiState.value.blurZoomRightEdge else false,
            blurRefineActive = if (stayInBlur) _uiState.value.blurRefineActive else false
        )
        if (stayInBlur) {
            ensurePortraitBlurMatte()
        }
    }

    fun setInCurveMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(inCurveMode = enabled, eyedropperActive = false)
    }

    fun setColorSubMode(mode: ColorSubMode) {
        _uiState.value = _uiState.value.copy(colorSubMode = mode, eyedropperActive = false)
    }

    fun setInGeometryMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(inGeometryMode = enabled)
    }

    fun runAutoEnhance() {
        val proxy = _uiState.value.proxyBitmap ?: return
        viewModelScope.launch {
            val autoParams = AutoEnhanceEngine.computeAutoTone(proxy, _uiState.value.editParams)
            commitImmediateChange { autoParams }
            _uiState.value = _uiState.value.copy(
                primaryTab = PrimaryNavTab.EDIT,
                editSubTab = EditSubTab.LIGHT,
                inCurveMode = false
            )
        }
    }

    fun runAutoGeometry() {
        val proxy = _uiState.value.proxyBitmap ?: return
        viewModelScope.launch {
            val autoParams = AutoEnhanceEngine.computeAutoGeometry(proxy, _uiState.value.editParams)
            commitImmediateChange { autoParams }
        }
    }

    fun ensurePortraitBlurMatte(forceRegenerate: Boolean = false) {
        val state = _uiState.value
        val proxy = state.proxyBitmap ?: return
        if (state.isGeneratingBlurMatte) return
        if (!forceRegenerate && state.blurMatteBitmap != null) return

        viewModelScope.launch {
            val savedPath = state.editParams.blur.cachedSubjectMaskPath
            if (!forceRegenerate && savedPath != null && savedPath.contains("_blur_matte_v2") && File(savedPath).exists()) {
                val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(savedPath) }
                if (bmp != null) {
                    val refined = withContext(Dispatchers.Default) {
                        BlurMatteRefiner.applyRefineStrokes(
                            baseGuide = bmp,
                            strokes = state.editParams.blur.refineStrokes,
                            focalDepth = state.editParams.blur.focalDepth
                        )
                    }
                    val notice = when {
                        state.editParams.blur.matteSource == "cloudflare" -> BlurStatusNotice.ONLINE_CLOUDFLARE_WITH_DEPTH
                        state.editParams.blur.hasDepthMap -> BlurStatusNotice.ON_DEVICE_WITH_DEPTH
                        else -> null
                    }
                    _uiState.value = _uiState.value.copy(
                        baseBlurMatteBitmap = bmp,
                        blurMatteBitmap = refined,
                        blurStatusNotice = notice
                    )
                    return@launch
                }
            }

            val consent = preferencesRepository.onlineBlurConsentFlow.first()
            val workerUrl = preferencesRepository.cloudflareWorkerUrlFlow.first()
            val wantsOnline = _uiState.value.editParams.blur.useOnlineAi

            // Ask user permission before any upload when online & consent is undecided
            if (wantsOnline && consent == null && !forceRegenerate) {
                _uiState.value = _uiState.value.copy(showOnlineBlurConsentDialog = true)
                return@launch
            }
            if (wantsOnline && consent == null && forceRegenerate) {
                _uiState.value = _uiState.value.copy(showOnlineBlurConsentDialog = true)
                return@launch
            }

            runBlurMatteGeneration(
                proxy = proxy,
                useOnlineAi = wantsOnline,
                consentGranted = consent,
                workerUrl = workerUrl
            )
        }
    }

    private suspend fun runBlurMatteGeneration(
        proxy: Bitmap,
        useOnlineAi: Boolean,
        consentGranted: Boolean?,
        workerUrl: String
    ) {
        _uiState.value = _uiState.value.copy(isGeneratingBlurMatte = true)
        val result = segmentationEngine.generateLensBlurGuide(
            photoId = photoId,
            proxyBitmap = proxy,
            useOnlineAi = useOnlineAi,
            consentGranted = consentGranted,
            workerUrl = workerUrl
        )
        val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(result.maskFilePath) }
        val prevBlur = _uiState.value.editParams.blur
        val refined = if (bmp != null) {
            withContext(Dispatchers.Default) {
                BlurMatteRefiner.applyRefineStrokes(
                    baseGuide = bmp,
                    strokes = prevBlur.refineStrokes,
                    focalDepth = result.focalDepth
                )
            }
        } else null
        val updated = _uiState.value.editParams.copy(
            blur = prevBlur.copy(
                cachedSubjectMaskPath = result.maskFilePath,
                focalDepth = result.focalDepth,
                hasDepthMap = result.hasDepthMap,
                matteSource = result.matteSource
            )
        )
        val notice = when {
            result.fallbackReason == BlurFallbackReason.LIMIT_9422 -> BlurStatusNotice.FALLBACK_LIMIT_9422
            result.fallbackReason == BlurFallbackReason.OFFLINE -> BlurStatusNotice.FALLBACK_OFFLINE
            result.fallbackReason == BlurFallbackReason.NOT_CONFIGURED -> BlurStatusNotice.FALLBACK_NOT_CONFIGURED
            result.fallbackReason == BlurFallbackReason.CONSENT_DECLINED -> BlurStatusNotice.FALLBACK_CONSENT_DECLINED
            result.fallbackReason == BlurFallbackReason.ONLINE_ERROR -> BlurStatusNotice.FALLBACK_ONLINE_ERROR
            result.depthUnavailableOffline -> BlurStatusNotice.DEPTH_OFFLINE_UNAVAILABLE
            result.matteSource == "cloudflare" -> BlurStatusNotice.ONLINE_CLOUDFLARE_WITH_DEPTH
            result.hasDepthMap -> BlurStatusNotice.ON_DEVICE_WITH_DEPTH
            else -> null
        }

        _uiState.value = _uiState.value.copy(
            isGeneratingBlurMatte = false,
            baseBlurMatteBitmap = bmp,
            blurMatteBitmap = refined,
            editParams = updated,
            blurStatusNotice = notice
        )
        schedulePersist(updated)
    }

    fun grantOnlineBlurConsent() {
        val proxy = _uiState.value.proxyBitmap ?: return
        viewModelScope.launch {
            preferencesRepository.setOnlineBlurConsent(true)
            val updated = _uiState.value.editParams.copy(
                blur = _uiState.value.editParams.blur.copy(useOnlineAi = true)
            )
            _uiState.value = _uiState.value.copy(
                showOnlineBlurConsentDialog = false,
                editParams = updated
            )
            val url = preferencesRepository.cloudflareWorkerUrlFlow.first()
            if (url.isBlank()) {
                _uiState.value = _uiState.value.copy(showWorkerSetupDialog = true)
            } else {
                runBlurMatteGeneration(proxy, useOnlineAi = true, consentGranted = true, workerUrl = url)
            }
        }
    }

    fun declineOnlineBlurConsent() {
        val proxy = _uiState.value.proxyBitmap ?: return
        viewModelScope.launch {
            preferencesRepository.setOnlineBlurConsent(false)
            val updated = _uiState.value.editParams.copy(
                blur = _uiState.value.editParams.blur.copy(useOnlineAi = false)
            )
            _uiState.value = _uiState.value.copy(
                showOnlineBlurConsentDialog = false,
                showWorkerSetupDialog = false,
                editParams = updated
            )
            runBlurMatteGeneration(proxy, useOnlineAi = false, consentGranted = false, workerUrl = "")
        }
    }

    fun toggleOnlineAiBlur(enabled: Boolean) {
        val proxy = _uiState.value.proxyBitmap ?: return
        viewModelScope.launch {
            val updated = _uiState.value.editParams.copy(
                blur = _uiState.value.editParams.blur.copy(useOnlineAi = enabled)
            )
            _uiState.value = _uiState.value.copy(editParams = updated)
            schedulePersist(updated)

            if (enabled) {
                val consent = preferencesRepository.onlineBlurConsentFlow.first()
                if (consent != true) {
                    _uiState.value = _uiState.value.copy(showOnlineBlurConsentDialog = true)
                    return@launch
                }
                val url = preferencesRepository.cloudflareWorkerUrlFlow.first()
                if (url.isBlank()) {
                    _uiState.value = _uiState.value.copy(showWorkerSetupDialog = true)
                    return@launch
                }
                runBlurMatteGeneration(proxy, useOnlineAi = true, consentGranted = true, workerUrl = url)
            } else {
                runBlurMatteGeneration(proxy, useOnlineAi = false, consentGranted = false, workerUrl = "")
            }
        }
    }

    fun openWorkerSetupDialog() {
        _uiState.value = _uiState.value.copy(showWorkerSetupDialog = true)
    }

    fun dismissWorkerSetupDialog() {
        _uiState.value = _uiState.value.copy(showWorkerSetupDialog = false)
    }

    fun saveWorkerUrlAndAnalyze(url: String) {
        val clean = url.trim().trimEnd('/')
        val proxy = _uiState.value.proxyBitmap
        viewModelScope.launch {
            preferencesRepository.setCloudflareWorkerUrl(clean)
            if (clean.isNotBlank()) {
                preferencesRepository.setOnlineBlurConsent(true)
            }
            val updated = _uiState.value.editParams.copy(
                blur = _uiState.value.editParams.blur.copy(useOnlineAi = clean.isNotBlank())
            )
            _uiState.value = _uiState.value.copy(
                showWorkerSetupDialog = false,
                editParams = updated
            )
            if (proxy != null) {
                runBlurMatteGeneration(
                    proxy = proxy,
                    useOnlineAi = clean.isNotBlank(),
                    consentGranted = clean.isNotBlank(),
                    workerUrl = clean
                )
            }
        }
    }

    fun refreshBlurMatte() {
        ensurePortraitBlurMatte(forceRegenerate = true)
    }

    fun onBlurAmountLive(amount: Float) {
        val state = _uiState.value
        if (state.blurMatteBitmap == null && !state.showOnlineBlurConsentDialog && !state.showWorkerSetupDialog) {
            ensurePortraitBlurMatte()
        }
        onSliderLiveChange { it.copy(blur = it.blur.copy(amount = amount)) }
    }

    fun selectBokehShape(shape: BokehShape) {
        ensurePortraitBlurMatte()
        commitImmediateChange { it.copy(blur = it.blur.copy(bokehShape = shape)) }
    }

    fun selectBlurDebugView(debugView: BlurDebugView) {
        ensurePortraitBlurMatte()
        _uiState.value = _uiState.value.copy(blurDebugView = debugView)
    }

    fun toggleBlurZoomRightEdge() {
        _uiState.value = _uiState.value.copy(blurZoomRightEdge = !_uiState.value.blurZoomRightEdge)
    }

    fun toggleBlurRefineEdge() {
        ensurePortraitBlurMatte()
        _uiState.value = _uiState.value.copy(blurRefineActive = !_uiState.value.blurRefineActive)
    }

    fun setBlurRefineMode(mode: BlurRefineBrushMode) {
        _uiState.value = _uiState.value.copy(blurRefineBrushMode = mode)
    }

    fun setBlurRefineSize(size: Float) {
        _uiState.value = _uiState.value.copy(blurRefineBrushSize = size.coerceIn(0.015f, 0.18f))
    }

    fun setBlurRefineFeather(feather: Float) {
        _uiState.value = _uiState.value.copy(blurRefineBrushFeather = feather.coerceIn(0.05f, 1f))
    }

    fun clearBlurRefineStrokes() {
        commitImmediateChange {
            it.copy(blur = it.blur.copy(refineStrokes = emptyList()))
        }
    }

    fun startBlurRefineStroke(viewportNormX: Float, viewportNormY: Float) {
        val state = _uiState.value
        val curBmp = state.blurMatteBitmap ?: return
        if (dragStartSnapshot == null) {
            dragStartSnapshot = state.editParams
        }
        val (ox, oy) = viewportToOrientedImageNorm(viewportNormX, viewportNormY)
        val pt = BrushPoint(ox, oy)
        activeBlurRefinePoints = mutableListOf(pt)

        val startSnap = curBmp.copy(Bitmap.Config.ARGB_8888, false)
        strokeStartRefineBitmap = startSnap
        workingRefineBitmap = curBmp.copy(Bitmap.Config.ARGB_8888, true)
        val work = workingRefineBitmap ?: return
        if (state.blurRefineBrushMode == BlurRefineBrushMode.FEATHER) {
            BlurMatteRefiner.applyStrokeFromStartInPlace(
                startSnapshot = startSnap,
                destBitmap = work,
                points = activeBlurRefinePoints,
                mode = state.blurRefineBrushMode,
                size = state.blurRefineBrushSize,
                feather = state.blurRefineBrushFeather,
                focalDepth = state.editParams.blur.focalDepth
            )
        } else {
            BlurMatteRefiner.applyStrokeSegmentInPlace(
                bitmap = work,
                prevPoint = null,
                newPoint = pt,
                mode = state.blurRefineBrushMode,
                size = state.blurRefineBrushSize,
                feather = state.blurRefineBrushFeather,
                focalDepth = state.editParams.blur.focalDepth
            )
        }
        _uiState.value = _uiState.value.copy(blurMatteBitmap = work.copy(Bitmap.Config.ARGB_8888, false))
    }

    fun appendBlurRefinePoint(viewportNormX: Float, viewportNormY: Float) {
        val state = _uiState.value
        val work = workingRefineBitmap ?: return
        if (activeBlurRefinePoints.isEmpty()) return
        val prev = activeBlurRefinePoints.last()
        val (ox, oy) = viewportToOrientedImageNorm(viewportNormX, viewportNormY)
        val pt = BrushPoint(ox, oy)
        activeBlurRefinePoints.add(pt)

        if (state.blurRefineBrushMode == BlurRefineBrushMode.FEATHER) {
            val startSnap = strokeStartRefineBitmap ?: return
            BlurMatteRefiner.applyStrokeFromStartInPlace(
                startSnapshot = startSnap,
                destBitmap = work,
                points = activeBlurRefinePoints,
                mode = state.blurRefineBrushMode,
                size = state.blurRefineBrushSize,
                feather = state.blurRefineBrushFeather,
                focalDepth = state.editParams.blur.focalDepth
            )
        } else {
            BlurMatteRefiner.applyStrokeSegmentInPlace(
                bitmap = work,
                prevPoint = prev,
                newPoint = pt,
                mode = state.blurRefineBrushMode,
                size = state.blurRefineBrushSize,
                feather = state.blurRefineBrushFeather,
                focalDepth = state.editParams.blur.focalDepth
            )
        }
        _uiState.value = _uiState.value.copy(blurMatteBitmap = work.copy(Bitmap.Config.ARGB_8888, false))
    }

    fun endBlurRefineStroke() {
        val state = _uiState.value
        val points = activeBlurRefinePoints.toList()
        activeBlurRefinePoints.clear()
        strokeStartRefineBitmap = null
        workingRefineBitmap = null
        if (points.isEmpty()) {
            dragStartSnapshot = null
            return
        }
        val stroke = BlurRefineStroke(
            points = points,
            mode = state.blurRefineBrushMode,
            size = state.blurRefineBrushSize,
            feather = state.blurRefineBrushFeather
        )
        val next = state.editParams.copy(
            blur = state.editParams.blur.copy(
                refineStrokes = state.editParams.blur.refineStrokes + stroke
            )
        )
        applyParams(next, masksChanged = false, syncBlurRefine = false)
        onSliderChangeFinished()
    }

    fun toggleBlurFocusTarget() {
        ensurePortraitBlurMatte()
        commitImmediateChange { it.copy(blur = it.blur.copy(focusSubject = !it.blur.focusSubject)) }
    }

    fun resetBlur() {
        _uiState.value = _uiState.value.copy(
            blurDebugView = BlurDebugView.FINAL,
            blurZoomRightEdge = false,
            blurRefineActive = false
        )
        commitImmediateChange {
            it.copy(
                blur = BlurParams(
                    cachedSubjectMaskPath = it.blur.cachedSubjectMaskPath,
                    focalDepth = it.blur.focalDepth,
                    hasDepthMap = it.blur.hasDepthMap,
                    useOnlineAi = it.blur.useOnlineAi,
                    matteSource = it.blur.matteSource
                )
            )
        }
    }

    fun applyPreset(preset: EditParams) {
        commitImmediateChange { cur ->
            preset.copy(
                cropLeft = cur.cropLeft,
                cropTop = cur.cropTop,
                cropRight = cur.cropRight,
                cropBottom = cur.cropBottom,
                rotationDegrees90 = cur.rotationDegrees90,
                straightenDegrees = cur.straightenDegrees,
                flipHorizontal = cur.flipHorizontal,
                flipVertical = cur.flipVertical,
                aspectRatioPreset = cur.aspectRatioPreset,
                geometry = cur.geometry,
                blur = cur.blur,
                masks = cur.masks
            )
        }
    }

    fun resetGeometry() {
        commitImmediateChange { it.copy(geometry = GeometryParams()) }
    }

    fun resetCurve() {
        commitImmediateChange { it.copy(toneCurve = ToneCurveParams()) }
    }

    fun resetColorMix() {
        commitImmediateChange { it.copy(colorMix = com.example.domain.model.ColorMixParams()) }
    }

    fun resetColorGrading() {
        commitImmediateChange { it.copy(colorGrading = com.example.domain.model.ColorGradingParams()) }
    }

    fun resetEffects() {
        commitImmediateChange { it.copy(effects = com.example.domain.model.EffectsParams()) }
    }

    fun resetDetail() {
        commitImmediateChange { it.copy(detail = com.example.domain.model.DetailParams()) }
    }

    fun selectProfile(profileId: ProfileId) {
        commitImmediateChange {
            it.copy(profile = it.profile.copy(profileId = profileId))
        }
    }

    fun setCompareBefore(comparing: Boolean) {
        _uiState.value = _uiState.value.copy(compareBefore = comparing)
    }

    fun toggleHistogram() {
        viewModelScope.launch {
            preferencesRepository.setShowHistogram(!showHistogram.value)
        }
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            val next = if (languageCode.value == "en") "bn" else "en"
            preferencesRepository.setLanguage(next)
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            preferencesRepository.setDarkTheme(!isDarkTheme.value)
        }
    }

    fun toggleEyedropper() {
        _uiState.value = _uiState.value.copy(
            eyedropperActive = !_uiState.value.eyedropperActive
        )
    }

    fun applyEyedropperAt(normX: Float, normY: Float) {
        val rgb = sampleProxyRgbAt(normX, normY) ?: return
        val (temp, tint) = HistogramCalculator.computeWhiteBalanceFromRgb(rgb[0], rgb[1], rgb[2])
        commitImmediateChange {
            it.copy(temperature = temp, tint = tint)
        }
        _uiState.value = _uiState.value.copy(eyedropperActive = false)
    }

    /**
     * Maps normalized cropped viewport coordinate -> oriented proxy coordinate [0..1]
     */
    fun viewportToOrientedImageNorm(normX: Float, normY: Float): Pair<Float, Float> {
        val params = _uiState.value.editParams
        val cx = (params.cropLeft + normX * (params.cropRight - params.cropLeft)).coerceIn(0f, 1f)
        val cy = (params.cropTop + normY * (params.cropBottom - params.cropTop)).coerceIn(0f, 1f)

        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        var rx = cx - 0.5f
        var ry = cy - 0.5f
        if (params.flipHorizontal) rx = -rx
        if (params.flipVertical) ry = -ry
        return when (normRot) {
            90 -> Pair((ry + 0.5f).coerceIn(0f, 1f), (-rx + 0.5f).coerceIn(0f, 1f))
            180 -> Pair((-rx + 0.5f).coerceIn(0f, 1f), (-ry + 0.5f).coerceIn(0f, 1f))
            270 -> Pair((-ry + 0.5f).coerceIn(0f, 1f), (rx + 0.5f).coerceIn(0f, 1f))
            else -> Pair((rx + 0.5f).coerceIn(0f, 1f), (ry + 0.5f).coerceIn(0f, 1f))
        }
    }

    fun orientedImageToViewportNorm(imgX: Float, imgY: Float): Pair<Float, Float> {
        val params = _uiState.value.editParams
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val dx = imgX - 0.5f
        val dy = imgY - 0.5f
        var rx: Float
        var ry: Float
        when (normRot) {
            90 -> { rx = -dy; ry = dx }
            180 -> { rx = -dx; ry = -dy }
            270 -> { rx = dy; ry = -dx }
            else -> { rx = dx; ry = dy }
        }
        if (params.flipHorizontal) rx = -rx
        if (params.flipVertical) ry = -ry
        val cx = rx + 0.5f
        val cy = ry + 0.5f
        val cw = max(0.01f, params.cropRight - params.cropLeft)
        val ch = max(0.01f, params.cropBottom - params.cropTop)
        return Pair((cx - params.cropLeft) / cw, (cy - params.cropTop) / ch)
    }

    private fun sampleProxyRgbAt(normX: Float, normY: Float): IntArray? {
        val proxy = _uiState.value.proxyBitmap ?: return null
        val (ox, oy) = viewportToOrientedImageNorm(normX, normY)
        val pxX = (ox * (proxy.width - 1)).roundToInt().coerceIn(0, proxy.width - 1)
        val pxY = (oy * (proxy.height - 1)).roundToInt().coerceIn(0, proxy.height - 1)

        var rSum = 0
        var gSum = 0
        var bSum = 0
        var count = 0
        for (dy in -2..2) {
            for (dx in -2..2) {
                val sx = (pxX + dx).coerceIn(0, proxy.width - 1)
                val sy = (pxY + dy).coerceIn(0, proxy.height - 1)
                val pixel = proxy.getPixel(sx, sy)
                rSum += Color.red(pixel)
                gSum += Color.green(pixel)
                bSum += Color.blue(pixel)
                count++
            }
        }
        return intArrayOf(rSum / count, gSum / count, bSum / count)
    }

    // ==================== MASKING ACTIONS ====================

    fun openCreateNewMaskSheet() {
        if (_uiState.value.editParams.masks.size >= 6) return
        _uiState.value = _uiState.value.copy(
            showCreateMaskSheet = true,
            isCreatingMaskComponentForExisting = false,
            pendingCombineOp = MaskCombineOp.ADD
        )
    }

    fun openAddSubtractMaskSheet(op: MaskCombineOp) {
        if (_uiState.value.selectedMask == null) return
        _uiState.value = _uiState.value.copy(
            showCreateMaskSheet = true,
            isCreatingMaskComponentForExisting = true,
            pendingCombineOp = op
        )
    }

    fun dismissCreateMaskSheet() {
        _uiState.value = _uiState.value.copy(showCreateMaskSheet = false)
    }

    fun selectMask(maskId: String) {
        val mask = _uiState.value.editParams.masks.firstOrNull { it.id == maskId }
        _uiState.value = _uiState.value.copy(
            selectedMaskId = maskId,
            selectedComponentId = mask?.components?.lastOrNull()?.id
        )
    }

    fun selectMaskComponent(compId: String) {
        _uiState.value = _uiState.value.copy(
            selectedComponentId = compId,
            maskPanelMode = MaskPanelMode.TOOL
        )
    }

    fun setMaskPanelMode(mode: MaskPanelMode) {
        _uiState.value = _uiState.value.copy(maskPanelMode = mode)
    }

    fun toggleMaskOverlay() {
        _uiState.value = _uiState.value.copy(showMaskOverlay = !_uiState.value.showMaskOverlay)
    }

    fun createMaskWithTool(type: MaskToolType, defaultTitle: String) {
        val state = _uiState.value
        val addToExisting = state.isCreatingMaskComponentForExisting && state.selectedMask != null
        val combineOp = if (addToExisting) state.pendingCombineOp else MaskCombineOp.ADD
        val proxy = state.proxyBitmap

        _uiState.value = state.copy(showCreateMaskSheet = false)

        val compId = UUID.randomUUID().toString()
        val isAi = type == MaskToolType.PEOPLE ||
            type == MaskToolType.SELECT_SUBJECT ||
            type == MaskToolType.SELECT_SKY ||
            type == MaskToolType.SELECT_BACKGROUND

        if (isAi && proxy != null) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isDetectingAiMask = true)
                val path = segmentationEngine.generateAndSaveMask(
                    photoId = photoId,
                    componentId = compId,
                    proxyBitmap = proxy,
                    type = type
                )
                val comp = MaskComponent(
                    id = compId,
                    type = type,
                    operation = combineOp,
                    cachedMaskPath = path
                )
                attachNewComponent(comp, addToExisting, defaultTitle)
                _uiState.value = _uiState.value.copy(
                    isDetectingAiMask = false,
                    showMaskOverlay = true,
                    maskPanelMode = MaskPanelMode.ADJUST
                )
            }
        } else {
            val comp = MaskComponent(
                id = compId,
                type = type,
                operation = combineOp
            )
            attachNewComponent(comp, addToExisting, defaultTitle)
            _uiState.value = _uiState.value.copy(
                showMaskOverlay = true,
                maskPanelMode = MaskPanelMode.TOOL
            )
        }
    }

    private fun attachNewComponent(
        component: MaskComponent,
        addToExisting: Boolean,
        defaultTitle: String
    ) {
        val current = _uiState.value
        if (addToExisting && current.selectedMask != null) {
            val targetMaskId = current.selectedMask!!.id
            commitImmediateChange { params ->
                params.copy(
                    masks = params.masks.map { m ->
                        if (m.id == targetMaskId) m.copy(components = m.components + component) else m
                    }
                )
            }
            _uiState.value = _uiState.value.copy(selectedComponentId = component.id)
        } else {
            if (current.editParams.masks.size >= 6) return
            val maskNum = current.editParams.masks.size + 1
            val newMask = EditMask(
                name = "$maskNum · $defaultTitle",
                components = listOf(component)
            )
            commitImmediateChange { params ->
                params.copy(masks = params.masks + newMask)
            }
            _uiState.value = _uiState.value.copy(
                selectedMaskId = newMask.id,
                selectedComponentId = component.id
            )
        }
    }

    fun toggleSelectedMaskVisibility() {
        val mask = _uiState.value.selectedMask ?: return
        commitImmediateChange { params ->
            params.copy(
                masks = params.masks.map { if (it.id == mask.id) it.copy(visible = !it.visible) else it }
            )
        }
    }

    fun toggleSelectedMaskInvert() {
        val mask = _uiState.value.selectedMask ?: return
        commitImmediateChange { params ->
            params.copy(
                masks = params.masks.map { if (it.id == mask.id) it.copy(inverted = !it.inverted) else it }
            )
        }
    }

    fun deleteSelectedMask() {
        val mask = _uiState.value.selectedMask ?: return
        commitImmediateChange { params ->
            params.copy(masks = params.masks.filterNot { it.id == mask.id })
        }
        val remaining = _uiState.value.editParams.masks
        val next = remaining.firstOrNull()
        _uiState.value = _uiState.value.copy(
            selectedMaskId = next?.id,
            selectedComponentId = next?.components?.lastOrNull()?.id
        )
    }

    fun deleteComponent(compId: String) {
        val mask = _uiState.value.selectedMask ?: return
        if (mask.components.size <= 1) {
            deleteSelectedMask()
            return
        }
        commitImmediateChange { params ->
            params.copy(
                masks = params.masks.map { m ->
                    if (m.id == mask.id) m.copy(components = m.components.filterNot { it.id == compId }) else m
                }
            )
        }
        val updatedMask = _uiState.value.selectedMask
        _uiState.value = _uiState.value.copy(
            selectedComponentId = updatedMask?.components?.lastOrNull()?.id
        )
    }

    fun onMaskAdjustmentLive(transform: (MaskAdjustments) -> MaskAdjustments) {
        val mask = _uiState.value.selectedMask ?: return
        onSliderLiveChange { params ->
            params.copy(
                masks = params.masks.map { m ->
                    if (m.id == mask.id) m.copy(adjustments = transform(m.adjustments)) else m
                }
            )
        }
    }

    fun updateSelectedComponentLive(transform: (MaskComponent) -> MaskComponent) {
        val mask = _uiState.value.selectedMask ?: return
        val comp = _uiState.value.selectedComponent ?: return
        onSliderLiveChange { params ->
            params.copy(
                masks = params.masks.map { m ->
                    if (m.id == mask.id) {
                        m.copy(components = m.components.map { c -> if (c.id == comp.id) transform(c) else c })
                    } else m
                }
            )
        }
    }

    fun setBrushParams(size: Float? = null, feather: Float? = null, flow: Float? = null, isEraser: Boolean? = null) {
        _uiState.value = _uiState.value.copy(
            brushSize = size ?: _uiState.value.brushSize,
            brushFeather = feather ?: _uiState.value.brushFeather,
            brushFlow = flow ?: _uiState.value.brushFlow,
            brushIsEraser = isEraser ?: _uiState.value.brushIsEraser
        )
    }

    fun startBrushStroke(viewportNormX: Float, viewportNormY: Float) {
        val comp = _uiState.value.selectedComponent ?: return
        if (comp.type != MaskToolType.BRUSH) return
        if (dragStartSnapshot == null) {
            dragStartSnapshot = _uiState.value.editParams
        }
        val (ox, oy) = viewportToOrientedImageNorm(viewportNormX, viewportNormY)
        activeBrushPoints = mutableListOf(BrushPoint(ox, oy))
        val newStroke = BrushStroke(
            points = activeBrushPoints.toList(),
            size = _uiState.value.brushSize,
            feather = _uiState.value.brushFeather,
            flow = _uiState.value.brushFlow,
            isEraser = _uiState.value.brushIsEraser
        )
        applyBrushStrokePreview(comp.id, newStroke, replaceLast = false)
    }

    fun appendBrushPoint(viewportNormX: Float, viewportNormY: Float) {
        val comp = _uiState.value.selectedComponent ?: return
        if (comp.type != MaskToolType.BRUSH || activeBrushPoints.isEmpty()) return
        val (ox, oy) = viewportToOrientedImageNorm(viewportNormX, viewportNormY)
        activeBrushPoints.add(BrushPoint(ox, oy))
        val updatedStroke = BrushStroke(
            points = activeBrushPoints.toList(),
            size = _uiState.value.brushSize,
            feather = _uiState.value.brushFeather,
            flow = _uiState.value.brushFlow,
            isEraser = _uiState.value.brushIsEraser
        )
        applyBrushStrokePreview(comp.id, updatedStroke, replaceLast = true)
    }

    fun endBrushStroke() {
        activeBrushPoints.clear()
        onSliderChangeFinished()
    }

    private fun applyBrushStrokePreview(compId: String, stroke: BrushStroke, replaceLast: Boolean) {
        val mask = _uiState.value.selectedMask ?: return
        val next = _uiState.value.editParams.copy(
            masks = _uiState.value.editParams.masks.map { m ->
                if (m.id == mask.id) {
                    m.copy(
                        components = m.components.map { c ->
                            if (c.id == compId) {
                                val nextStrokes = if (replaceLast && c.brushStrokes.isNotEmpty()) {
                                    c.brushStrokes.dropLast(1) + stroke
                                } else {
                                    c.brushStrokes + stroke
                                }
                                c.copy(brushStrokes = nextStrokes)
                            } else c
                        }
                    )
                } else m
            }
        )
        applyParams(next, masksChanged = true)
    }

    fun pickColorRangeAt(viewportNormX: Float, viewportNormY: Float) {
        val comp = _uiState.value.selectedComponent ?: return
        if (comp.type != MaskToolType.COLOR_RANGE) return
        val rgb = sampleProxyRgbAt(viewportNormX, viewportNormY) ?: return
        val r = rgb[0] / 255f
        val g = rgb[1] / 255f
        val b = rgb[2] / 255f
        commitImmediateChange { params ->
            val mask = _uiState.value.selectedMask ?: return@commitImmediateChange params
            params.copy(
                masks = params.masks.map { m ->
                    if (m.id == mask.id) {
                        m.copy(
                            components = m.components.map { c ->
                                if (c.id == comp.id) {
                                    c.copy(colorSampleR = r, colorSampleG = g, colorSampleB = b, colorSampled = true)
                                } else c
                            }
                        )
                    } else m
                }
            )
        }
    }

    // ==================== GLOBAL SLIDERS & CROP ====================

    fun onSliderLiveChange(transform: (EditParams) -> EditParams) {
        if (dragStartSnapshot == null) {
            dragStartSnapshot = _uiState.value.editParams
        }
        val prev = _uiState.value.editParams
        val updated = transform(prev)
        val masksDirty = updated.masks != prev.masks &&
            updated.masks.map { it.visible to it.inverted to it.components } !=
            prev.masks.map { it.visible to it.inverted to it.components }
        applyParams(updated, masksChanged = masksDirty)
    }

    fun onSliderChangeFinished() {
        val start = dragStartSnapshot
        dragStartSnapshot = null
        val current = _uiState.value.editParams
        if (start != null && start != current) {
            pushUndo(start)
        }
    }

    fun commitImmediateChange(transform: (EditParams) -> EditParams) {
        val current = _uiState.value.editParams
        val next = transform(current)
        if (next != current) {
            pushUndo(current)
            val masksDirty = next.masks.map { it.visible to it.inverted to it.components } !=
                current.masks.map { it.visible to it.inverted to it.components }
            applyParams(next, masksChanged = masksDirty)
        }
    }

    fun rotateLeft90() = commitImmediateChange {
        it.copy(rotationDegrees90 = ((it.rotationDegrees90 - 90) % 360 + 360) % 360)
    }

    fun rotateRight90() = commitImmediateChange {
        it.copy(rotationDegrees90 = (it.rotationDegrees90 + 90) % 360)
    }

    fun flipHorizontal() = commitImmediateChange {
        it.copy(flipHorizontal = !it.flipHorizontal)
    }

    fun flipVertical() = commitImmediateChange {
        it.copy(flipVertical = !it.flipVertical)
    }

    fun setAspectRatio(preset: CropAspectRatio) {
        val asset = _uiState.value.asset ?: return
        commitImmediateChange { params ->
            if (preset == CropAspectRatio.ORIGINAL) {
                params.copy(
                    aspectRatioPreset = preset,
                    cropLeft = 0f,
                    cropTop = 0f,
                    cropRight = 1f,
                    cropBottom = 1f
                )
            } else if (preset == CropAspectRatio.FREE) {
                params.copy(aspectRatioPreset = preset)
            } else {
                val targetRatio = preset.ratio ?: return@commitImmediateChange params
                val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
                val rotW = if (normRot == 90 || normRot == 270) asset.height.toFloat() else asset.width.toFloat()
                val rotH = if (normRot == 90 || normRot == 270) asset.width.toFloat() else asset.height.toFloat()
                val imgRatio = rotW / max(1f, rotH)

                val normW: Float
                val normH: Float
                if (targetRatio > imgRatio) {
                    normW = 1f
                    normH = (imgRatio / targetRatio).coerceIn(0.1f, 1f)
                } else {
                    normH = 1f
                    normW = (targetRatio / imgRatio).coerceIn(0.1f, 1f)
                }
                val l = (1f - normW) * 0.5f
                val t = (1f - normH) * 0.5f
                params.copy(
                    aspectRatioPreset = preset,
                    cropLeft = l,
                    cropTop = t,
                    cropRight = l + normW,
                    cropBottom = t + normH
                )
            }
        }
    }

    fun updateCropRectLive(left: Float, top: Float, right: Float, bottom: Float) {
        onSliderLiveChange {
            it.copy(
                cropLeft = left.coerceIn(0f, 0.92f),
                cropTop = top.coerceIn(0f, 0.92f),
                cropRight = right.coerceIn(left + 0.08f, 1f),
                cropBottom = bottom.coerceIn(top + 0.08f, 1f)
            )
        }
    }

    fun resetLight() = commitImmediateChange { it.resetLight() }
    fun resetColor() = commitImmediateChange { it.resetColor() }
    fun resetCrop() = commitImmediateChange { it.resetCrop() }
    fun resetAll() {
        commitImmediateChange {
            EditParams(blur = BlurParams(cachedSubjectMaskPath = it.blur.cachedSubjectMaskPath))
        }
        _uiState.value = _uiState.value.copy(
            selectedMaskId = null,
            selectedComponentId = null
        )
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.editParams)
        applyParams(prev, masksChanged = true)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.editParams)
        applyParams(next, masksChanged = true)
    }

    fun setShowExifSheet(show: Boolean) {
        _uiState.value = _uiState.value.copy(showExifSheet = show)
    }

    fun setShowExportSheet(show: Boolean) {
        _uiState.value = _uiState.value.copy(
            showExportSheet = show,
            exportStatus = if (!show) ExportStatus.Idle else _uiState.value.exportStatus
        )
    }

    fun exportToGallery(config: ExportConfig) {
        val asset = _uiState.value.asset ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(exportStatus = ExportStatus.Exporting)
            exportEngine.exportToGallery(asset, _uiState.value.editParams, config)
                .onSuccess { uri ->
                    _uiState.value = _uiState.value.copy(exportStatus = ExportStatus.SavedToGallery(uri))
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        exportStatus = ExportStatus.Error(err.message ?: "Export failed")
                    )
                }
        }
    }

    fun exportForShare(config: ExportConfig) {
        val asset = _uiState.value.asset ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(exportStatus = ExportStatus.Exporting)
            exportEngine.exportForShare(asset, _uiState.value.editParams, config)
                .onSuccess { uri ->
                    _uiState.value = _uiState.value.copy(exportStatus = ExportStatus.ReadyToShare(uri))
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        exportStatus = ExportStatus.Error(err.message ?: "Share failed")
                    )
                }
        }
    }

    fun clearExportStatus() {
        _uiState.value = _uiState.value.copy(exportStatus = ExportStatus.Idle)
    }

    private fun pushUndo(snapshot: EditParams) {
        if (undoStack.size >= 40) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        redoStack.clear()
        syncUndoRedoFlags()
    }

    private fun applyParams(
        params: EditParams,
        masksChanged: Boolean = false,
        syncBlurRefine: Boolean = true
    ) {
        val prevStrokes = _uiState.value.editParams.blur.refineStrokes
        _uiState.value = _uiState.value.copy(editParams = params)
        syncUndoRedoFlags()
        schedulePersist(params)
        recomputeHistogram(params)
        if (masksChanged) {
            recomputePackedMasks(params, immediate = false)
        }
        if (syncBlurRefine && params.blur.refineStrokes != prevStrokes) {
            syncBlurRefineBitmap(params)
        }
    }

    private fun syncBlurRefineBitmap(params: EditParams) {
        val base = _uiState.value.baseBlurMatteBitmap ?: return
        blurRefineSyncJob?.cancel()
        if (params.blur.refineStrokes.isEmpty()) {
            _uiState.value = _uiState.value.copy(blurMatteBitmap = base)
            return
        }
        blurRefineSyncJob = viewModelScope.launch(Dispatchers.Default) {
            val refined = BlurMatteRefiner.applyRefineStrokes(
                baseGuide = base,
                strokes = params.blur.refineStrokes,
                focalDepth = params.blur.focalDepth
            )
            _uiState.value = _uiState.value.copy(blurMatteBitmap = refined)
        }
    }

    private fun syncUndoRedoFlags() {
        _uiState.value = _uiState.value.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
    }

    private fun schedulePersist(params: EditParams) {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(220)
            photoRepository.updateEditParams(photoId, params)
        }
    }

    private fun recomputeHistogram(params: EditParams) {
        val sample = histogramSampleBitmap ?: return
        histogramJob?.cancel()
        histogramJob = viewModelScope.launch(Dispatchers.Default) {
            delay(35)
            val data = HistogramCalculator.compute(sample, params)
            _uiState.value = _uiState.value.copy(histogram = data)
        }
    }

    private fun recomputePackedMasks(params: EditParams, immediate: Boolean) {
        val proxy = _uiState.value.proxyBitmap ?: return
        maskRasterJob?.cancel()
        maskRasterJob = viewModelScope.launch(Dispatchers.Default) {
            if (!immediate) delay(12)
            val packed = maskRasterizer.rasterizeAll(proxy, params.masks, workMaxEdge = 512)
            _uiState.value = _uiState.value.copy(packedMasks = packed)
        }
    }

    override fun onCleared() {
        super.onCleared()
        val finalParams = _uiState.value.editParams
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            photoRepository.updateEditParams(photoId, finalParams)
        }
        _uiState.value.proxyBitmap?.let { if (!it.isRecycled) it.recycle() }
        _uiState.value.blurMatteBitmap?.let { if (!it.isRecycled) it.recycle() }
        histogramSampleBitmap?.let { if (!it.isRecycled) it.recycle() }
        maskRasterizer.clearCache()
    }

    class Factory(
        private val photoId: String,
        private val photoRepository: PhotoRepository,
        private val preferencesRepository: PreferencesRepository,
        private val exportEngine: ExportEngine,
        private val segmentationEngine: SubjectSegmentationEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditorViewModel(
                photoId,
                photoRepository,
                preferencesRepository,
                exportEngine,
                segmentationEngine
            ) as T
        }
    }
}
