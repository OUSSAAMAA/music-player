package com.musicplayer.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** How often and when a song was last played (feeds the Most played / Recently played lists). */
@Entity(tableName = "play_stats")
data class PlayStatsEntity(
    @PrimaryKey val songId: Long, // MediaStore audio _ID
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0,
)
