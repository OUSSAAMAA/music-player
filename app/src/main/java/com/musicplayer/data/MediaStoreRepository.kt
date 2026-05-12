package com.musicplayer.data

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.musicplayer.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun getAllSongs(): List<Song> = withContext(Dispatchers.IO) {
        val songs = mutableListOf<Song>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol         = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol      = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol     = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol      = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol   = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdCol    = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val dateAddedCol  = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

            while (cursor.moveToNext()) {
                val id      = cursor.getLong(idCol)
                val albumId = cursor.getLong(albumIdCol)
                songs += Song(
                    id          = id,
                    title       = cursor.getString(titleCol),
                    artist      = cursor.getString(artistCol),
                    album       = cursor.getString(albumCol),
                    duration    = cursor.getLong(durationCol),
                    uri         = ContentUris.withAppendedId(collection, id),
                    albumArtUri = Uri.parse("content://media/external/audio/albumart/$albumId"),
                    dateAdded   = cursor.getLong(dateAddedCol),
                )
            }
        }
        songs
    }

    // Returns an IntentSender on API 30+ (caller must launch the system dialog).
    // On API 26-29 the files are deleted directly and null is returned.
    suspend fun deleteSongs(ids: List<Long>): IntentSender? = withContext(Dispatchers.IO) {
        val uris = ids.map {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        } else {
            uris.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
            null
        }
    }
}
