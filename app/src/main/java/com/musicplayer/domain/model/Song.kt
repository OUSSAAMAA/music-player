package com.musicplayer.domain.model

import android.net.Uri

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long, // milliseconds
    val uri: Uri,
    val albumArtUri: Uri?,
    val dateAdded: Long = 0L, // seconds since epoch (from MediaStore)
)
