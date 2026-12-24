package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoAssetDao {
    @Query("SELECT * FROM photo_assets ORDER BY importedAt DESC")
    fun observeAllPhotos(): Flow<List<PhotoAssetEntity>>

    @Query("SELECT * FROM photo_assets WHERE id = :id LIMIT 1")
    fun observePhotoById(id: String): Flow<PhotoAssetEntity?>

    @Query("SELECT * FROM photo_assets WHERE id = :id LIMIT 1")
    suspend fun getPhotoById(id: String): PhotoAssetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhoto(entity: PhotoAssetEntity)

    @Query("UPDATE photo_assets SET editParamsJson = :editParamsJson, lastEditedAt = :lastEditedAt WHERE id = :id")
    suspend fun updateEditParams(id: String, editParamsJson: String, lastEditedAt: Long)

    @Query("DELETE FROM photo_assets WHERE id = :id")
    suspend fun deletePhotoById(id: String)
}
