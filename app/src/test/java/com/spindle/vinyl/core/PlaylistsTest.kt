package com.spindle.vinyl.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistsTest {
    private fun id(text: String) = (Playlists.parse(text) as PlaylistLink.Playlist).id

    @Test
    fun playlistLinks() {
        assertEquals("PLx1_y-2", id("https://music.youtube.com/playlist?list=PLx1_y-2&si=AbC"))
        assertEquals("PLx1_y-2", id("https://www.youtube.com/playlist?list=PLx1_y-2"))
        assertEquals("OLAK5uy_abc", id("https://music.youtube.com/playlist?list=OLAK5uy_abc"))
        assertEquals("PLx1", id("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=PLx1"))
        assertEquals("PLx1", id("https://m.youtube.com/watch?list=PLx1&index=3"))
        assertEquals("PLx1", id("https://music.youtube.com/browse/VLPLx1"))
        assertEquals("PLx1", id("music.youtube.com/playlist?list=PLx1"))
        assertEquals("PLx1", id("https://youtu.be/dQw4w9WgXcQ?list=PLx1"))
    }

    @Test
    fun linksInsideSharedText() {
        assertEquals("PLx1", id("Listen to Road trip on YouTube Music: https://music.youtube.com/playlist?list=PLx1&si=z."))
        assertEquals("PLx1", id("快来听「自驾」https://music.youtube.com/playlist?list=PLx1」"))
        //Text glued to the end of the link
        assertEquals("PLabc", id("https://music.youtube.com/playlist?list=PLabc，快来听"))
        assertEquals("PLabc", id("https://music.youtube.com/playlist?list=PLabc。"))
        //The first playlist link wins over a song link before it
        assertEquals("PLx2", id("https://youtu.be/abc https://music.youtube.com/playlist?list=PLx2"))
    }

    @Test
    fun bareIds() {
        assertEquals("PLx1_y-2", id("  PLx1_y-2 "))
        assertEquals(Playlists.LIKED, id("LM"))
        assertEquals(PlaylistLink.None, Playlists.parse("hello"))
    }

    @Test
    fun notPlaylists() {
        assertEquals(PlaylistLink.Song, Playlists.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=1"))
        assertEquals(PlaylistLink.Song, Playlists.parse("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(PlaylistLink.Page, Playlists.parse("https://music.youtube.com/browse/MPREb_abc"))
        assertEquals(PlaylistLink.Page, Playlists.parse("https://music.youtube.com/channel/UCabc"))
        assertEquals(PlaylistLink.None, Playlists.parse("https://example.com/playlist?list=PLx1"))
        assertEquals(PlaylistLink.None, Playlists.parse("https://notyoutube.com/playlist?list=PLx1"))
        assertEquals(PlaylistLink.None, Playlists.parse(""))
        assertEquals(PlaylistLink.None, Playlists.parse(null))
        //A list id with characters YouTube never uses is not trusted into a URL
        assertTrue(Playlists.parse("https://music.youtube.com/playlist?list=PL%22%3E") !is PlaylistLink.Playlist)
    }

    @Test
    fun codecRoundTripsAwkwardText() {
        val list = listOf(
            SavedPlaylist("PLx1", "A | B\nC % 歌单", "https://i.ytimg.com/vi/a/hq.jpg"),
            SavedPlaylist(Playlists.LIKED, "", null, renamed = true),
        )
        assertEquals(list, Playlists.decode(Playlists.encode(list)))
    }

    @Test
    fun decodeDropsBadEntries() {
        val raw = Playlists.encode(listOf(SavedPlaylist("PLx1", "a"), SavedPlaylist("PLx1", "dup"), SavedPlaylist("bad id!", "x"))) +
            "\n" + "garbage-without-fields\n\n"
        val out = Playlists.decode(raw)
        assertEquals(listOf("PLx1", "garbage-without-fields"), out.map { it.id })
        assertEquals("a", out.first().title)
        //Only https covers are kept
        assertEquals(null, Playlists.decode(Playlists.encode(listOf(SavedPlaylist("PLx1", "a", "http://x/y.jpg")))).single().thumbnail)
    }

    @Test
    fun urls() {
        assertEquals("https://music.youtube.com/watch?list=PLx1", Playlists.playUrl("PLx1"))
        assertEquals("https://music.youtube.com/playlist?list=PLx1", Playlists.pageUrl("PLx1"))
        assertTrue(Playlists.oembedUrl("PLx1").endsWith("list%3DPLx1"))
    }
}
