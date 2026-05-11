package com.musicplayer.ui.player

import android.content.ComponentName
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.domain.model.Song
import com.musicplayer.player.MusicService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlayerState(
    val currentSong: Song? = null,
    val isPlaying: Boolean = false,
    val currentPosition: Long = 0L,
    val duration: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MediaStoreRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private var songMap: Map<String, Song> = emptyMap()
    private var playlist: List<Song> = emptyList()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val song = mediaItem?.localConfiguration?.uri?.toString()?.let { songMap[it] }
            _state.value = _state.value.copy(
                currentSong = song,
                duration = controller?.duration?.coerceAtLeast(0L) ?: 0L,
                hasPrevious = controller?.hasPreviousMediaItem() == true,
                hasNext = controller?.hasNextMediaItem() == true,
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _state.value = _state.value.copy(
                    duration = controller?.duration?.coerceAtLeast(0L) ?: 0L,
                )
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.value = _state.value.copy(shuffleEnabled = shuffleModeEnabled)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.value = _state.value.copy(repeatMode = repeatMode)
        }
    }

    init {
        connectToService()
        pollProgress()
    }

    private fun connectToService() {
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync()
        controllerFuture?.addListener({
            controller = controllerFuture?.get()
            controller?.addListener(playerListener)
            loadPlaylist()
        }, MoreExecutors.directExecutor())
    }

    private fun loadPlaylist() {
        viewModelScope.launch {
            playlist = repository.getAllSongs()
            songMap = playlist.associateBy { it.uri.toString() }
        }
    }

    fun playSong(song: Song, queue: List<Song> = emptyList()) {
        val activeQueue = queue.ifEmpty { playlist }
        val startIndex = activeQueue.indexOf(song).coerceAtLeast(0)
        // Keep songMap in sync so onMediaItemTransition can resolve the song title
        songMap = activeQueue.associateBy { it.uri.toString() }
        controller?.apply {
            setMediaItems(activeQueue.map { MediaItem.fromUri(it.uri) }, startIndex, 0L)
            prepare()
            play()
        }
        _state.value = _state.value.copy(
            currentSong = song,
            isPlaying = true,
            hasPrevious = startIndex > 0,
            hasNext = startIndex < activeQueue.lastIndex,
        )
    }

    fun togglePlayPause() {
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun skipNext() {
        controller?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        if ((controller?.currentPosition ?: 0L) > 3_000L) controller?.seekTo(0L)
        else controller?.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        _state.value = _state.value.copy(currentPosition = positionMs)
    }

    fun toggleShuffle() {
        val new = !_state.value.shuffleEnabled
        controller?.shuffleModeEnabled = new
        _state.value = _state.value.copy(shuffleEnabled = new)
    }

    fun cycleRepeat() {
        val new = when (_state.value.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller?.repeatMode = new
        _state.value = _state.value.copy(repeatMode = new)
    }

    private fun pollProgress() {
        viewModelScope.launch {
            while (true) {
                delay(500)
                _state.value = _state.value.copy(
                    currentPosition = controller?.currentPosition ?: 0L,
                )
            }
        }
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
