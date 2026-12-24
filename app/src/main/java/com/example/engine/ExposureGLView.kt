package com.example.engine

import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.model.BlurDebugView
import com.example.domain.model.EditParams
import com.example.engine.masking.MaskRasterizer

@Composable
fun ExposureGLPreview(
    proxyBitmap: Bitmap?,
    packedMasks: MaskRasterizer.PackedMasks?,
    blurMatteBitmap: Bitmap?,
    editParams: EditParams,
    blurDebugView: BlurDebugView = BlurDebugView.FINAL,
    inCropMode: Boolean,
    compareBefore: Boolean,
    overlayMaskIndex: Int,
    zoomScale: Float,
    panX: Float,
    panY: Float,
    renderer: ExposureGLRenderer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glSurfaceView = remember(context) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }

    LaunchedEffect(proxyBitmap) {
        renderer.setBitmap(proxyBitmap)
        glSurfaceView.requestRender()
    }

    LaunchedEffect(packedMasks) {
        renderer.setPackedMasks(packedMasks)
        glSurfaceView.requestRender()
    }

    LaunchedEffect(blurMatteBitmap) {
        renderer.setBlurMask(blurMatteBitmap)
        glSurfaceView.requestRender()
    }

    LaunchedEffect(editParams.toneCurve) {
        renderer.updateCurveIfNeeded(editParams.toneCurve)
        glSurfaceView.requestRender()
    }

    LaunchedEffect(editParams, blurDebugView, inCropMode, compareBefore, overlayMaskIndex, zoomScale, panX, panY) {
        renderer.editParams = editParams
        renderer.blurDebugView = blurDebugView
        renderer.inCropMode = inCropMode
        renderer.compareBefore = compareBefore
        renderer.overlayMaskIndex = overlayMaskIndex
        renderer.zoomScale = zoomScale
        renderer.panX = panX
        renderer.panY = panY
        glSurfaceView.requestRender()
    }

    DisposableEffect(glSurfaceView) {
        onDispose {
            glSurfaceView.onPause()
        }
    }

    AndroidView(
        factory = {
            glSurfaceView.also { it.onResume() }
        },
        modifier = modifier,
        update = { view ->
            view.requestRender()
        }
    )
}
