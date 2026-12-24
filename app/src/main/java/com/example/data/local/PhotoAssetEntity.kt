package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "photo_assets")
data class PhotoAssetEntity(
    @PrimaryKey val id: String,
    val masterFilePath: String,
    val proxyFilePath: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val fileSizeBytes: Long,
    val importedAt: Long,
    val lastEditedAt: Long,
    val exifJson: String,
    val editParamsJson: String
)
