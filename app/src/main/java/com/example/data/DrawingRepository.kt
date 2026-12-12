package com.example.data

import kotlinx.coroutines.flow.Flow
import java.io.File

class DrawingRepository(private val dao: DrawingDao) {
    val drawings: Flow<List<DrawingEntity>> = dao.getAllDrawings()

    suspend fun getById(id: String): DrawingEntity? = dao.getById(id)

    suspend fun getByExternalUri(uri: String): DrawingEntity? = dao.getByExternalUri(uri)

    suspend fun upsert(entity: DrawingEntity) = dao.upsert(entity)

    suspend fun deleteRecordOnly(id: String) {
        dao.deleteById(id)
    }

    suspend fun delete(entity: DrawingEntity) {
        dao.deleteById(entity.id)
        runCatching { File(entity.filePath).delete() }
        entity.baseImagePath?.let { path -> runCatching { File(path).delete() } }
    }

    suspend fun deleteById(id: String) {
        val existing = dao.getById(id)
        if (existing != null) {
            delete(existing)
        } else {
            dao.deleteById(id)
        }
    }
}
