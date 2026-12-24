package com.example.domain.model

data class ExifMetadata(
    val camera: String? = null,
    val focalLength: String? = null,
    val aperture: String? = null,
    val shutterSpeed: String? = null,
    val iso: String? = null,
    val dateTaken: String? = null
) {
    fun formattedExposureLine(): String? {
        val parts = listOfNotNull(focalLength, aperture, shutterSpeed, iso?.let { "ISO $it" })
        return if (parts.isEmpty()) null else parts.joinToString("  •  ")
    }
}

data class PhotoAsset(
    val id: String,
    val masterFilePath: String,
    val proxyFilePath: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val fileSizeBytes: Long,
    val importedAt: Long,
    val lastEditedAt: Long,
    val exif: ExifMetadata,
    val editParams: EditParams
) {
    val megapixels: Double
        get() = (width.toDouble() * height.toDouble()) / 1_000_000.0
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    JPEG("jpg", "image/jpeg", "JPEG"),
    PNG("png", "image/png", "PNG"),
    WEBP("webp", "image/webp", "WebP")
}

enum class ExportResolution(val maxDimension: Int?) {
    ORIGINAL(null),
    LARGE_2048(2048),
    MEDIUM_1200(1200),
    SMALL_800(800)
}

data class ExportConfig(
    val format: ExportFormat = ExportFormat.JPEG,
    val quality: Int = 92,
    val resolution: ExportResolution = ExportResolution.ORIGINAL,
    val includeWatermark: Boolean = false
)
