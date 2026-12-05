package com.musicplayer.ui.playlists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.data.FavoritesRepository
import com.musicplayer.data.SmartList
import com.musicplayer.data.SmartListsRepository
import com.musicplayer.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SmartListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    smartLists: SmartListsRepository,
    private val favorites: FavoritesRepository,
) : ViewModel() {

    val list: SmartList = SmartList.valueOf(checkNotNull(savedStateHandle["list"]))

    /** null until the first load, so the screen doesn't flash "empty". */
    val songs = smartLists.songs(list)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as List<Song>?)

    val favoriteIds = favorites.favoriteIds.map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleFavorite(song: Song) {
        viewModelScope.launch { favorites.toggle(song.id) }
    }
}
