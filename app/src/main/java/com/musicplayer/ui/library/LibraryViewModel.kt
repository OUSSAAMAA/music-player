package com.musicplayer.ui.library

import android.content.IntentSender
import androidx.annotation.StringRes
import com.musicplayer.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.data.FavoritesRepository
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.data.PlaylistRepository
import com.musicplayer.domain.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SortOrder(@StringRes val label: Int) {
    TITLE(R.string.sort_title),
    ARTIST(R.string.sort_artist),
    ALBUM(R.string.sort_album),
    DATE_ADDED(R.string.sort_date_added),
    DURATION(R.string.sort_duration),
}

sealed interface LibraryEvent {
    data class RequestSystemDelete(val intentSender: IntentSender) : LibraryEvent
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: MediaStoreRepository,
    private val playlistRepository: PlaylistRepository,
    private val favoritesRepository: FavoritesRepository,
) : ViewModel() {

    // Live list: refreshes by itself after downloads, deletions, or the permission grant.
    private val _rawSongs = repository.songs
    private val _searchQuery = MutableStateFlow("")
    private val _sortOrder = MutableStateFlow(SortOrder.TITLE)

    val searchQuery = _searchQuery.asStateFlow()
    val sortOrder = _sortOrder.asStateFlow()

    val songs: kotlinx.coroutines.flow.StateFlow<List<Song>> =
        combine(_rawSongs, _searchQuery, _sortOrder) { raw, query, sort ->
            raw.filter { song ->
                query.isBlank() ||
                song.title.contains(query, ignoreCase = true) ||
                song.artist.contains(query, ignoreCase = true) ||
                song.album.contains(query, ignoreCase = true)
            }.sortedWith(comparatorFor(sort))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isLoading = repository.songs
        .map { false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val favoriteIds = favoritesRepository.favoriteIds
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds = _selectedIds.asStateFlow()

    val isSelectionMode = _selectedIds
        .map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _events = MutableSharedFlow<LibraryEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<LibraryEvent> = _events

    /** Re-query MediaStore (e.g. right after the storage permission is granted). */
    fun loadSongs() = repository.refresh()

    fun toggleFavorite(song: Song) {
        viewModelScope.launch { favoritesRepository.toggle(song.id) }
    }

    fun setSearchQuery(query: String) { _searchQuery.value = query }

    fun setSortOrder(order: SortOrder) { _sortOrder.value = order }

    fun toggleSelection(id: Long) {
        _selectedIds.update { current -> if (id in current) current - id else current + id }
    }

    fun selectAll() {
        _selectedIds.value = songs.value.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun requestDelete() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val intentSender = repository.deleteSongs(ids)
            if (intentSender != null) {
                _events.emit(LibraryEvent.RequestSystemDelete(intentSender))
            } else {
                clearSelection() // MediaStore observer refreshes the list
            }
        }
    }

    fun onSystemDeleteConfirmed() {
        clearSelection()
        loadSongs()
    }

    fun addSelectedToFavorites() {
        val ids = _selectedIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val current = favoriteIds.value
            ids.filterNot { it in current }.forEach { favoritesRepository.toggle(it) }
            clearSelection()
        }
    }

    fun addSelectedToPlaylist(playlistId: Long) {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.addSongsToPlaylist(playlistId, ids)
            clearSelection()
        }
    }

    private fun comparatorFor(sort: SortOrder): Comparator<Song> = when (sort) {
        SortOrder.TITLE      -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        SortOrder.ARTIST     -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
        SortOrder.ALBUM      -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.album }
        SortOrder.DATE_ADDED -> compareByDescending { it.dateAdded }
        SortOrder.DURATION   -> compareByDescending { it.duration }
    }
}
