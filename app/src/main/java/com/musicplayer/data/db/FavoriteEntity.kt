package com.musicplayer.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val songId: Long, // MediaStore audio _ID
    val addedAt: Long = System.currentTimeMillis(),
)
