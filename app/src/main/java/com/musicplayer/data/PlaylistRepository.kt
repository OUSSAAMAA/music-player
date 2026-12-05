package com.musicplayer.data

import com.musicplayer.data.db.AppDatabase
import com.musicplayer.data.db.PlaylistEntity
import com.musicplayer.data.db.PlaylistSongEntity
import com.musicplayer.domain.model.Song
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

data class Playlist(
    val id: Long,
    val name: String,
    val songCount: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlaylistRepository @Inject constructor(
    private val db: AppDatabase,
    private val mediaStore: MediaStoreRepository,
) {
    private val dao = db.playlistDao()

    fun getAllPlaylists(): Flow<List<Playlist>> =
        dao.getAllPlaylists().flatMapLatest { entities ->
            if (entities.isEmpty()) return@flatMapLatest flowOf(emptyList())
            val countFlows = entities.map { e -> dao.getSongCount(e.id) }
            combine(countFlows) { counts ->
                entities.mapIndexed { i, e -> Playlist(e.id, e.name, counts[i]) }
            }
        }

    /** [defaultName] builds the name for an unnamed playlist from its number, e.g. "Playlist 3". */
    suspend fun createPlaylist(name: String, defaultName: (Int) -> String = { "Playlist $it" }): Long {
        val finalName = name.ifBlank { defaultName(dao.getPlaylistCount() + 1) }
        return dao.insertPlaylist(PlaylistEntity(name = finalName))
    }

    suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)

    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        songIds.forEach { dao.addSongToPlaylist(PlaylistSongEntity(playlistId, it)) }
    }

    /** Adds one song at an explicit position: songs are ordered by [order] (oldest first). */
    suspend fun addSongAt(playlistId: Long, songId: Long, order: Long) =
        dao.addSongToPlaylist(PlaylistSongEntity(playlistId, songId, addedAt = order))

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) =
        dao.removeSongFromPlaylist(playlistId, songId)

    fun getPlaylistSongs(playlistId: Long): Flow<List<Song>> =
        dao.getSongIdsForPlaylist(playlistId).flatMapLatest { ids ->
            if (ids.isEmpty()) return@flatMapLatest flowOf(emptyList())
            flowOf(Unit).flatMapLatest {
                flowOf(
                    mediaStore.getAllSongs().filter { it.id in ids }
                        .sortedBy { ids.indexOf(it.id) }
                )
            }
        }

    fun getPlaylist(id: Long) = dao.getPlaylist(id)
}
