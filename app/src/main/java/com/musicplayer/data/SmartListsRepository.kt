package com.musicplayer.data

import com.musicplayer.data.db.AppDatabase
import com.musicplayer.domain.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Automatic playlists built from the library and listening history. */
enum class SmartList { RECENTLY_ADDED, MOST_PLAYED, RECENTLY_PLAYED }

@Singleton
class SmartListsRepository @Inject constructor(
    db: AppDatabase,
    private val mediaStore: MediaStoreRepository,
) {
    private val dao = db.playStatsDao()

    fun songs(list: SmartList): Flow<List<Song>> = when (list) {
        SmartList.RECENTLY_ADDED -> mediaStore.songs.map { all ->
            all.sortedByDescending { it.dateAdded }.take(LIMIT)
        }
        SmartList.MOST_PLAYED -> joinIds(dao.mostPlayedIds(LIMIT))
        SmartList.RECENTLY_PLAYED -> joinIds(dao.recentlyPlayedIds(LIMIT))
    }

    /** Called by the player once a song has been listened to for a while. */
    suspend fun recordPlay(songId: Long) = dao.recordPlay(songId, System.currentTimeMillis())

    // Ids of deleted songs simply drop out, since only songs still in MediaStore match.
    private fun joinIds(ids: Flow<List<Long>>): Flow<List<Song>> =
        combine(ids, mediaStore.songs) { order, all ->
            val byId = all.associateBy { it.id }
            order.mapNotNull { byId[it] }
        }

    companion object {
        const val LIMIT = 100
    }
}
