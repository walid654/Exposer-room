package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.exifinterface.media.ExifInterface
import com.example.R
import com.example.data.repository.PhotoRepository
import com.example.domain.model.EditParams
import com.example.domain.model.ExportConfig
import com.example.domain.model.ExportFormat
import com.example.domain.model.PhotoAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class ExportEngine(private val context: Context) {

    suspend fun exportToGallery(
        asset: PhotoAsset,
        params: EditParams,
        config: ExportConfig
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = renderOutputBitmap(asset, params, config)
            try {
                saveBitmapToGallery(bitmap, asset.displayName, config)
            } finally {
                bitmap.recycle()
            }
        }
    }

    suspend fun exportForShare(
        asset: PhotoAsset,
        params: EditParams,
        config: ExportConfig
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = renderOutputBitmap(asset, params, config)
            try {
                val cacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val baseName = asset.displayName.substringBeforeLast('.')
                val outFile = File(cacheDir, "${baseName}_exposure.${config.format.extension}")
                FileOutputStream(outFile).use { out ->
                    compressBitmap(bitmap, config, out)
                }
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun renderOutputBitmap(
        asset: PhotoAsset,
        params: EditParams,
        config: ExportConfig
    ): Bitmap {
        val normRot = ((params.rotationDegrees90 % 360) + 360) % 360
        val rotatedW = if (normRot == 90 || normRot == 270) asset.height else asset.width
        val rotatedH = if (normRot == 90 || normRot == 270) asset.width else asset.height

        val cropW = max(0.02f, params.cropRight - params.cropLeft)
        val cropH = max(0.02f, params.cropBottom - params.cropTop)
        val rawCropPxW = max(1, (rotatedW * cropW).roundToInt())
        val rawCropPxH = max(1, (rotatedH * cropH).roundToInt())

        val targetMax = config.resolution.maxDimension
        val scale = if (targetMax != null && max(rawCropPxW, rawCropPxH) > targetMax) {
            targetMax.toFloat() / max(rawCropPxW, rawCropPxH).toFloat()
        } else {
            1f
        }
        val outW = max(1, (rawCropPxW * scale).roundToInt())
        val outH = max(1, (rawCropPxH * scale).roundToInt())

        val masterFile = File(asset.masterFilePath)
        val exifOrientation = runCatching {
            ExifInterface(masterFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val packedMasks = if (params.masks.isNotEmpty()) {
            val proxyBmp = BitmapFactory.decodeFile(asset.proxyFilePath)
            try {
                com.example.engine.masking.MaskRasterizer().rasterizeAll(proxyBmp, params.masks, workMaxEdge = 1024)
            } finally {
                proxyBmp?.recycle()
            }
        } else null

        val blurMaskBmp = params.blur.cachedSubjectMaskPath
            ?.takeIf { params.blur.isModified }
            ?.let { path ->
                val base = BitmapFactory.decodeFile(path) ?: return@let null
                if (params.blur.refineStrokes.isEmpty()) {
                    base
                } else {
                    val refined = com.example.engine.masking.BlurMatteRefiner.applyRefineStrokes(
                        baseGuide = base,
                        strokes = params.blur.refineStrokes,
                        focalDepth = params.blur.focalDepth
                    )
                    if (refined !== base && !base.isRecycled) base.recycle()
                    refined
                }
            }

        val curveLutBmp = if (params.toneCurve.isModified) {
            CurveLutGenerator.generateLutBitmap(params.toneCurve)
        } else null

        val hasSpatialRadiusEffects = params.blur.isModified ||
            params.effects.texture != 0f ||
            params.effects.clarity != 0f ||
            params.detail.isModified ||
            params.optics.isModified ||
            params.geometry.isModified

        return try {
            // Use tiled GPU processing for large (> 2048px) outputs without wide spatial/geometry transforms
            val rendered = if (max(outW, outH) > 2048 && !hasSpatialRadiusEffects &&
                kotlin.math.abs(params.straightenDegrees) < 0.05f &&
                exifOrientation == ExifInterface.ORIENTATION_NORMAL &&
                normRot == 0 && !params.flipHorizontal && !params.flipVertical
            ) {
                renderTiledRegion(masterFile, asset.width, asset.height, params, outW, outH, packedMasks, blurMaskBmp, curveLutBmp)
                    ?: renderSinglePass(masterFile, exifOrientation, outW, outH, params, packedMasks, blurMaskBmp, curveLutBmp)
            } else {
                renderSinglePass(masterFile, exifOrientation, outW, outH, params, packedMasks, blurMaskBmp, curveLutBmp)
            }

            if (config.includeWatermark) {
                drawExposureWatermark(rendered)
            }
            rendered
        } finally {
            packedMasks?.tex0?.recycle()
            packedMasks?.tex1?.recycle()
            blurMaskBmp?.recycle()
            curveLutBmp?.recycle()
        }
    }

    /**
     * Tiled 1024x1024 GPU processing using BitmapRegionDecoder so 50MP+ photos never spike RAM
     * from decoding an extra full-resolution source bitmap alongside the output buffer.
     */
    private fun renderTiledRegion(
        masterFile: File,
        srcW: Int,
        srcH: Int,
        params: EditParams,
        outW: Int,
        outH: Int,
        packedMasks: com.example.engine.masking.MaskRasterizer.PackedMasks?,
        blurMaskBmp: Bitmap?,
        curveLutBmp: Bitmap?
    ): Bitmap? {
        val decoder = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                BitmapRegionDecoder.newInstance(masterFile.absolutePath)
            } else {
                @Suppress("DEPRECATION")
                BitmapRegionDecoder.newInstance(masterFile.absolutePath, false)
            }
        }.getOrNull() ?: return null

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val tileSize = 1024
        val cropLeftPx = (params.cropLeft * srcW).roundToInt().coerceIn(0, srcW - 1)
        val cropTopPx = (params.cropTop * srcH).roundToInt().coerceIn(0, srcH - 1)
        val cropRightPx = (params.cropRight * srcW).roundToInt().coerceIn(cropLeftPx + 1, srcW)
        val cropBottomPx = (params.cropBottom * srcH).roundToInt().coerceIn(cropTopPx + 1, srcH)

        return try {
            OffscreenGpuProcessor().use { gpu ->
                gpu.uploadMasks(packedMasks)
                gpu.uploadBlurMask(blurMaskBmp)
                gpu.uploadCurveLut(curveLutBmp)
                var y = 0
                while (y < outH) {
                    val th = min(tileSize, outH - y)
                    val srcY0 = cropTopPx + ((y.toFloat() / outH) * (cropBottomPx - cropTopPx)).roundToInt()
                    val srcY1 = cropTopPx + (((y + th).toFloat() / outH) * (cropBottomPx - cropTopPx)).roundToInt()
                    var x = 0
                    while (x < outW) {
                        val tw = min(tileSize, outW - x)
                        val srcX0 = cropLeftPx + ((x.toFloat() / outW) * (cropRightPx - cropLeftPx)).roundToInt()
                        val srcX1 = cropLeftPx + (((x + tw).toFloat() / outW) * (cropRightPx - cropLeftPx)).roundToInt()

                        val region = Rect(
                            srcX0.coerceIn(0, srcW - 1),
                            srcY0.coerceIn(0, srcH - 1),
                            srcX1.coerceIn(srcX0 + 1, srcW),
                            srcY1.coerceIn(srcY0 + 1, srcH)
                        )
                        val tileOpts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        val rawTile = decoder.decodeRegion(region, tileOpts)
                        val subRect = floatArrayOf(
                            region.left.toFloat() / srcW,
                            region.top.toFloat() / srcH,
                            region.right.toFloat() / srcW,
                            region.bottom.toFloat() / srcH
                        )
                        val processedTile = gpu.render(
                            source = rawTile,
                            outWidth = tw,
                            outHeight = th,
                            params = params,
                            applyCropAndGeometry = false,
                            maskSubRect = subRect
                        )
                        rawTile.recycle()
                        canvas.drawBitmap(processedTile, x.toFloat(), y.toFloat(), null)
                        processedTile.recycle()
                        x += tw
                    }
                    y += th
                }
            }
            output
        } catch (t: Throwable) {
            output.recycle()
            null
        } finally {
            decoder.recycle()
        }
    }

    private fun renderSinglePass(
        masterFile: File,
        exifOrientation: Int,
        outW: Int,
        outH: Int,
        params: EditParams,
        packedMasks: com.example.engine.masking.MaskRasterizer.PackedMasks?,
        blurMaskBmp: Bitmap?,
        curveLutBmp: Bitmap?
    ): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(masterFile.absolutePath, bounds)
        val rawW = max(1, bounds.outWidth)
        val rawH = max(1, bounds.outHeight)

        // Limit intermediate decode to max 4096px when exporting downscaled or rotated 50MP+
        val maxTarget = max(outW, outH).coerceAtLeast(1024).coerceAtMost(4096)
        var sampleSize = 1
        while ((max(rawW, rawH) / (sampleSize * 2)) >= maxTarget) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = BitmapFactory.decodeFile(masterFile.absolutePath, decodeOpts)
            ?: error("Unable to decode image for export")

        val matrix = PhotoRepository.exifOrientationMatrix(exifOrientation)
        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(sampled, 0, 0, sampled.width, sampled.height, matrix, true).also {
                if (it !== sampled) sampled.recycle()
            }
        } else {
            sampled
        }

        return try {
            OffscreenGpuProcessor().use { gpu ->
                gpu.uploadMasks(packedMasks)
                gpu.uploadBlurMask(blurMaskBmp)
                gpu.uploadCurveLut(curveLutBmp)
                gpu.render(
                    source = oriented,
                    outWidth = outW,
                    outHeight = outH,
                    params = params,
                    applyCropAndGeometry = true
                )
            }
        } finally {
            oriented.recycle()
        }
    }

    private fun drawExposureWatermark(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val shortEdge = min(bitmap.width, bitmap.height).toFloat()
        val margin = shortEdge * 0.032f
        val textSize = (shortEdge * 0.026f).coerceIn(18f, 160f)
        val iconSize = textSize * 1.15f

        val typeface = runCatching {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
        }.getOrNull()

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 245, 245, 247)
            this.textSize = textSize
            this.typeface = typeface
            letterSpacing = 0.16f
            setShadowLayer(textSize * 0.18f, 0f, textSize * 0.06f, Color.argb(150, 0, 0, 0))
        }

        val label = "EXPOSURE"
        val textWidth = textPaint.measureText(label)
        val xText = bitmap.width - margin - textWidth
        val yBaseline = bitmap.height - margin

        // Draw subtle geometric 6-blade aperture icon to the left of EXPOSURE
        val cx = xText - iconSize * 0.85f
        val cy = yBaseline - textSize * 0.36f
        val outerR = iconSize * 0.50f
        val innerR = iconSize * 0.21f

        val bladeGold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 245, 166, 35)
            style = Paint.Style.FILL
            setShadowLayer(textSize * 0.15f, 0f, textSize * 0.05f, Color.argb(140, 0, 0, 0))
        }
        val bladeSilver = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 235, 238, 245)
            style = Paint.Style.FILL
        }

        for (i in 0 until 6) {
            val a0 = Math.toRadians((i * 60).toDouble())
            val a1 = Math.toRadians((i * 60 + 52).toDouble())
            val aInner = Math.toRadians((i * 60 + 28).toDouble())
            val path = Path().apply {
                moveTo(cx + (outerR * cos(a0)).toFloat(), cy + (outerR * sin(a0)).toFloat())
                lineTo(cx + (outerR * cos(a1)).toFloat(), cy + (outerR * sin(a1)).toFloat())
                lineTo(cx + (innerR * cos(aInner)).toFloat(), cy + (innerR * sin(aInner)).toFloat())
                close()
            }
            canvas.drawPath(path, if (i % 2 == 0) bladeGold else bladeSilver)
        }

        canvas.drawText(label, xText, yBaseline, textPaint)
    }

    private fun saveBitmapToGallery(
        bitmap: Bitmap,
        originalName: String,
        config: ExportConfig
    ): Uri {
        val base = originalName.substringBeforeLast('.')
        val fileName = "${base}_exposure_${System.currentTimeMillis()}.${config.format.extension}"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, config.format.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Exposure")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                compressBitmap(bitmap, config, out)
            } ?: error("Failed to open MediaStore stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "Exposure"
            ).apply { mkdirs() }
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { out ->
                compressBitmap(bitmap, config, out)
            }
            MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(config.format.mimeType), null)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }
    }

    private fun compressBitmap(bitmap: Bitmap, config: ExportConfig, out: java.io.OutputStream) {
        val format = when (config.format) {
            ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ExportFormat.PNG -> Bitmap.CompressFormat.PNG
            ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        }
        val quality = if (config.format == ExportFormat.PNG) 100 else config.quality.coerceIn(10, 100)
        if (!bitmap.compress(format, quality, out)) {
            error("Failed to compress exported image")
        }
    }
}
