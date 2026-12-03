package com.musicplayer.data

import com.musicplayer.data.db.AppDatabase
import com.musicplayer.data.db.FavoriteEntity
import com.musicplayer.domain.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FavoritesRepository @Inject constructor(
    db: AppDatabase,
    private val mediaStore: MediaStoreRepository,
) {
    private val dao = db.favoriteDao()

    /** Favorite song ids, most recently added first. */
    val favoriteIds: Flow<List<Long>> = dao.observeIds()

    /** Favorite songs that still exist on the device, most recently added first. */
    val favoriteSongs: Flow<List<Song>> =
        combine(favoriteIds, mediaStore.songs) { ids, songs ->
            val byId = songs.associateBy { it.id }
            ids.mapNotNull { byId[it] }
        }

    suspend fun toggle(songId: Long) {
        if (dao.isFavorite(songId)) dao.delete(songId) else dao.insert(FavoriteEntity(songId))
    }
}
