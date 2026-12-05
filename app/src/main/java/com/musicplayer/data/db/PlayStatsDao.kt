package com.musicplayer.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayStatsDao {

    @Query("SELECT songId FROM play_stats WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    fun mostPlayedIds(limit: Int): Flow<List<Long>>

    @Query("SELECT songId FROM play_stats WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun recentlyPlayedIds(limit: Int): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(entry: PlayStatsEntity)

    @Query("UPDATE play_stats SET playCount = playCount + 1, lastPlayedAt = :at WHERE songId = :songId")
    suspend fun increment(songId: Long, at: Long)

    /** Insert-or-update (SQLite UPSERT needs API 30; minSdk is 26). */
    @Transaction
    suspend fun recordPlay(songId: Long, at: Long) {
        insertIfMissing(PlayStatsEntity(songId))
        increment(songId, at)
    }
}
