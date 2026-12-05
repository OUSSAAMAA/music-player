package com.musicplayer.data

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.musicplayer.domain.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(FlowPreview::class)
@Singleton
class MediaStoreRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manualRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * All songs on the device, re-queried automatically whenever MediaStore changes
     * (new download, deletion, files copied over USB…) or [refresh] is called.
     */
    val songs: SharedFlow<List<Song>> =
        merge(observeMediaStoreChanges(), manualRefresh)
            .onStart { emit(Unit) }
            .debounce(250)
            .map { runCatching { getAllSongs() }.getOrDefault(emptyList()) }
            .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** Force a re-query, e.g. right after the storage permission is granted. */
    fun refresh() {
        manualRefresh.tryEmit(Unit)
    }

    private fun observeMediaStoreChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer,
        )
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }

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
                    title       = cursor.getString(titleCol) ?: "Unknown",
                    artist      = cursor.getString(artistCol)?.takeUnless { it == "<unknown>" }.orEmpty(), // UI shows "Unknown artist"
                    album       = cursor.getString(albumCol) ?: "",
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

    /**
     * Saves an audio stream into the public `Music/MusicPlayer` folder so it shows up in
     * this app's library (and any other music app). [writeTo] copies the bytes.
     *
     * Returns the song's MediaStore URI (its id is the library song id), or on Android 8–9
     * a file URI if the media scan didn't index it.
     */
    suspend fun saveAudio(
        title: String,
        artist: String,
        extension: String,
        mimeType: String,
        writeTo: suspend (java.io.OutputStream) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val fileName = "${title.toSafeFileName()}.$extension"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$DOWNLOAD_FOLDER")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: error("Couldn't create the file in Music/$DOWNLOAD_FOLDER")
            try {
                resolver.openOutputStream(uri)?.use { writeTo(it) }
                    ?: error("Couldn't open the file for writing")
                // Publishing triggers a media scan that reads title/artist/cover from the
                // file's embedded tags (see Mp4TaggingOutputStream). Re-applying the values
                // covers files without tags (WebM fallback) on Android versions that allow it.
                resolver.update(uri, ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }, null, null)
                runCatching {
                    resolver.update(uri, ContentValues().apply {
                        put(MediaStore.Audio.Media.TITLE, title)
                        put(MediaStore.Audio.Media.ARTIST, artist)
                    }, null, null)
                }
                uri
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            // Android 8–9: write directly (needs WRITE_EXTERNAL_STORAGE), then index it.
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), DOWNLOAD_FOLDER)
            dir.mkdirs()
            var file = File(dir, fileName)
            var n = 1
            while (file.exists()) file = File(dir, "${title.toSafeFileName()} (${n++}).$extension")
            try {
                file.outputStream().use { writeTo(it) }
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
            // Wait for the scan so the caller gets the MediaStore id (e.g. to add it to a playlist).
            withTimeoutOrNull(15_000) {
                suspendCancellableCoroutine { cont ->
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType)) { _, uri ->
                        if (cont.isActive) cont.resume(uri)
                    }
                }
            } ?: Uri.fromFile(file)
        }
    }

    companion object {
        const val DOWNLOAD_FOLDER = "MusicPlayer"
    }
}

private fun String.toSafeFileName(): String =
    replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().take(120).ifBlank { "audio" }
