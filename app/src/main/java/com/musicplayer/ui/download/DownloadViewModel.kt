package com.musicplayer.ui.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.R
import com.musicplayer.data.youtube.YouTubeDownloadRepository
import com.musicplayer.data.youtube.YouTubeLinkKind
import com.musicplayer.data.youtube.YouTubePlaylist
import com.musicplayer.data.youtube.YouTubeSearchPage
import com.musicplayer.data.youtube.YouTubeVideo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import javax.inject.Inject

/** What the text in the field is, which decides what the main button does. */
enum class InputKind { EMPTY, QUERY, VIDEO_LINK, PLAYLIST_LINK, UNSUPPORTED_LINK }

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(
        val query: String,
        val videos: List<YouTubeVideo>,
        val page: YouTubeSearchPage,
        val loadingMore: Boolean = false,
    ) : SearchState
    data class Failed(val message: Int) : SearchState // string resource
}

sealed interface PlaylistSheet {
    data class Loading(val url: String) : PlaylistSheet
    data class Loaded(val playlist: YouTubePlaylist) : PlaylistSheet
    data class Failed(val url: String, val message: Int) : PlaylistSheet
}

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val repository: YouTubeDownloadRepository,
) : ViewModel() {

    val downloads = repository.downloads

    private val _input = MutableStateFlow("")
    val input = _input.asStateFlow()

    private val _inputError = MutableStateFlow<Int?>(null) // string resource
    val inputError = _inputError.asStateFlow()

    /** Search YouTube Music songs (true) or all YouTube videos (false). */
    private val _songsOnly = MutableStateFlow(true)
    val songsOnly = _songsOnly.asStateFlow()

    private val _search = MutableStateFlow<SearchState>(SearchState.Idle)
    val search = _search.asStateFlow()

    private val _playlist = MutableStateFlow<PlaylistSheet?>(null)
    val playlist = _playlist.asStateFlow()

    private var searchJob: Job? = null
    private var playlistJob: Job? = null

    init {
        // A playlist link shared from YouTube: show it here for confirmation.
        viewModelScope.launch {
            repository.sharedPlaylistUrl.filterNotNull().collect { url ->
                repository.consumeSharedPlaylist()
                openPlaylist(url)
            }
        }
    }

    fun setInput(value: String) {
        _input.value = value
        _inputError.value = null
    }

    fun inputKind(text: String = _input.value): InputKind {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return InputKind.EMPTY
        val url = repository.extractUrl(trimmed)
            ?: trimmed.takeIf { it.startsWith("youtu", ignoreCase = true) || it.startsWith("www.", ignoreCase = true) || it.startsWith("music.youtube", ignoreCase = true) }
                ?.let { "https://$it" }
            ?: return InputKind.QUERY
        return when (repository.linkKind(url)) {
            YouTubeLinkKind.VIDEO -> InputKind.VIDEO_LINK
            YouTubeLinkKind.PLAYLIST -> InputKind.PLAYLIST_LINK
            YouTubeLinkKind.OTHER -> InputKind.UNSUPPORTED_LINK
        }
    }

    /** The main action: download a video link, open a playlist link, or search. */
    fun submit() {
        val text = _input.value.trim()
        val url = repository.extractUrl(text) ?: "https://$text"
        when (inputKind(text)) {
            InputKind.EMPTY -> _inputError.value = R.string.error_type_or_paste
            InputKind.UNSUPPORTED_LINK -> _inputError.value = R.string.error_not_youtube
            InputKind.VIDEO_LINK -> {
                repository.enqueue(url)
                _input.value = ""
            }
            InputKind.PLAYLIST_LINK -> {
                openPlaylist(url)
                _input.value = ""
            }
            InputKind.QUERY -> runSearch(text)
        }
    }

    fun setSongsOnly(value: Boolean) {
        if (_songsOnly.value == value) return
        _songsOnly.value = value
        // Re-run the current search with the new filter.
        (_search.value as? SearchState.Results)?.let { runSearch(it.query) }
    }

    private fun runSearch(query: String) {
        searchJob?.cancel()
        _search.value = SearchState.Loading
        searchJob = viewModelScope.launch {
            _search.value = try {
                val page = repository.search(query, _songsOnly.value)
                SearchState.Results(query, page.videos, page)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState.Failed(e.toMessage())
            }
        }
    }

    fun loadMore() {
        val current = _search.value as? SearchState.Results ?: return
        if (current.loadingMore || !current.page.hasMore) return
        _search.value = current.copy(loadingMore = true)
        searchJob = viewModelScope.launch {
            val more = runCatching { repository.searchMore(current.page) }.getOrNull()
            _search.update { state ->
                if (state !is SearchState.Results || state.query != current.query) return@update state
                if (more == null) state.copy(loadingMore = false)
                else state.copy(
                    videos = (state.videos + more.videos).distinctBy { it.url },
                    page = more,
                    loadingMore = false,
                )
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchState.Idle
    }

    fun download(video: YouTubeVideo) {
        repository.enqueue(video)
    }

    // ── Playlists ───────────────────────────────────────────────────────────

    fun openPlaylist(url: String) {
        playlistJob?.cancel()
        _playlist.value = PlaylistSheet.Loading(url)
        playlistJob = viewModelScope.launch {
            _playlist.value = try {
                val playlist = repository.fetchPlaylist(url)
                if (playlist.videos.isEmpty()) PlaylistSheet.Failed(url, R.string.playlist_empty_or_private)
                else PlaylistSheet.Loaded(playlist)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PlaylistSheet.Failed(url, e.toMessage())
            }
        }
    }

    fun retryPlaylist() {
        (_playlist.value as? PlaylistSheet.Failed)?.let { openPlaylist(it.url) }
    }

    fun dismissPlaylist() {
        playlistJob?.cancel()
        _playlist.value = null
    }

    fun downloadPlaylist(saveAsPlaylist: Boolean) {
        val loaded = _playlist.value as? PlaylistSheet.Loaded ?: return
        repository.downloadPlaylist(loaded.playlist, saveAsPlaylist)
        _playlist.value = null
    }

    // ── Queue ───────────────────────────────────────────────────────────────

    fun retry(id: Long) = repository.retry(id)
    fun cancel(id: Long) = repository.cancel(id)
    fun clearFinished() = repository.clearFinished()

    private fun Exception.toMessage(): Int = when (this) {
        is ReCaptchaException -> R.string.err_rate_limited
        is IOException -> R.string.err_network
        else -> R.string.err_generic
    }
}
