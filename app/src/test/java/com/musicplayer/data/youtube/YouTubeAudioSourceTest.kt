package com.musicplayer.data.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeAudioSourceTest {

    private fun split(title: String, uploader: String? = "Some Channel") =
        YouTubeAudioSource.splitArtistAndTitle(title, uploader)

    @Test fun `artist - title is split`() {
        assertEquals("Song" to "Artist", split("Artist - Song"))
    }

    @Test fun `bracketed noise is removed`() {
        assertEquals("Bohemian Rhapsody" to "Queen", split("Bohemian Rhapsody (Official Video Remastered)", "Queen"))
        assertEquals("Song" to "Artist", split("Artist - Song [Official Music Video]"))
        assertEquals("Song" to "Artist", split("Artist - Song (Lyrics)"))
        assertEquals("Song (feat. X)" to "Artist", split("Artist - Song (feat. X) (HD)"))
    }

    @Test fun `channel name cleanup when there is no dash`() {
        assertEquals("Track" to "Band", split("Track", "Band - Topic"))
        assertEquals("Track" to "Singer", split("Track", "SingerVEVO"))
        assertEquals("Track" to "YouTube", split("Track", null))
    }

    @Test fun `title made only of noise is kept`() {
        assertEquals("(Official Video)" to "Chan", split("(Official Video)", "Chan"))
    }

    @Test fun `YouTube Music art is upsized, other urls untouched`() {
        assertEquals(
            "https://yt3.googleusercontent.com/abc=w720-h720-l90-rj",
            YouTubeAudioSource.largeAlbumArt("https://yt3.googleusercontent.com/abc=w120-h120-l90-rj"),
        )
        val ytimg = "https://i.ytimg.com/vi/x/hqdefault.jpg?sqp=a=w1"
        assertEquals(ytimg, YouTubeAudioSource.largeAlbumArt(ytimg))
    }

    @Test fun `video id is found in every link style`() {
        val id = "dQw4w9WgXcQ"
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://youtu.be/$id?si=abc",
            "https://music.youtube.com/watch?v=$id&list=RDAMVM$id",
            "https://www.youtube.com/watch?feature=share&v=$id",
            "https://youtube.com/shorts/$id",
        ).forEach { assertEquals(it, id, YouTubeAudioSource.videoId(it)) }
        assertEquals(null, YouTubeAudioSource.videoId("https://www.youtube.com/playlist?list=PL123"))
    }

    @Test fun `a song played inside a playlist is a video, a playlist page is a playlist`() {
        val source = YouTubeAudioSource(okhttp3.OkHttpClient())
        assertEquals(YouTubeLinkKind.VIDEO, source.linkKind("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"))
        assertEquals(YouTubeLinkKind.VIDEO, source.linkKind("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(YouTubeLinkKind.PLAYLIST, source.linkKind("https://www.youtube.com/playlist?list=PLx0sYbCqOb8TBPRdmBHs5Iftvv9TPboYG"))
        assertEquals(YouTubeLinkKind.PLAYLIST, source.linkKind("https://music.youtube.com/playlist?list=OLAK5uy_kXX"))
        assertEquals(YouTubeLinkKind.OTHER, source.linkKind("https://example.com/watch?v=dQw4w9WgXcQ"))
    }
}
