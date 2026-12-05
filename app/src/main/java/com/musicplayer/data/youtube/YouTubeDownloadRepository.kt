package com.musicplayer.data.youtube

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.data.PlaylistRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

enum class DownloadStatus { QUEUED, FETCHING_INFO, DOWNLOADING, DONE, FAILED }

/** Why a download failed; the UI shows a localized message. */
enum class DownloadError { AGE_RESTRICTED, GEO_BLOCKED, UNAVAILABLE, RATE_LIMITED, NETWORK, OTHER }

/** Where a finished download goes in an in-app playlist ([order] keeps the YouTube order). */
data class PlaylistTarget(val playlistId: Long, val order: Long)

data class DownloadItem(
    val id: Long,
    val url: String,
    val title: String? = null,
    val artist: String? = null,
    val thumbnailUrl: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f, // 0..1, or -1 when the size is unknown
    val error: DownloadError? = null,
    /** Technical detail (exception message), shown after the error when useful. */
    val errorDetail: String? = null,
    /** Known title/artist/cover from search or a playlist, used instead of parsing the video. */
    internal val hint: YouTubeVideo? = null,
    internal val target: PlaylistTarget? = null,
) {
    /** Same video regardless of link style (youtu.be, music.youtube.com, …). */
    val videoId: String? get() = YouTubeAudioSource.videoId(url)
    val isActive: Boolean get() = status != DownloadStatus.DONE && status != DownloadStatus.FAILED
}

/** What a shared link turned out to be. */
enum class SharedLinkResult { VIDEO_QUEUED, PLAYLIST, NOT_SUPPORTED }

/**
 * App-wide download queue. Runs in a singleton scope so downloads keep going while the
 * user moves between screens; [DownloadService] keeps the process alive (with a progress
 * notification) while anything is in the queue.
 */
@Singleton
class YouTubeDownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
    private val mediaStore: MediaStoreRepository,
    private val playlists: PlaylistRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val source by lazy { YouTubeAudioSource(okHttpClient) }
    private val parallel = Semaphore(2)
    private val nextId = AtomicLong(1)
    private val jobs = ConcurrentHashMap<Long, Job>()

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    /** Newest first. */
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val _sharedPlaylistUrl = MutableStateFlow<String?>(null)
    /** A playlist link shared into the app, waiting for the Download screen to show it. */
    val sharedPlaylistUrl: StateFlow<String?> = _sharedPlaylistUrl.asStateFlow()

    /** Pulls the first http(s) link out of shared text like "Check this out https://youtu.be/…". */
    fun extractUrl(text: String): String? =
        Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    fun linkKind(url: String): YouTubeLinkKind = source.linkKind(url)

    // ── Search & playlists (network; call from a coroutine) ─────────────────

    suspend fun search(query: String, songsOnly: Boolean): YouTubeSearchPage =
        withContext(Dispatchers.IO) { source.search(query, songsOnly) }

    suspend fun searchMore(page: YouTubeSearchPage): YouTubeSearchPage =
        withContext(Dispatchers.IO) { source.searchMore(page) }

    suspend fun fetchPlaylist(url: String): YouTubePlaylist =
        withContext(Dispatchers.IO) { source.fetchPlaylist(url) }

    // ── Queue ───────────────────────────────────────────────────────────────

    /** Text shared from another app: queues a video, or holds a playlist for confirmation. */
    fun handleSharedText(text: String): SharedLinkResult {
        val url = extractUrl(text.trim()) ?: text.trim()
        return when (linkKind(url)) {
            YouTubeLinkKind.VIDEO -> { enqueue(url); SharedLinkResult.VIDEO_QUEUED }
            YouTubeLinkKind.PLAYLIST -> { _sharedPlaylistUrl.value = url; SharedLinkResult.PLAYLIST }
            YouTubeLinkKind.OTHER -> SharedLinkResult.NOT_SUPPORTED
        }
    }

    fun consumeSharedPlaylist() {
        _sharedPlaylistUrl.value = null
    }

    /** Queues one video link. Returns false if it isn't a YouTube video link. */
    fun enqueue(rawUrl: String, hint: YouTubeVideo? = null, target: PlaylistTarget? = null): Boolean {
        val link = extractUrl(rawUrl.trim()) ?: rawUrl.trim()
        if (linkKind(link) != YouTubeLinkKind.VIDEO) return false
        val url = YouTubeAudioSource.canonicalVideoUrl(link) ?: link

        // Don't start the same video twice while it's still in progress.
        val videoId = YouTubeAudioSource.videoId(url)
        val running = _downloads.value.firstOrNull { it.isActive && (it.url == url || (videoId != null && it.videoId == videoId)) }
        if (running != null) return true

        val item = DownloadItem(
            id = nextId.getAndIncrement(),
            url = url,
            title = hint?.title,
            artist = hint?.artist,
            thumbnailUrl = hint?.thumbnailUrl,
            hint = hint,
            target = target,
        )
        _downloads.update { listOf(item) + it }
        start(item)
        return true
    }

    fun enqueue(video: YouTubeVideo): Boolean = enqueue(video.url, hint = video)

    /**
     * Queues every song of [playlist]. With [saveAsPlaylist], an in-app playlist with the
     * same name is created and each song is added (in YouTube order) as it finishes.
     */
    fun downloadPlaylist(playlist: YouTubePlaylist, saveAsPlaylist: Boolean) {
        scope.launch {
            val playlistId = if (saveAsPlaylist) {
                runCatching { playlists.createPlaylist(playlist.title) }.getOrNull()
            } else {
                null
            }
            val base = System.currentTimeMillis()
            withContext(Dispatchers.Main) {
                // Oldest-first insertion keeps the list in YouTube order on screen (newest on top).
                playlist.videos.asReversed().forEach { video ->
                    val index = playlist.videos.indexOf(video)
                    enqueue(video.url, hint = video, target = playlistId?.let { PlaylistTarget(it, base + index) })
                }
            }
        }
    }

    fun retry(id: Long) {
        val item = _downloads.value.find { it.id == id } ?: return
        update(id) { it.copy(status = DownloadStatus.QUEUED, progress = 0f, error = null, errorDetail = null) }
        start(item)
    }

    fun cancel(id: Long) {
        jobs.remove(id)?.cancel()
        _downloads.update { list -> list.filterNot { it.id == id } }
    }

    fun cancelAll() {
        _downloads.value.filter { it.isActive }.forEach { cancel(it.id) }
    }

    fun clearFinished() {
        _downloads.update { list -> list.filter { it.isActive } }
    }

    private fun start(item: DownloadItem) {
        jobs[item.id] = scope.launch { parallel.withPermit { run(item) } }
        // Keeps downloading with the app in the background, with a progress notification.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
    }

    private suspend fun run(item: DownloadItem) {
        val id = item.id
        try {
            update(id) { it.copy(status = DownloadStatus.FETCHING_INFO) }
            val hint = item.hint
            val audio = source.fetch(item.url, hint?.title, hint?.artist, hint?.thumbnailUrl)
            update(id) {
                it.copy(
                    title = audio.title,
                    artist = audio.artist,
                    thumbnailUrl = it.thumbnailUrl ?: audio.thumbnailUrl,
                    status = DownloadStatus.DOWNLOADING,
                )
            }

            // The poster: video thumbnail cropped to square, embedded as the song's cover art.
            // Optional — a missing thumbnail never fails the download.
            val cover = runCatching { source.fetchCover(audio)?.let(CoverArt::toSquareJpeg) }.getOrNull()
            val tags = Mp4Tags(
                title = audio.title,
                artist = audio.artist,
                // One album per download, so each song gets its own artwork in MediaStore
                // (songs sharing an album name would share one cover).
                album = audio.title,
                coverJpeg = cover,
            )

            val ctx = coroutineContext
            var lastReported = -1f
            val uri = mediaStore.saveAudio(
                title = audio.title,
                artist = audio.artist,
                extension = audio.extension,
                mimeType = audio.mimeType,
            ) { out ->
                // Embedded tags give the file its title, artist and poster in every music app.
                val target = if (audio.extension == "m4a") Mp4TaggingOutputStream(out, tags) else out
                source.download(
                    audio = audio,
                    out = target,
                    isCancelled = { !ctx.isActive },
                    onProgress = { p ->
                        // Throttle UI updates to ~1% steps.
                        if (p < 0 || p - lastReported >= 0.01f || p >= 1f) {
                            lastReported = p
                            update(id) { it.copy(progress = p) }
                        }
                    },
                )
                (target as? Mp4TaggingOutputStream)?.finish()
            }
            item.target?.let { addToPlaylist(it, uri) }
            update(id) { it.copy(status = DownloadStatus.DONE, progress = 1f) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            update(id) { it.copy(status = DownloadStatus.FAILED, error = e.toDownloadError(), errorDetail = e.message) }
        } finally {
            jobs.remove(id)
        }
    }

    private suspend fun addToPlaylist(target: PlaylistTarget, uri: Uri) {
        if (uri.scheme != "content") return // not indexed by MediaStore (rare, Android 8–9)
        val songId = runCatching { ContentUris.parseId(uri) }.getOrNull()?.takeIf { it >= 0 } ?: return
        runCatching { playlists.addSongAt(target.playlistId, songId, target.order) }
    }

    private fun update(id: Long, transform: (DownloadItem) -> DownloadItem) {
        _downloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun Throwable.toDownloadError(): DownloadError = when (this) {
        is AgeRestrictedContentException -> DownloadError.AGE_RESTRICTED
        is GeographicRestrictionException -> DownloadError.GEO_BLOCKED
        is ContentNotAvailableException -> DownloadError.UNAVAILABLE
        is ReCaptchaException -> DownloadError.RATE_LIMITED
        is IOException -> DownloadError.NETWORK
        else -> DownloadError.OTHER
    }
}
