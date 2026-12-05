package com.musicplayer.player

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.musicplayer.domain.model.Song

internal const val EXTRA_DURATION = "duration"

/**
 * A playable item for [song]. The URI is duplicated into requestMetadata because Media3
 * strips localConfiguration when items cross from a MediaController to the session.
 */
fun Song.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifBlank { null })
                .setAlbumTitle(album)
                .setArtworkUri(albumArtUri)
                .setExtras(Bundle().apply { putLong(EXTRA_DURATION, duration) })
                .build()
        )
        .build()
