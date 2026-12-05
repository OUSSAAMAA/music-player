package com.musicplayer.player

import androidx.media3.common.util.UnstableApi
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.musicplayer.MainActivity
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.data.SmartListsRepository
import com.musicplayer.widget.NowPlayingWidget
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

// Foreground service that keeps ExoPlayer alive when the app is in the background.
// Android requires a foreground service for background audio playback.
//
// The player is created here and released in onDestroy. It used to be a Hilt @Singleton,
// which meant that once the service was destroyed (e.g. app swiped away) the *released*
// singleton was handed to the next service instance and nothing would play until the
// process was killed.
//
// Besides playback, the service owns everything that must keep working with the UI closed:
// resume-where-you-left-off, the sleep timer, play counts and the home-screen widget.
// UnstableApi: playback resumption, session extras and pauseAtEndOfMediaItems.
@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicService : MediaSessionService() {

    @Inject lateinit var mediaStore: MediaStoreRepository
    @Inject lateinit var smartLists: SmartListsRepository
    @Inject lateinit var stateStore: PlaybackStateStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(playerListener)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        restoreLastQueue()
        tick()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    // App swiped away from recents: keep playing if music is on, otherwise shut down cleanly.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveState()
        cancelSleepTimer(publish = false)
        updateWidget(forceNotPlaying = true)
        scope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    // ── Resume where you left off ─────────────────────────────────────────

    private fun saveState() {
        val count = player.mediaItemCount
        if (count == 0) return
        stateStore.save(
            SavedPlayback(
                queueIds = (0 until count).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() },
                currentId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: -1L,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
            )
        )
    }

    /** The saved queue as playable items, skipping songs deleted since. */
    private suspend fun loadSavedItems(): Pair<SavedPlayback, MediaItemsWithStartPosition>? {
        val saved = stateStore.load() ?: return null
        val byId = runCatching { mediaStore.getAllSongs() }.getOrNull()
            ?.associateBy { it.id } ?: return null
        val songs = saved.queueIds.mapNotNull { byId[it] }
        if (songs.isEmpty()) return null
        val index = songs.indexOfFirst { it.id == saved.currentId }
        return saved to MediaItemsWithStartPosition(
            songs.map { it.toMediaItem() },
            index.coerceAtLeast(0),
            if (index >= 0) saved.positionMs else 0L,
        )
    }

    /** Loads the last queue paused at the saved position, so the mini player is ready to go. */
    private fun restoreLastQueue() = scope.launch {
        val (saved, items) = loadSavedItems() ?: return@launch
        // Something may already have been queued (a tap, a headset button) while we read.
        if (player.mediaItemCount > 0) return@launch
        player.shuffleModeEnabled = saved.shuffle
        player.repeatMode = saved.repeatMode
        player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
        player.prepare()
    }

    // ── Periodic work: progress saving and play counting ──────────────────

    private var countedItem: MediaItem? = null
    private var lastSaveAt = 0L

    private fun tick() = scope.launch {
        while (isActive) {
            delay(1_000)
            if (!player.isPlaying) continue
            val item = player.currentMediaItem ?: continue

            // A play counts after 30 s, or half of a shorter song — once per time it starts.
            val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
            if (countedItem !== item && player.currentPosition >= minOf(30_000L, duration / 2)) {
                countedItem = item
                item.mediaId.toLongOrNull()?.let { id ->
                    launch(Dispatchers.IO) { runCatching { smartLists.recordPlay(id) } }
                }
            }

            val now = System.currentTimeMillis()
            if (now - lastSaveAt >= 10_000L) {
                lastSaveAt = now
                saveState()
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            countedItem = null // the next item (or a repeat of this one) can be counted again
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && sleepEndOfSong) {
                cancelSleepTimer() // "end of song" timer just did its job
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                saveState()
            }
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                updateWidget()
            }
        }
    }

    // ── Widget ────────────────────────────────────────────────────────────

    private var widgetJob: Job? = null

    private fun updateWidget(forceNotPlaying: Boolean = false) {
        val item = player.currentMediaItem
        val info = item?.let {
            NowPlayingInfo(
                title = it.mediaMetadata.title?.toString().orEmpty(),
                artist = it.mediaMetadata.artist?.toString().orEmpty(),
                artUri = it.mediaMetadata.artworkUri,
                isPlaying = !forceNotPlaying && player.playWhenReady &&
                    player.playbackState != Player.STATE_ENDED,
            )
        }
        stateStore.saveNowPlaying(info)
        val context = applicationContext
        if (forceNotPlaying) {
            // Service is going away: no coroutine; the widget reloads its art itself.
            NowPlayingWidget.refresh(context)
            return
        }
        widgetJob?.cancel()
        widgetJob = scope.launch {
            NowPlayingWidget.push(context, info)
        }
    }

    // ── Sleep timer ───────────────────────────────────────────────────────

    private var sleepJob: Job? = null
    private var sleepEndAt = 0L
    private var sleepEndOfSong = false

    private fun setSleepTimer(minutes: Int) {
        cancelSleepTimer(publish = false)
        when {
            minutes > 0 -> {
                sleepEndAt = System.currentTimeMillis() + minutes * 60_000L
                sleepJob = scope.launch {
                    delay((sleepEndAt - System.currentTimeMillis() - SleepTimer.FADE_MS).coerceAtLeast(0))
                    fadeOutAndPause()
                    sleepJob = null
                    sleepEndAt = 0L
                    publishSleepTimer()
                }
            }
            minutes == SleepTimer.END_OF_SONG -> {
                sleepEndOfSong = true
                player.pauseAtEndOfMediaItems = true
            }
        }
        publishSleepTimer()
    }

    private suspend fun fadeOutAndPause() {
        val steps = 40
        val start = player.volume
        try {
            for (i in 1..steps) {
                delay(SleepTimer.FADE_MS / steps)
                player.volume = start * (1f - i.toFloat() / steps)
            }
            player.pause()
        } finally {
            // Also when cancelled mid-fade: never leave the player quiet.
            withContext(NonCancellable) { player.volume = start }
        }
    }

    private fun cancelSleepTimer(publish: Boolean = true) {
        sleepJob?.cancel() // the fade's finally block restores the volume
        sleepJob = null
        sleepEndAt = 0L
        if (sleepEndOfSong) {
            sleepEndOfSong = false
            player.pauseAtEndOfMediaItems = false
        }
        if (publish) publishSleepTimer()
    }

    private fun publishSleepTimer() {
        mediaSession?.setSessionExtras(Bundle().apply {
            putLong(SleepTimer.EXTRA_END_AT, sleepEndAt)
            putBoolean(SleepTimer.EXTRA_END_OF_SONG, sleepEndOfSong)
        })
    }

    // ── Session callback ──────────────────────────────────────────────────

    private inner class SessionCallback : MediaSession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.accept(
            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SleepTimer.command)
                .build(),
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
        )

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == SleepTimer.ACTION) {
                setSleepTimer(args.getInt(SleepTimer.ARG_MINUTES, SleepTimer.OFF))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        // Media items sent from a controller may arrive without their playable URI
        // (Media3 strips localConfiguration over IPC). Rebuild it from requestMetadata.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else item.buildUpon().setUri(item.requestMetadata.mediaUri).build()
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        // "Play" from a headset, the widget or the system's media resume card when nothing
        // is loaded (e.g. after a reboot): continue the last queue.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaItemsWithStartPosition>()
            scope.launch {
                val loaded = loadSavedItems()
                if (loaded == null) {
                    future.setException(UnsupportedOperationException("Nothing to resume"))
                } else {
                    player.shuffleModeEnabled = loaded.first.shuffle
                    player.repeatMode = loaded.first.repeatMode
                    future.set(loaded.second)
                }
            }
            return future
        }
    }
}
