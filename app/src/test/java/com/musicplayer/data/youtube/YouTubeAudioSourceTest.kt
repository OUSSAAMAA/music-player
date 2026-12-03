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
}
