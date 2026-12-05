package com.musicplayer.player

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** What was playing when the app was last closed, so the next start can pick up there. */
data class SavedPlayback(
    val queueIds: List<Long>,
    val currentId: Long,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
)

/** Shown by the home-screen widget, including before the player service is running. */
data class NowPlayingInfo(
    val title: String,
    val artist: String,
    val artUri: Uri?,
    val isPlaying: Boolean,
)

@Singleton
class PlaybackStateStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences("playback_state", Context.MODE_PRIVATE)

    fun save(state: SavedPlayback) = prefs.edit {
        putString(KEY_QUEUE, state.queueIds.joinToString(","))
        putLong(KEY_CURRENT, state.currentId)
        putLong(KEY_POSITION, state.positionMs)
        putBoolean(KEY_SHUFFLE, state.shuffle)
        putInt(KEY_REPEAT, state.repeatMode)
    }

    fun load(): SavedPlayback? {
        val ids = prefs.getString(KEY_QUEUE, null)
            ?.split(',')?.mapNotNull { it.toLongOrNull() }
            .orEmpty()
        if (ids.isEmpty()) return null
        return SavedPlayback(
            queueIds = ids,
            currentId = prefs.getLong(KEY_CURRENT, ids.first()),
            positionMs = prefs.getLong(KEY_POSITION, 0L),
            shuffle = prefs.getBoolean(KEY_SHUFFLE, false),
            repeatMode = prefs.getInt(KEY_REPEAT, 0),
        )
    }

    fun saveNowPlaying(info: NowPlayingInfo?) = prefs.edit {
        if (info == null) {
            remove(KEY_TITLE); remove(KEY_ARTIST); remove(KEY_ART)
        } else {
            putString(KEY_TITLE, info.title)
            putString(KEY_ARTIST, info.artist)
            putString(KEY_ART, info.artUri?.toString())
        }
        putBoolean(KEY_PLAYING, info?.isPlaying == true)
    }

    fun nowPlaying(): NowPlayingInfo? {
        val title = prefs.getString(KEY_TITLE, null) ?: return null
        return NowPlayingInfo(
            title = title,
            artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
            artUri = prefs.getString(KEY_ART, null)?.let(Uri::parse),
            // After a reboot nothing is playing, whatever was saved.
            isPlaying = false,
        )
    }

    private companion object {
        const val KEY_QUEUE = "queue"
        const val KEY_CURRENT = "current"
        const val KEY_POSITION = "position"
        const val KEY_SHUFFLE = "shuffle"
        const val KEY_REPEAT = "repeat"
        const val KEY_TITLE = "np_title"
        const val KEY_ARTIST = "np_artist"
        const val KEY_ART = "np_art"
        const val KEY_PLAYING = "np_playing"
    }
}
