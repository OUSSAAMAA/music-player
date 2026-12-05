package com.musicplayer.data.youtube

import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.io.OutputStream

/** Everything needed to download one YouTube video's audio track. */
data class YouTubeAudio(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    /** Best-first cover image URLs: full-HD frames first, then whatever the extractor found. */
    val coverUrls: List<String>,
    val streamUrl: String,
    val contentLength: Long, // bytes, or -1 if unknown
    val extension: String,   // "m4a" / "webm"
    val mimeType: String,
)

/** A video/song found by search or inside a playlist (not downloaded yet). */
data class YouTubeVideo(
    val url: String,
    val title: String,
    val artist: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
)

data class YouTubePlaylist(
    val url: String,
    val title: String,
    val uploader: String?,
    val thumbnailUrl: String?,
    val videos: List<YouTubeVideo>,
)

/** One page of search results; pass [next] back to [YouTubeAudioSource.searchMore]. */
class YouTubeSearchPage(
    val videos: List<YouTubeVideo>,
    internal val handler: SearchQueryHandler,
    internal val next: Page?,
) {
    val hasMore: Boolean get() = Page.isValid(next)
}

enum class YouTubeLinkKind { VIDEO, PLAYLIST, OTHER }

/**
 * Pure-JVM YouTube audio extraction + download (no Android APIs), built on NewPipeExtractor.
 * Blocking — call from Dispatchers.IO.
 */
class YouTubeAudioSource(private val client: OkHttpClient) {

    init {
        initNewPipe(client)
    }

    /** A "watch?v=…&list=…" link counts as a single video; "/playlist?list=…" as a playlist. */
    fun linkKind(url: String): YouTubeLinkKind = runCatching {
        when {
            // Checked first: a song shared while playing inside a playlist (YouTube Music
            // always adds "&list=…") is just that song. NewPipe rejects those as videos.
            canonicalVideoUrl(url) != null -> YouTubeLinkKind.VIDEO
            ServiceList.YouTube.streamLHFactory.acceptUrl(url) -> YouTubeLinkKind.VIDEO
            ServiceList.YouTube.playlistLHFactory.acceptUrl(url) -> YouTubeLinkKind.PLAYLIST
            else -> YouTubeLinkKind.OTHER
        }
    }.getOrDefault(YouTubeLinkKind.OTHER)

    /**
     * Searches YouTube. [songsOnly] searches YouTube Music songs (clean titles + artists);
     * otherwise regular YouTube videos.
     */
    fun search(query: String, songsOnly: Boolean): YouTubeSearchPage {
        val filter = if (songsOnly) YoutubeSearchQueryHandlerFactory.MUSIC_SONGS else YoutubeSearchQueryHandlerFactory.VIDEOS
        val handler = ServiceList.YouTube.searchQHFactory.fromQuery(query, listOf(filter), "")
        val info = SearchInfo.getInfo(ServiceList.YouTube, handler)
        return YouTubeSearchPage(info.relatedItems.toVideos(fromMusic = songsOnly), handler, info.nextPage)
    }

    fun searchMore(page: YouTubeSearchPage): YouTubeSearchPage {
        val more = SearchInfo.getMoreItems(ServiceList.YouTube, page.handler, page.next)
        val fromMusic = page.handler.contentFilters.contains(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        return YouTubeSearchPage(more.items.toVideos(fromMusic), page.handler, more.nextPage)
    }

    /** All videos of a playlist (follows pages, up to [limit]). */
    fun fetchPlaylist(url: String, limit: Int = 300): YouTubePlaylist {
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        val items = info.relatedItems.toMutableList()
        var next = info.nextPage
        while (Page.isValid(next) && items.size < limit) {
            val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, next)
            if (more.items.isEmpty()) break
            items += more.items
            next = more.nextPage
        }
        return YouTubePlaylist(
            url = url,
            title = info.name,
            uploader = info.uploaderName?.removeSuffix(" - Topic"),
            thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url,
            videos = items.take(limit).toVideos(fromMusic = false).distinctBy { it.url },
        )
    }

    private fun List<InfoItem>.toVideos(fromMusic: Boolean): List<YouTubeVideo> =
        filterIsInstance<StreamInfoItem>()
            .filter { it.streamType != StreamType.LIVE_STREAM && it.streamType != StreamType.AUDIO_LIVE_STREAM }
            .map { item ->
                // YouTube Music results already have a clean title and the artist as uploader.
                val (title, artist) = if (fromMusic) {
                    item.name to (item.uploaderName?.removeSuffix(" - Topic")?.ifBlank { null } ?: "YouTube")
                } else {
                    splitArtistAndTitle(item.name, item.uploaderName)
                }
                YouTubeVideo(
                    url = item.url,
                    title = title,
                    artist = artist,
                    durationSeconds = item.duration,
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url,
                )
            }

    /**
     * [coverHint]: a YouTube Music cover URL (music search results carry the real square
     * album art), tried before the video's frames. Other URLs are ignored: for plain videos
     * the HD frame is the better poster.
     */
    fun fetch(
        url: String,
        titleHint: String? = null,
        artistHint: String? = null,
        coverHint: String? = null,
    ): YouTubeAudio {
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        val stream = pickBestAudio(info.audioStreams)
            ?: throw IOException("No downloadable audio found for this video")
        val format = stream.format
        val (parsedTitle, parsedArtist) = splitArtistAndTitle(info.name, info.uploaderName)
        val title = titleHint?.takeIf { it.isNotBlank() } ?: parsedTitle
        val artist = artistHint?.takeIf { it.isNotBlank() } ?: parsedArtist
        val extracted = info.thumbnails.sortedByDescending { it.width }.map { it.url }
        return YouTubeAudio(
            videoId = info.id,
            title = title,
            artist = artist,
            thumbnailUrl = extracted.firstOrNull(),
            coverUrls = listOfNotNull(coverHint?.takeIf(::isAlbumArt)?.let(::largeAlbumArt)) + listOf(
                "https://i.ytimg.com/vi/${info.id}/maxresdefault.jpg", // 1280x720, no black bars
                "https://i.ytimg.com/vi/${info.id}/hq720.jpg",
                // Not every video has HD frames; these always exist (4:3 letterboxed,
                // the black bars are trimmed in CoverArt).
                "https://i.ytimg.com/vi/${info.id}/sddefault.jpg",
                "https://i.ytimg.com/vi/${info.id}/hqdefault.jpg",
            ) + extracted,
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

    /** Downloads the first cover image that exists (YouTube 404s missing resolutions). */
    fun fetchCover(audio: YouTubeAudio): ByteArray? {
        for (url in audio.coverUrls.distinct()) {
            val bytes = runCatching {
                client.newCall(
                    Request.Builder().url(url).header("User-Agent", NewPipeHttpDownloader.USER_AGENT).build()
                ).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            }.getOrNull()
            // Real thumbnails are tens of KB; tiny bodies are "no thumbnail" placeholders.
            if (bytes != null && bytes.size > 4_000) return bytes
        }
        return null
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
        /** YouTube Music art URLs end in "=w120-h120-…": ask for 720x720 instead. */
        internal fun largeAlbumArt(url: String): String =
            if (isAlbumArt(url)) url.replace(Regex("""=w\d+-h\d+[^/]*$"""), "=w720-h720-l90-rj") else url

        private fun isAlbumArt(url: String) = "googleusercontent.com" in url

        private val YOUTUBE_HOST = Regex("""^https?://([a-z0-9-]+\.)*(youtube\.com|youtu\.be|youtube-nocookie\.com)/""", RegexOption.IGNORE_CASE)

        /**
         * "https://www.youtube.com/watch?v=ID" for any YouTube link to one video (youtu.be,
         * music.youtube.com, shorts, with or without "&list=…"), or null.
         */
        fun canonicalVideoUrl(url: String): String? =
            if (YOUTUBE_HOST.containsMatchIn(url)) videoId(url)?.let { "https://www.youtube.com/watch?v=$it" } else null

        /** The 11-character video id of a watch / youtu.be / shorts / music link, or null. */
        fun videoId(url: String): String? =
            Regex("""(?:[?&]v=|youtu\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})""").find(url)?.groupValues?.get(1)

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
