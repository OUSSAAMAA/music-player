package com.musicplayer.ui.playlists

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import com.musicplayer.data.SmartListsRepository
import com.musicplayer.data.SmartList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.data.Playlist
import com.musicplayer.data.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val repository: PlaylistRepository,
    smartLists: SmartListsRepository,
) : ViewModel() {

    /** Song count of each smart list, for the cards on top. */
    val smartCounts = combine(SmartList.entries.map { list -> smartLists.songs(list).map { list to it.size } }) {
        it.toMap()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val playlists = repository.getAllPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createPlaylist(name: String = "", defaultName: (Int) -> String = { "Playlist $it" }) {
        viewModelScope.launch { repository.createPlaylist(name, defaultName) }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch { repository.deletePlaylist(playlist.id) }
    }
}
