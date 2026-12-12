package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DrawingDao {
    @Query("SELECT * FROM drawings ORDER BY updatedAt DESC")
    fun getAllDrawings(): Flow<List<DrawingEntity>>

    @Query("SELECT * FROM drawings WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DrawingEntity?

    @Query("SELECT * FROM drawings WHERE externalUriString = :uri LIMIT 1")
    suspend fun getByExternalUri(uri: String): DrawingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DrawingEntity)

    @Query("DELETE FROM drawings WHERE id = :id")
    suspend fun deleteById(id: String)
}
