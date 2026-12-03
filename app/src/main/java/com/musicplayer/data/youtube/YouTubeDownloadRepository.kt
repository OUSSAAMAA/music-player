package com.musicplayer.data.youtube

import com.musicplayer.data.MediaStoreRepository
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

data class DownloadItem(
    val id: Long,
    val url: String,
    val title: String? = null,
    val artist: String? = null,
    val thumbnailUrl: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f, // 0..1, or -1 when the size is unknown
    val error: String? = null,
)

/**
 * App-wide download queue. Lives in a singleton scope so downloads keep going while the
 * user moves between screens (they stop if Android kills the app process).
 */
@Singleton
class YouTubeDownloadRepository @Inject constructor(
    okHttpClient: OkHttpClient,
    private val mediaStore: MediaStoreRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val source by lazy { YouTubeAudioSource(okHttpClient) }
    private val parallel = Semaphore(2)
    private val nextId = AtomicLong(1)
    private val jobs = ConcurrentHashMap<Long, Job>()

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    /** Newest first. */
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    /** Pulls the first http(s) link out of shared text like "Check this out https://youtu.be/…". */
    fun extractUrl(text: String): String? =
        Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    fun isSupported(url: String): Boolean = source.isYouTubeUrl(url)

    /** Returns false if the URL isn't a YouTube video link. */
    fun enqueue(rawUrl: String): Boolean {
        val url = extractUrl(rawUrl.trim()) ?: rawUrl.trim()
        if (!isSupported(url)) return false

        // Don't start the same link twice while it's still in progress.
        if (_downloads.value.any { it.url == url && it.status != DownloadStatus.FAILED && it.status != DownloadStatus.DONE }) {
            return true
        }

        val id = nextId.getAndIncrement()
        _downloads.update { listOf(DownloadItem(id = id, url = url)) + it }
        jobs[id] = scope.launch { parallel.withPermit { run(id, url) } }
        return true
    }

    fun retry(id: Long) {
        val item = _downloads.value.find { it.id == id } ?: return
        update(id) { it.copy(status = DownloadStatus.QUEUED, progress = 0f, error = null) }
        jobs[id] = scope.launch { parallel.withPermit { run(id, item.url) } }
    }

    fun cancel(id: Long) {
        jobs.remove(id)?.cancel()
        _downloads.update { list -> list.filterNot { it.id == id } }
    }

    fun clearFinished() {
        _downloads.update { list ->
            list.filter { it.status != DownloadStatus.DONE && it.status != DownloadStatus.FAILED }
        }
    }

    private suspend fun run(id: Long, url: String) {
        try {
            update(id) { it.copy(status = DownloadStatus.FETCHING_INFO) }
            val audio = source.fetch(url)
            update(id) {
                it.copy(
                    title = audio.title,
                    artist = audio.artist,
                    thumbnailUrl = audio.thumbnailUrl,
                    status = DownloadStatus.DOWNLOADING,
                )
            }

            val ctx = coroutineContext
            var lastReported = -1f
            mediaStore.saveAudio(
                title = audio.title,
                artist = audio.artist,
                extension = audio.extension,
                mimeType = audio.mimeType,
            ) { out ->
                source.download(
                    audio = audio,
                    out = out,
                    isCancelled = { !ctx.isActive },
                    onProgress = { p ->
                        // Throttle UI updates to ~1% steps.
                        if (p < 0 || p - lastReported >= 0.01f || p >= 1f) {
                            lastReported = p
                            update(id) { it.copy(progress = p) }
                        }
                    },
                )
            }
            update(id) { it.copy(status = DownloadStatus.DONE, progress = 1f) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            update(id) { it.copy(status = DownloadStatus.FAILED, error = e.toUserMessage()) }
        } finally {
            jobs.remove(id)
        }
    }

    private fun update(id: Long, transform: (DownloadItem) -> DownloadItem) {
        _downloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun Throwable.toUserMessage(): String = when (this) {
        is AgeRestrictedContentException -> "Age-restricted video — can't download"
        is GeographicRestrictionException -> "Not available in your country"
        is ContentNotAvailableException -> "Video unavailable (private, removed or members-only)"
        is ReCaptchaException -> "YouTube is blocking requests right now, try again later"
        is IOException -> message?.let { "Network error: $it" } ?: "Network error"
        else -> message ?: "Download failed"
    }
}
