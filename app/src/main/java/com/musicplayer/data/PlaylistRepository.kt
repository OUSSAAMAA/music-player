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

    suspend fun createPlaylist(name: String): Long {
        val finalName = name.ifBlank {
            val count = dao.getPlaylistCount()
            "Playlist ${count + 1}"
        }
        return dao.insertPlaylist(PlaylistEntity(name = finalName))
    }

    suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)

    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        songIds.forEach { dao.addSongToPlaylist(PlaylistSongEntity(playlistId, it)) }
    }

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
