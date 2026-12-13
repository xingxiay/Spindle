package com.spindle.vinyl.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** A YouTube Music (or YouTube) playlist the user saved in Spindle, to start from here. */
data class SavedPlaylist(
    /** The playlist's list id, e.g. "PL…", "OLAK5uy_…" (an album) or [Playlists.LIKED] */
    val id: String,
    /** Its name; blank until known (the UI then shows a fallback) */
    val title: String = "",
    /** Cover image (https), when known */
    val thumbnail: String? = null,
    /** The user renamed it: never overwrite [title] with the fetched one */
    val renamed: Boolean = false,
)

/** What a shared or pasted text turned out to be. */
sealed interface PlaylistLink {
    data class Playlist(val id: String) : PlaylistLink
    /** A single song or video, without a playlist */
    data object Song : PlaylistLink
    /** An album or artist page link (browse/MPREb…, channel/…): no list id in it */
    data object Page : PlaylistLink
    /** No YouTube link at all */
    data object None : PlaylistLink
}

object Playlists {
    /** YouTube Music's own "Liked music" list; plays the signed-in user's likes */
    const val LIKED = "LM"
    const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"

    private val ID = Regex("[A-Za-z0-9_-]{2,80}")
    private val LEADING_ID = Regex("^[A-Za-z0-9_-]+")
    private val URL = Regex("""(?i)\b(?:https?://)?(?:[a-z0-9-]+\.)*(?:youtube\.com|youtu\.be)/\S*""")
    /** A bare playlist id that was pasted on its own */
    private val BARE = Regex("""^(?:PL|OLAK5uy_|RD|FL|UU|LM$)[A-Za-z0-9_-]*$""")

    fun validId(id: String) = ID.matches(id)

    /** Starts playing the list (YouTube Music opens its player) */
    fun playUrl(id: String) = "https://music.youtube.com/watch?list=$id"

    /** The list's own page in YouTube Music */
    fun pageUrl(id: String) = "https://music.youtube.com/playlist?list=$id"

    /** Where its name and cover are looked up (public lists only) */
    fun oembedUrl(id: String) =
        "https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode("https://www.youtube.com/playlist?list=$id", "UTF-8")

    /** The first YouTube link in [text] (a share usually carries the link, maybe with words around it). */
    fun parse(text: String?): PlaylistLink {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return PlaylistLink.None
        if (BARE.matches(t) && validId(t)) return PlaylistLink.Playlist(t)
        var found: PlaylistLink = PlaylistLink.None
        for (m in URL.findAll(t)) {
            val link = parseUrl(m.value.trimEnd('.', ',', ')', '"', '\'', '」', '）'))
            if (link is PlaylistLink.Playlist) return link
            if (found == PlaylistLink.None) found = link
        }
        return found
    }

    private fun parseUrl(raw: String): PlaylistLink {
        val withScheme = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return PlaylistLink.None
        }
        val host = uri.host?.lowercase() ?: return PlaylistLink.None
        if (host != "youtu.be" && host != "youtube.com" && !host.endsWith(".youtube.com")) return PlaylistLink.None
        val query = query(uri.rawQuery)
        //Only the id's own characters: text glued to the link ("…list=PLx，快来听") is not part of it
        query["list"]?.let(::leadingId)?.let { return PlaylistLink.Playlist(it) }
        val path = uri.path.orEmpty().trimEnd('/')
        //A playlist's page in YouTube Music's browse form: /browse/VL<id>
        if (path.startsWith("/browse/VL", ignoreCase = false)) {
            leadingId(path.removePrefix("/browse/VL"))?.let { return PlaylistLink.Playlist(it) }
        }
        return when {
            host == "youtu.be" || path == "/watch" || path.startsWith("/shorts/") -> PlaylistLink.Song
            else -> PlaylistLink.Page
        }
    }

    /**
     *  The id at the start of [value], when what follows it is nothing, a space or non-ASCII text
     *  (words glued to a shared link). Anything else after it ("PL\">…") means the value is not an id.
     */
    private fun leadingId(value: String): String? {
        val id = LEADING_ID.find(value)?.value ?: return null
        val rest = value.substring(id.length)
        if (rest.isNotEmpty() && !rest[0].isWhitespace() && rest[0].code < 0x80) return null
        return id.takeIf(::validId)
    }

    private fun query(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i) to decode(part.substring(i + 1))
        }.toMap()

    private fun decode(s: String) = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }

    // ---- Storage: one line per playlist, fields URL-encoded and separated by '|' ----------------

    fun encode(list: List<SavedPlaylist>): String = list.joinToString("\n") { p ->
        listOf(p.id, p.title, p.thumbnail.orEmpty(), if (p.renamed) "1" else "0").joinToString("|") { enc(it) }
    }

    fun decode(value: String?): List<SavedPlaylist> {
        if (value.isNullOrBlank()) return emptyList()
        return normalize(value.split('\n').mapNotNull { line ->
            val f = line.split('|').map(::decode)
            val id = f.getOrNull(0) ?: return@mapNotNull null
            SavedPlaylist(
                id = id,
                title = f.getOrNull(1).orEmpty(),
                thumbnail = f.getOrNull(2)?.takeIf { it.startsWith("https://") },
                renamed = f.getOrNull(3) == "1",
            )
        })
    }

    /** Valid ids only, each once (the first wins), titles trimmed. */
    fun normalize(list: List<SavedPlaylist>): List<SavedPlaylist> =
        list.filter { validId(it.id) }.distinctBy { it.id }.map { it.copy(title = it.title.trim().take(200)) }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
