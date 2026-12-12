package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "drawings")
data class DrawingEntity(
    @PrimaryKey val id: String,
    val title: String,
    val filePath: String,
    val baseImagePath: String? = null,
    val externalUriString: String? = null,
    val companionTarget: String,
    val templateName: String,
    val strokeCount: Int,
    val updatedAt: Long
)
