package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.example.data.local.ExposureJsonSerializer
import com.example.data.local.PhotoAssetDao
import com.example.data.local.PhotoAssetEntity
import com.example.domain.model.EditParams
import com.example.domain.model.ExifMetadata
import com.example.domain.model.PhotoAsset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

class PhotoRepository(
    private val context: Context,
    private val dao: PhotoAssetDao,
    private val serializer: ExposureJsonSerializer
) {
    private val mastersDir = File(context.filesDir, "masters").apply { mkdirs() }
    private val proxiesDir = File(context.filesDir, "proxies").apply { mkdirs() }

    val allPhotos: Flow<List<PhotoAsset>> = dao.observeAllPhotos().map { list ->
        list.map { it.toDomain() }
    }

    fun observePhoto(id: String): Flow<PhotoAsset?> = dao.observePhotoById(id).map { it?.toDomain() }

    suspend fun getPhoto(id: String): PhotoAsset? = withContext(Dispatchers.IO) {
        dao.getPhotoById(id)?.toDomain()
    }

    suspend fun importFromUri(uri: Uri): Result<PhotoAsset> = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString()
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: "image/jpeg"
            val displayName = queryDisplayName(uri) ?: "IMG_${System.currentTimeMillis()}.jpg"
            val ext = extensionFor(mimeType, displayName)

            val masterFile = File(mastersDir, "$id.$ext")
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(masterFile).use { output ->
                    input.copyTo(output, bufferSize = 16384)
                }
            } ?: error("Cannot open selected image stream")

            if (!masterFile.exists() || masterFile.length() == 0L) {
                masterFile.delete()
                error("Imported image file is empty")
            }

            val exifInterface = runCatching { ExifInterface(masterFile.absolutePath) }.getOrNull()
            val orientation = exifInterface?.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            ) ?: ExifInterface.ORIENTATION_NORMAL

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(masterFile.absolutePath, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0) {
                masterFile.delete()
                error("Unsupported or corrupted image format")
            }

            val swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            val orientedWidth = if (swapped) rawH else rawW
            val orientedHeight = if (swapped) rawW else rawH

            val proxyFile = File(proxiesDir, "$id.png")
            generateProxy(masterFile, proxyFile, orientation, rawW, rawH, maxEdge = 2048)

            val exifMetadata = extractExif(exifInterface)
            val now = System.currentTimeMillis()
            val defaultParams = EditParams()

            val entity = PhotoAssetEntity(
                id = id,
                masterFilePath = masterFile.absolutePath,
                proxyFilePath = proxyFile.absolutePath,
                displayName = displayName,
                width = orientedWidth,
                height = orientedHeight,
                mimeType = mimeType,
                fileSizeBytes = masterFile.length(),
                importedAt = now,
                lastEditedAt = now,
                exifJson = serializer.encodeExif(exifMetadata),
                editParamsJson = serializer.encodeEditParams(defaultParams)
            )
            dao.upsertPhoto(entity)
            entity.toDomain()
        }
    }

    suspend fun updateEditParams(photoId: String, params: EditParams) = withContext(Dispatchers.IO) {
        val json = serializer.encodeEditParams(params)
        dao.updateEditParams(photoId, json, System.currentTimeMillis())
    }

    suspend fun deletePhoto(photoId: String) = withContext(Dispatchers.IO) {
        val entity = dao.getPhotoById(photoId)
        if (entity != null) {
            runCatching { File(entity.masterFilePath).delete() }
            runCatching { File(entity.proxyFilePath).delete() }
            dao.deletePhotoById(photoId)
        }
    }

    private fun generateProxy(
        masterFile: File,
        proxyFile: File,
        exifOrientation: Int,
        rawW: Int,
        rawH: Int,
        maxEdge: Int
    ) {
        val longEdge = max(rawW, rawH)
        var sampleSize = 1
        while ((longEdge / (sampleSize * 2)) >= maxEdge) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = BitmapFactory.decodeFile(masterFile.absolutePath, decodeOpts)
            ?: error("Unable to decode proxy image")

        val matrix = exifOrientationMatrix(exifOrientation)
        val postW = if (exifOrientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            exifOrientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE
        ) sampled.height else sampled.width
        val postH = if (postW == sampled.height) sampled.width else sampled.height

        val currentLong = max(postW, postH)
        if (currentLong > maxEdge) {
            val scale = maxEdge.toFloat() / currentLong.toFloat()
            matrix.postScale(scale, scale)
        }

        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(sampled, 0, 0, sampled.width, sampled.height, matrix, true).also {
                if (it !== sampled) sampled.recycle()
            }
        } else {
            sampled
        }

        FileOutputStream(proxyFile).use { out ->
            oriented.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        oriented.recycle()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()
    }

    private fun extensionFor(mimeType: String, displayName: String): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase()
        if (fromName in setOf("jpg", "jpeg", "png", "heic", "heif", "webp", "tif", "tiff", "dng")) {
            return fromName
        }
        return when {
            mimeType.contains("png") -> "png"
            mimeType.contains("heic") -> "heic"
            mimeType.contains("heif") -> "heif"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("tiff") -> "tiff"
            mimeType.contains("dng") -> "dng"
            else -> "jpg"
        }
    }

    private fun extractExif(exif: ExifInterface?): ExifMetadata {
        if (exif == null) return ExifMetadata()
        val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim()
        val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()
        val camera = listOfNotNull(make, model)
            .distinct()
            .joinToString(" ")
            .ifBlank { null }

        val focalRaw = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
        val focal = if (focalRaw > 0) "${focalRaw.roundToInt()}mm" else null

        val fNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
        val aperture = if (fNumber > 0) "f/${String.format("%.1f", fNumber)}" else null

        val exposureTime = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
        val shutter = when {
            exposureTime <= 0 -> null
            exposureTime >= 1.0 -> "${String.format("%.1f", exposureTime)}s"
            else -> "1/${(1.0 / exposureTime).roundToInt()}s"
        }

        val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
            ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)

        val dateTaken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)

        return ExifMetadata(
            camera = camera,
            focalLength = focal,
            aperture = aperture,
            shutterSpeed = shutter,
            iso = iso,
            dateTaken = dateTaken
        )
    }

    private fun PhotoAssetEntity.toDomain(): PhotoAsset = PhotoAsset(
        id = id,
        masterFilePath = masterFilePath,
        proxyFilePath = proxyFilePath,
        displayName = displayName,
        width = width,
        height = height,
        mimeType = mimeType,
        fileSizeBytes = fileSizeBytes,
        importedAt = importedAt,
        lastEditedAt = lastEditedAt,
        exif = serializer.decodeExif(exifJson),
        editParams = serializer.decodeEditParams(editParamsJson)
    )

    companion object {
        fun exifOrientationMatrix(orientation: Int): Matrix {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            }
            return matrix
        }
    }
}
