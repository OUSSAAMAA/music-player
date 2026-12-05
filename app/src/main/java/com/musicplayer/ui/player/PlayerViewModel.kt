package com.musicplayer.ui.player

import androidx.media3.common.util.UnstableApi
import com.musicplayer.player.toMediaItem
import com.musicplayer.player.SleepTimerState
import com.musicplayer.player.SleepTimer
import com.musicplayer.player.EXTRA_DURATION
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.musicplayer.data.FavoritesRepository
import com.musicplayer.domain.model.Song
import com.musicplayer.player.MusicService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PlayerState(
    val currentSong: Song? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPosition: Long = 0L,
    val duration: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = 0,
    val error: PlayerMessage? = null,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
)

/** One-off messages for the snackbar; the UI turns them into localized text. */
sealed interface PlayerMessage {
    data class CantPlay(val title: String) : PlayerMessage
    data object Unavailable : PlayerMessage
}

// UnstableApi: MediaController.sessionExtras (sleep timer state).
@androidx.annotation.OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val favoritesRepository: FavoritesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    val favoriteIds = favoritesRepository.favoriteIds
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private var controller: MediaController? = null
    private var connecting: Deferred<MediaController>? = null

    // mediaId -> Song, so items coming back from the session can be mapped to full Song objects.
    private val songCache = mutableMapOf<String, Song>()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // One place to keep the UI in sync — covers item transitions, timeline
            // changes, play/pause, buffering, shuffle and repeat.
            syncFrom(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            val ctrl = controller ?: return
            _state.update { it.copy(error = PlayerMessage.CantPlay(it.currentSong?.title.orEmpty())) }
            // Skip the broken file instead of leaving the player stuck.
            if (ctrl.hasNextMediaItem()) {
                ctrl.seekToNextMediaItem()
                ctrl.prepare()
                ctrl.play()
            }
        }
    }

    init {
        // Connect eagerly so the first tap plays immediately, and so that reopening the app
        // while music plays in the background restores the mini player.
        viewModelScope.launch { runCatching { awaitController() } }
        pollProgress()
    }

    // ── Connection ──────────────────────────────────────────────────────────

    /**
     * Returns a connected controller, (re)connecting if needed. Callers suspend until the
     * connection is ready instead of their command being silently dropped — which is what
     * made songs sometimes not start when tapped right after opening the app.
     */
    private suspend fun awaitController(): MediaController {
        controller?.takeIf { it.isConnected }?.let { return it }
        connecting?.takeIf { it.isActive }?.let { return it.await() }
        val job = viewModelScope.async { connect() }
        connecting = job
        return job.await()
    }

    private suspend fun connect(): MediaController {
        controller?.let {
            it.removeListener(playerListener)
            it.release()
        }
        controller = null

        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        val ctrl = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: android.os.Bundle) {
                    _state.update { it.copy(sleepTimer = SleepTimerState.from(extras)) }
                }

                override fun onDisconnected(controller: MediaController) {
                    // Service died — next command will reconnect.
                    if (this@PlayerViewModel.controller === controller) {
                        this@PlayerViewModel.controller = null
                    }
                }
            })
            .buildAsync()
            .await()

        ctrl.addListener(playerListener)
        controller = ctrl
        syncFrom(ctrl)
        _state.update { it.copy(sleepTimer = SleepTimerState.from(ctrl.sessionExtras)) }
        return ctrl
    }

    /** Runs [block] once a controller is available; reports an error if it can't connect. */
    private fun withController(block: (MediaController) -> Unit) {
        viewModelScope.launch {
            val ctrl = try {
                awaitController()
            } catch (e: Exception) {
                // One retry — the service may have been mid-restart.
                delay(300)
                runCatching { awaitController() }.getOrElse {
                    _state.update { s -> s.copy(error = PlayerMessage.Unavailable) }
                    return@launch
                }
            }
            block(ctrl)
        }
    }

    // ── Commands ────────────────────────────────────────────────────────────

    /** Plays [song] with [queue] as the play queue (the list the song was tapped in). */
    fun playSong(song: Song, queue: List<Song>, shuffle: Boolean = false) {
        val activeQueue = queue.ifEmpty { listOf(song) }
        val startIndex = activeQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        activeQueue.forEach { songCache[it.mediaId] = it }

        // Optimistic UI update so the player opens on the right song immediately.
        _state.update {
            it.copy(
                currentSong = song,
                isPlaying = true,
                currentPosition = 0L,
                duration = song.duration,
                queue = activeQueue,
                currentIndex = startIndex,
                hasPrevious = startIndex > 0,
                hasNext = startIndex < activeQueue.lastIndex,
                error = null,
            )
        }

        withController { ctrl ->
            ctrl.shuffleModeEnabled = shuffle
            ctrl.setMediaItems(activeQueue.map { it.toMediaItem() }, startIndex, 0L)
            ctrl.prepare()
            ctrl.play()
        }
    }

    fun shuffleAll(queue: List<Song>) {
        if (queue.isEmpty()) return
        playSong(queue.random(), queue, shuffle = true)
    }

    fun togglePlayPause() = withController { ctrl ->
        when {
            ctrl.isPlaying -> ctrl.pause()
            ctrl.playbackState == Player.STATE_IDLE -> { ctrl.prepare(); ctrl.play() }
            ctrl.playbackState == Player.STATE_ENDED -> { ctrl.seekToDefaultPosition(0); ctrl.play() }
            else -> ctrl.play()
        }
    }

    fun skipNext() = withController { it.seekToNextMediaItem() }

    fun skipPrevious() = withController { ctrl ->
        if (ctrl.currentPosition > 3_000L) ctrl.seekTo(0L) else ctrl.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        _state.update { it.copy(currentPosition = positionMs) }
        withController { it.seekTo(positionMs) }
    }

    fun toggleShuffle() {
        val new = !_state.value.shuffleEnabled
        _state.update { it.copy(shuffleEnabled = new) }
        withController { it.shuffleModeEnabled = new }
    }

    fun cycleRepeat() {
        val new = when (_state.value.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _state.update { it.copy(repeatMode = new) }
        withController { it.repeatMode = new }
    }

    fun jumpToQueueItem(index: Int) = withController { ctrl ->
        ctrl.seekToDefaultPosition(index)
        ctrl.play()
    }

    fun removeFromQueue(index: Int) = withController { it.removeMediaItem(index) }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch { favoritesRepository.toggle(song.id) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Minutes until playback fades out; [SleepTimer.END_OF_SONG] or [SleepTimer.OFF]. */
    fun setSleepTimer(minutes: Int) = withController {
        it.sendCustomCommand(SleepTimer.command, SleepTimer.args(minutes))
    }

    // ── State sync ──────────────────────────────────────────────────────────

    private fun syncFrom(player: Player) {
        val queue = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() }
        _state.update {
            it.copy(
                currentSong = player.currentMediaItem?.toSong(),
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                currentPosition = player.currentPosition.coerceAtLeast(0L),
                duration = player.duration.takeIf { d -> d > 0 }
                    ?: player.currentMediaItem?.toSong()?.duration ?: 0L,
                hasPrevious = player.hasPreviousMediaItem(),
                hasNext = player.hasNextMediaItem(),
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                queue = queue,
                currentIndex = player.currentMediaItemIndex,
            )
        }
    }

    private fun MediaItem.toSong(): Song = songCache[mediaId] ?: Song(
        // Fallback for items queued by a previous app session (service outlived the UI).
        id = mediaId.toLongOrNull() ?: -1L,
        title = mediaMetadata.title?.toString() ?: "Unknown",
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString() ?: "",
        duration = mediaMetadata.extras?.getLong(EXTRA_DURATION) ?: 0L,
        uri = localConfiguration?.uri ?: requestMetadata.mediaUri ?: Uri.EMPTY,
        albumArtUri = mediaMetadata.artworkUri,
    ).also { songCache[mediaId] = it }

    private fun pollProgress() {
        viewModelScope.launch {
            while (true) {
                delay(500)
                val ctrl = controller?.takeIf { it.isConnected } ?: continue
                if (!ctrl.isPlaying) continue
                _state.update {
                    it.copy(
                        currentPosition = ctrl.currentPosition,
                        duration = ctrl.duration.takeIf { d -> d > 0 } ?: it.duration,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
    }
}

private val Song.mediaId: String get() = id.toString()

private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { cont ->
    addListener({
        try {
            cont.resume(get())
        } catch (e: java.util.concurrent.ExecutionException) {
            cont.resumeWithException(e.cause ?: e)
        } catch (e: Exception) {
            cont.resumeWithException(e)
        }
    }, MoreExecutors.directExecutor())
    cont.invokeOnCancellation { cancel(false) }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    // Locale.ROOT: same digits everywhere, matching the song counts.
    return String.format(java.util.Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}
