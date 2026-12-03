package com.musicplayer.data.youtube

import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.io.OutputStream

/** Everything needed to download one YouTube video's audio track. */
data class YouTubeAudio(
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val streamUrl: String,
    val contentLength: Long, // bytes, or -1 if unknown
    val extension: String,   // "m4a" / "webm"
    val mimeType: String,
)

/**
 * Pure-JVM YouTube audio extraction + download (no Android APIs), built on NewPipeExtractor.
 * Blocking — call from Dispatchers.IO.
 */
class YouTubeAudioSource(private val client: OkHttpClient) {

    init {
        initNewPipe(client)
    }

    fun isYouTubeUrl(url: String): Boolean =
        runCatching { ServiceList.YouTube.streamLHFactory.acceptUrl(url) }.getOrDefault(false)

    fun fetch(url: String): YouTubeAudio {
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        val stream = pickBestAudio(info.audioStreams)
            ?: throw IOException("No downloadable audio found for this video")
        val format = stream.format
        val (title, artist) = splitArtistAndTitle(info.name, info.uploaderName)
        return YouTubeAudio(
            title = title,
            artist = artist,
            thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url,
            streamUrl = stream.content,
            contentLength = stream.itagItem?.contentLength?.takeIf { it > 0 } ?: -1L,
            extension = if (format == MediaFormat.M4A) "m4a" else (format?.suffix ?: "webm"),
            mimeType = if (format == MediaFormat.M4A) "audio/mp4" else (format?.mimeType ?: "audio/webm"),
        )
    }

    /**
     * Downloads the stream in ranged chunks (googlevideo throttles single long requests),
     * reporting progress 0..1 (or -1 when the size is unknown). [isCancelled] is checked
     * between buffers.
     */
    fun download(
        audio: YouTubeAudio,
        out: OutputStream,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean = { false },
    ) {
        var total = audio.contentLength
        var written = 0L
        val buffer = ByteArray(64 * 1024)

        while (total < 0 || written < total) {
            val end = written + CHUNK_SIZE - 1
            val request = Request.Builder()
                .url(audio.streamUrl)
                .header("User-Agent", NewPipeHttpDownloader.USER_AGENT)
                .header("Range", "bytes=$written-$end")
                .build()

            var chunkBytes = 0L
            client.newCall(request).execute().use { response ->
                if (response.code == 416) return // past the end: done
                if (!response.isSuccessful) throw IOException("Download failed (HTTP ${response.code})")
                if (total < 0) {
                    total = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                        ?: if (response.code == 200) response.body?.contentLength() ?: -1L else -1L
                }
                val input = response.body?.byteStream() ?: throw IOException("Empty response")
                while (true) {
                    if (isCancelled()) throw IOException("Cancelled")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    written += n
                    chunkBytes += n
                    onProgress(if (total > 0) (written.toFloat() / total).coerceIn(0f, 1f) else -1f)
                }
                // Server ignored the Range header and sent the whole file in one go.
                if (response.code == 200) return
            }
            if (chunkBytes == 0L) break
            if (total < 0 && chunkBytes < CHUNK_SIZE) break
        }
        if (written == 0L) throw IOException("Downloaded file is empty")
    }

    private fun pickBestAudio(streams: List<AudioStream>): AudioStream? {
        val direct = streams.filter {
            it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                // Skip dubbed / descriptive tracks when the original is available.
                (it.audioTrackType == null ||
                    it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL)
        }.ifEmpty { streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP } }

        // Prefer M4A/AAC: plays everywhere and MediaStore indexes it as music on all versions.
        return direct.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
            ?: direct.maxByOrNull { it.averageBitrate }
    }

    companion object {
        private const val CHUNK_SIZE = 4L * 1024 * 1024 // 4 MB

        private val NOISE_IN_BRACKETS = Regex(
            """\s*[(\[][^()\[\]]*\b(official|video|audio|lyrics?|remaster(ed)?|visuali[sz]er|hd|4k|hq|mv)\b[^()\[\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )

        @Volatile private var initialized = false

        private fun initNewPipe(client: OkHttpClient) {
            if (initialized) return
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(NewPipeHttpDownloader(client))
                    initialized = true
                }
            }
        }

        /**
         * Music uploads are usually titled "Artist - Song". Use that when present; otherwise
         * fall back to the channel name (minus YouTube Music's " - Topic" suffix).
         */
        fun splitArtistAndTitle(videoTitle: String, uploader: String?): Pair<String, String> {
            // Drop "(Official Video)", "[Lyrics]", "(Remastered 2011)", "(HD)" and similar.
            val cleaned = videoTitle
                .replace(NOISE_IN_BRACKETS, "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
                .ifBlank { videoTitle.trim() }
            val parts = cleaned.split(" - ", " – ", " — ", limit = 2)
            return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                parts[1].trim() to parts[0].trim()
            } else {
                val channel = uploader
                    ?.removeSuffix(" - Topic")?.removeSuffix("VEVO")?.removeSuffix(" Official")
                    ?.trim()?.ifBlank { null }
                cleaned to (channel ?: "YouTube")
            }
        }
    }
}
