package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricsSourceId
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 *  lyrics.ovh: free, no key, plain lyrics only (never synced), mostly English songs, so it is asked
 *  last (see [LyricsSourceId.plainOnly]). One endpoint, no search (verified):
 *  - GET api.lyrics.ovh/v1/{artist}/{title} (path-encoded) → {"lyrics": "..."}, or 404
 *    {"error": "No lyrics found"}. Some answers start with a "Paroles de la chanson … par …" line.
 *  No lengths and no list to choose from, so the answer is taken on trust for the very artist and
 *  title asked: never [Scored.strong]. The service is slow (a 404 takes about 5 s), so each request
 *  has its own short limit; a timeout or a 5xx is a failure, never "no lyrics".
 */
internal class LyricsOvhProvider(
    private val get: suspend (String, Map<String, String>) -> String? = { url, headers -> Http.get(url, headers) },
    private val log: (String) -> Unit = { Log.w("SpindleLyrics", it) },
    private val requestTimeoutMs: Long = REQUEST_TIMEOUT_MS,
) : LyricsProvider {
    override val id = LyricsSourceId.LyricsOvh
    override val name = NAME

    override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
        val artist = query.artists.firstOrNull()?.trim().orEmpty()
        if (artist.isEmpty()) return null
        //The cleaned title first; the title as the player gave it once, if that differs
        val titles = listOf(query.title.trim(), rawTitle.trim()).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        for (title in titles) {
            val hitId = idOf(artist, title)
            if (hitId in exclude) continue
            val body = fetch("$BASE/${segment(artist)}/${segment(title)}") ?: continue
            val lyrics = parse(body) ?: continue
            val cleaned = finish(lyrics, query)
            if (cleaned.isEmpty) continue
            val match = Scored(Candidate(title, emptyList(), listOf(artist), 0L, Unit), Matcher.ACCEPT, 1.0, null)
            return ProviderHit(cleaned, name, hitId, match)
        }
        return null
    }

    /** The body, null for 404; a request over [requestTimeoutMs] is an [IOException] (not "not found"). */
    private suspend fun fetch(url: String): String? {
        var done = false
        val body = withTimeoutOrNull(requestTimeoutMs) { get(url, HEADERS).also { done = true } }
        if (!done) {
            log("lyrics.ovh timed out")
            throw IOException("lyrics.ovh: timed out")
        }
        return body
    }

    companion object {
        /** Shown as where lyrics came from, and kept in the cache */
        const val NAME = "lyrics.ovh"
        private const val BASE = "https://api.lyrics.ovh/v1"
        const val REQUEST_TIMEOUT_MS = 8_000L
        private val HEADERS = mapOf("User-Agent" to "Spindle/1.0")
        private val LINE_BREAK = Regex("\r\n|\r")
        private val HEADER = Regex("^\\s*Paroles de la chanson .+ par .+$", RegexOption.IGNORE_CASE)

        fun idOf(artist: String, title: String) = "$NAME:${artist.lowercase()}/${title.lowercase()}"

        /** One path segment: spaces as %20 (a "+" would be read as itself), "/" and "?" escaped */
        fun segment(s: String): String = Http.enc(s).replace("+", "%20")

        /** The answer's lyrics, unsynced; null when it has none. Malformed JSON is an [IOException]. */
        fun parse(body: String): ParsedLyrics? {
            val raw = parseJson(body, "lyrics.ovh").field("lyrics") as? String ?: return null
            val lines = raw.replace(LINE_BREAK, "\n").split('\n').toMutableList()
            val first = lines.indexOfFirst { it.isNotBlank() }
            if (first >= 0 && HEADER.matches(lines[first])) lines.removeAt(first)
            val lyrics = LrcParser.parse(lines.joinToString("\n"))
            //Plain text only, whatever brackets the words may have
            return if (lyrics.synced || lyrics.lines.isEmpty()) null else lyrics
        }
    }
}
