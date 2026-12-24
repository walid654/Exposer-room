package com.example.data.local

import com.example.domain.model.EditParams
import com.example.domain.model.ExifMetadata
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class ExposureJsonSerializer {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val editParamsAdapter = moshi.adapter(EditParams::class.java)
    private val exifAdapter = moshi.adapter(ExifMetadata::class.java)

    fun encodeEditParams(params: EditParams): String = editParamsAdapter.toJson(params)

    fun decodeEditParams(json: String): EditParams =
        runCatching { editParamsAdapter.fromJson(json) }.getOrNull() ?: EditParams()

    fun encodeExif(exif: ExifMetadata): String = exifAdapter.toJson(exif)

    fun decodeExif(json: String): ExifMetadata =
        runCatching { exifAdapter.fromJson(json) }.getOrNull() ?: ExifMetadata()
}
