package com.example.di

import android.content.Context
import com.example.data.local.ExposureDatabase
import com.example.data.local.ExposureJsonSerializer
import com.example.data.local.PreferencesRepository
import com.example.data.repository.PhotoRepository
import com.example.engine.masking.SubjectSegmentationEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val database: ExposureDatabase by lazy { ExposureDatabase.build(appContext) }
    private val serializer: ExposureJsonSerializer by lazy { ExposureJsonSerializer() }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(appContext)
    }

    val photoRepository: PhotoRepository by lazy {
        PhotoRepository(
            context = appContext,
            dao = database.photoAssetDao(),
            serializer = serializer
        )
    }

    val subjectSegmentationEngine: SubjectSegmentationEngine by lazy {
        SubjectSegmentationEngine(appContext)
    }
}
