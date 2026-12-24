package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PhotoAssetEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ExposureDatabase : RoomDatabase() {
    abstract fun photoAssetDao(): PhotoAssetDao

    companion object {
        fun build(context: Context): ExposureDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ExposureDatabase::class.java,
                "exposure_darkroom.db"
            ).build()
    }
}
