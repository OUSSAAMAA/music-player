package com.musicplayer.ui.playlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.data.PlaylistRepository
import com.musicplayer.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PlaylistRepository,
    private val mediaStore: MediaStoreRepository,
) : ViewModel() {

    val playlistId: Long = checkNotNull(savedStateHandle["playlistId"])

    val playlist = repository.getPlaylist(playlistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val songs = repository.getPlaylistSongs(playlistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _allSongs = MutableStateFlow<List<Song>>(emptyList())
    val allSongs = _allSongs.asStateFlow()

    private val _showAddSongs = MutableStateFlow(false)
    val showAddSongs = _showAddSongs.asStateFlow()

    private val _pickedIds = MutableStateFlow<Set<Long>>(emptySet())
    val pickedIds = _pickedIds.asStateFlow()

    fun openAddSongs() {
        viewModelScope.launch {
            _allSongs.value = mediaStore.getAllSongs()
            _showAddSongs.value = true
        }
    }

    fun closeAddSongs() {
        _showAddSongs.value = false
        _pickedIds.value = emptySet()
    }

    fun togglePick(id: Long) {
        _pickedIds.update { if (id in it) it - id else it + id }
    }

    fun confirmAddSongs() {
        val ids = _pickedIds.value.toList()
        if (ids.isNotEmpty()) {
            viewModelScope.launch { repository.addSongsToPlaylist(playlistId, ids) }
        }
        closeAddSongs()
    }

    fun removeSong(songId: Long) {
        viewModelScope.launch { repository.removeSongFromPlaylist(playlistId, songId) }
    }
}
