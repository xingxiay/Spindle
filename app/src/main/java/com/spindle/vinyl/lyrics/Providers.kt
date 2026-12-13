package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricsSourceId
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import java.io.IOException

/** What a provider found for one track, already cleaned up (credits stripped, translation merged). */
internal data class ProviderHit(
    val lyrics: ParsedLyrics,
    val source: String,
    /** The record's identity at its source ("LRCLIB:390"), so a "wrong lyrics" report can skip it */
    val id: String,
    val match: Scored<*>,
)

/** One lyrics source. Throws [IOException] when the source can't be reached or answers nonsense. */
internal interface LyricsProvider {
    /** Which setting switches it on and orders it */
    val id: LyricsSourceId
    val name: String

    /** The best match for the track, never one whose [ProviderHit.id] is in [exclude]. */
    suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit?
}

/** Lyrics for one song of the track list, kept as a provider payload until it is chosen. */
private class LrclibEntry(val id: Long, val synced: String?, val plain: String?, val instrumental: Boolean) {
    val usable: Boolean get() = instrumental || !synced.isNullOrBlank() || !plain.isNullOrBlank()
}

/**
 *  LRCLIB (https://lrclib.net): free, no key, crowd-sourced synced lyrics. Endpoints (verified):
 *  - GET /api/get?track_name=&artist_name=&duration=<s> → one record or 404 (400 without artist_name).
 *    album_name is optional and not sent: a different album name than LRCLIB's turns a hit into a 404.
 *  - GET /api/search?track_name=&artist_name= / ?q= → array of records
 *  Record fields used: id, trackName, artistName, duration (s, float), instrumental, syncedLyrics, plainLyrics.
 *
 *  Up to five requests in turn. One that fails (rate limit, server error, timeout) is skipped and the
 *  others still count; the lookup fails only when none got an answer, or at once when offline.
 */
internal class LrclibProvider : LyricsProvider {
    override val id = LyricsSourceId.Lrclib
    override val name = NAME

    override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
        val found = LinkedHashMap<Long, Candidate<LrclibEntry>>()
        val title = query.title
        val artist = query.artist
        val requests = buildList {
            if (artist.isNotEmpty()) {
                add("get?track_name=${Http.enc(title)}&artist_name=${Http.enc(artist)}" +
                    if (durationMs > 0) "&duration=${(durationMs + 500) / 1000}" else "")
                add("search?track_name=${Http.enc(title)}&artist_name=${Http.enc(artist)}")
            }
            add("search?track_name=${Http.enc(title)}")
            for (alt in query.titles.drop(1).take(2)) {
                add(if (artist.isNotEmpty()) "search?q=${Http.enc("$alt $artist")}" else "search?track_name=${Http.enc(alt)}")
            }
        }
        var best: Scored<LrclibEntry>? = null
        var answered = false
        var error: IOException? = null
        for (path in requests) {
            val body = try {
                Http.get("$BASE/$path", HEADERS)
            } catch (e: IOException) {
                //No connection: the other requests won't fare better
                if (Http.isOffline(e)) throw e
                Log.w(TAG, "LRCLIB request failed, trying the next: $e")
                error = e
                continue
            }
            try {
                when {
                    body == null -> Unit //404: an answer, just not a record
                    body.trimStart().startsWith("[") -> {
                        val arr = JSONArray(body)
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(found, it, exclude) }
                    }
                    else -> add(found, JSONObject(body), exclude)
                }
            } catch (e: JSONException) {
                Log.w(TAG, "LRCLIB: bad response, trying the next request", e)
                error = IOException("LRCLIB: bad response", e)
                continue
            }
            answered = true
            best = pick(Matcher.rank(query, rawTitle, durationMs, found.values.toList()))
            if (best != null && best.strong && best.candidate.payload.let { it.instrumental || !it.synced.isNullOrBlank() }) break
        }
        if (!answered && error != null) throw error
        val b = best ?: return null
        val e = b.candidate.payload
        val lyrics = when {
            e.instrumental -> ParsedLyrics(synced = false, lines = emptyList(), instrumental = true)
            !e.synced.isNullOrBlank() -> LrcParser.parse(e.synced)
            else -> LrcParser.parse(e.plain)
        }
        val cleaned = finish(lyrics, query)
        return if (cleaned.isEmpty) null else ProviderHit(cleaned, name, idOf(e.id), b)
    }

    private fun idOf(id: Long) = "LRCLIB:$id"

    private fun add(into: MutableMap<Long, Candidate<LrclibEntry>>, o: JSONObject, exclude: Set<String>) {
        val id = o.optLong("id", -1)
        val entry = LrclibEntry(
            id = id,
            synced = o.optStringOrNull("syncedLyrics"),
            plain = o.optStringOrNull("plainLyrics"),
            instrumental = o.optBoolean("instrumental", false),
        )
        if (id < 0 || !entry.usable || idOf(id) in exclude) return
        into.getOrPut(id) {
            Candidate(
                title = o.optString("trackName"),
                altTitles = emptyList(),
                artists = listOf(o.optString("artistName")),
                durationMs = (o.optDouble("duration", 0.0) * 1000).toLong(),
                payload = entry,
            )
        }
    }

    /** The best match, but a synced one if it is nearly as good: synced lyrics are the point. */
    private fun pick(ranked: List<Scored<LrclibEntry>>): Scored<LrclibEntry>? {
        val top = ranked.firstOrNull() ?: return null
        if (top.candidate.payload.let { it.instrumental || !it.synced.isNullOrBlank() }) return top
        return ranked.firstOrNull { !it.candidate.payload.synced.isNullOrBlank() && it.score >= top.score - 0.1 } ?: top
    }

    companion object {
        /** Shown as where lyrics came from, and kept in the cache */
        const val NAME = "LRCLIB"
        private const val TAG = "SpindleLyrics"
        private const val BASE = "https://lrclib.net/api"
        /** LRCLIB asks clients to identify themselves; generic, nothing about the user */
        private val HEADERS = mapOf("User-Agent" to "Spindle/1.0 (Android)")
    }
}

/**
 *  NetEase Cloud Music (music.163.com): much better coverage of Chinese (and Japanese) songs, with
 *  translations. Endpoints (verified; no key or login needed):
 *  - GET /api/cloudsearch/pc?s=&type=1&limit=10 → result.songs[] {id, name, ar[].name, al.name, dt (ms), alia[], tns[]}
 *  - fallback GET /api/search/get?s=&type=1&limit=10 → result.songs[] {id, name, artists[].name, duration, alias[], transNames[]}
 *    (/api/search/get/web returns an encrypted `result` string outside mainland China, so it isn't used)
 *  - GET /api/song/lyric/v1?id=&lv=-1&kv=-1&tv=-1&rv=-1&yv=-1 → as below, plus yrc.lyric (word timing) for
 *    the songs that have it; the older GET /api/song/lyric?id=&lv=1&tv=1 when it fails → lrc.lyric,
 *    tlyric.lyric (translation), pureMusic / nolyric (instrumental), uncollected
 *  - GET /api/cloudsearch/pc?s=&type=100&limit=1 → result.artists[] {name, alias[], trans}: maps a
 *    romanised name to the artist ("Kenshi Yonezu" → 米津玄師), asked only when that's all that's missing
 *
 *  A search that fails is skipped and the others still count; a lyric request that fails moves on to
 *  the next match. The lookup fails when no search got an answer, when lyrics were found but couldn't
 *  be loaded, or at once when offline.
 */
internal class NeteaseProvider : LyricsProvider {
    override val id = LyricsSourceId.Netease
    override val name = NAME

    override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
        val found = LinkedHashMap<Long, Candidate<Long>>()
        val searches = buildList {
            if (query.artist.isNotEmpty()) add("${query.title} ${query.artist}")
            add(query.title)
            for (alt in query.titles.drop(1).take(2)) add(if (query.artist.isNotEmpty()) "$alt ${query.artist}" else alt)
        }.distinct()
        var ranked: List<Scored<Long>> = emptyList()
        var answered = false
        var error: IOException? = null
        for (s in searches) {
            //One failed search mustn't throw away what the others found (as with LRCLIB)
            val songs = try {
                search(s)
            } catch (e: IOException) {
                //No connection: the other searches won't fare better
                if (Http.isOffline(e)) throw e
                Log.w(TAG, "NetEase search failed, trying the next: $e")
                error = e
                continue
            }
            answered = true
            songs.forEach { if (idOf(it.payload) !in exclude) found.putIfAbsent(it.payload, it) }
            ranked = Matcher.rank(query, rawTitle, durationMs, found.values.toList())
            if (ranked.firstOrNull()?.strong == true) break
        }
        if (!answered && error != null) throw error
        //"Kenshi Yonezu" never matches "米津玄師" by its letters: ask NetEase who the artist is, then judge again
        if (ranked.firstOrNull()?.strong != true && Matcher.romanised(query.artists) &&
            found.values.any { c -> c.artists.any { TextMatch.hasCjk(it) } }
        ) {
            val names = originalNames(query.artists)
            if (names.isNotEmpty()) ranked = Matcher.rank(query.copy(artists = query.artists + names), rawTitle, durationMs, found.values.toList())
        }
        //The best match may have no lyrics on file, or fail to load; give the runner-up one chance
        var lyricError: IOException? = null
        for (match in ranked.take(2)) {
            val lyrics = try {
                lyric(match.candidate.payload)
            } catch (e: IOException) {
                if (Http.isOffline(e)) throw e
                Log.w(TAG, "NetEase lyric request failed, trying the next match: $e")
                lyricError = e
                null
            } ?: continue
            val cleaned = finish(lyrics, query)
            if (!cleaned.isEmpty) return ProviderHit(cleaned, name, idOf(match.candidate.payload), match)
        }
        //Lyrics that couldn't be loaded aren't "none": fail, so this isn't remembered as not found
        lyricError?.let { throw it }
        return null
    }

    private fun idOf(id: Long) = "NetEase:$id"

    /**
     *  The names NetEase files these romanised artists under (its top artist search hit: name,
     *  aliases, translated name). Lookup problems short of being offline just mean no names.
     */
    private suspend fun originalNames(artists: List<String>): List<String> = buildList {
        for (artist in artists.take(2)) {
            val body = try {
                Http.get("$BASE/api/cloudsearch/pc?s=${Http.enc(artist)}&type=100&limit=1&offset=0", HEADERS)
            } catch (e: IOException) {
                if (Http.isOffline(e)) throw e
                Log.w(TAG, "NetEase artist search failed: $e")
                null
            } ?: continue
            val top = try {
                JSONObject(body).optJSONObject("result")?.optJSONArray("artists")?.optJSONObject(0)
            } catch (e: JSONException) {
                null
            } ?: continue
            add(top.optString("name"))
            addAll((top.optJSONArray("alias") ?: top.optJSONArray("alia")).strings(null))
            top.optStringOrNull("trans")?.let { add(it) }
        }
    }.filter { it.isNotBlank() }.distinct()

    private suspend fun search(s: String): List<Candidate<Long>> {
        val q = "s=${Http.enc(s)}&type=1&limit=10&offset=0"
        var primaryError: IOException? = null
        try {
            return parseSongs(Http.get("$BASE/api/cloudsearch/pc?$q", HEADERS))
        } catch (e: IOException) {
            //Offline: the other endpoint is on the same host, don't bother
            if (Http.isOffline(e)) throw e
            primaryError = e
        }
        return try {
            parseSongs(Http.get("$BASE/api/search/get?$q", HEADERS))
        } catch (e: IOException) {
            throw primaryError ?: e
        }
    }

    private fun parseSongs(body: String?): List<Candidate<Long>> {
        if (body == null) return emptyList()
        val root = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw IOException("NetEase: bad response", e)
        }
        if (root.optInt("code", 200) != 200) throw IOException("NetEase: code ${root.optInt("code")}")
        //Outside mainland China some endpoints return `result` as an encrypted string: treat as a failure
        val result = root.optJSONObject("result") ?: throw IOException("NetEase: unexpected result")
        val songs = result.optJSONArray("songs") ?: return emptyList()
        val out = ArrayList<Candidate<Long>>(songs.length())
        for (i in 0 until songs.length()) {
            val o = songs.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1)
            if (id < 0) continue
            val artists = (o.optJSONArray("ar") ?: o.optJSONArray("artists")).strings("name")
            val alt = (o.optJSONArray("alia") ?: o.optJSONArray("alias")).strings(null) +
                (o.optJSONArray("tns") ?: o.optJSONArray("transNames")).strings(null)
            out += Candidate(
                title = o.optString("name"),
                altTitles = alt,
                artists = artists,
                durationMs = if (o.has("dt")) o.optLong("dt") else o.optLong("duration"),
                payload = id,
            )
        }
        return out
    }

    /** The lyrics, with their words' timing (yrc) for songs that have it; the older endpoint when that one fails */
    private suspend fun lyric(id: Long): ParsedLyrics? {
        val body = try {
            Http.get("$BASE/api/song/lyric/v1?id=$id&lv=-1&kv=-1&tv=-1&rv=-1&yv=-1", HEADERS)
        } catch (e: IOException) {
            if (Http.isOffline(e)) throw e
            Log.w(TAG, "NetEase lyric (with word timing) failed, trying the plain one: $e")
            null
        }?.takeIf { it.contains("\"lrc\"") } ?: Http.get("$BASE/api/song/lyric?id=$id&lv=1&tv=1", HEADERS) ?: return null
        val root = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw IOException("NetEase: bad lyric response", e)
        }
        if (root.optInt("code", 200) != 200) throw IOException("NetEase: code ${root.optInt("code")}")
        if (root.optBoolean("pureMusic") || root.optBoolean("nolyric")) {
            return ParsedLyrics(synced = false, lines = emptyList(), instrumental = true)
        }
        val main = LrcParser.parse(root.optJSONObject("lrc")?.optStringOrNull("lyric"))
        if (main.lines.isEmpty()) return null
        val trans = LrcParser.parse(root.optJSONObject("tlyric")?.optStringOrNull("lyric"))
        val words = root.optJSONObject("yrc")?.optStringOrNull("lyric")?.let(WordTiming::yrc).orEmpty()
        return WordTiming.attach(LrcParser.mergeTranslation(main, trans), words)
    }

    companion object {
        /** Shown as where lyrics came from, and kept in the cache */
        const val NAME = "NetEase Cloud Music"
        private const val TAG = "SpindleLyrics"
        private const val BASE = "https://music.163.com"
        /** NetEase rejects obvious non-browser clients; a stock mobile browser identity, nothing about the user */
        private val HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36",
            "Referer" to "https://music.163.com/",
        )
    }
}

/** A stock mobile browser identity for sources that turn away other clients; nothing about the user */
internal const val BROWSER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

/** Shared clean-up: credit lines out, "instrumental" markers recognised. */
internal fun finish(lyrics: ParsedLyrics, query: TitleCleaner.Query): ParsedLyrics {
    if (lyrics.instrumental) return lyrics
    if (LrcParser.isInstrumentalMarker(lyrics)) return ParsedLyrics(synced = false, lines = emptyList(), instrumental = true)
    return LrcParser.stripCredits(lyrics, query.title, query.artist)
}

private fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

/** Strings of a JSON array, or of field [field] of its objects. */
private fun JSONArray?.strings(field: String?): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = if (field == null) optString(i) else optJSONObject(i)?.optString(field)
        if (!s.isNullOrBlank()) out += s
    }
    return out
}

// ---- MiniJson access, for the providers that parse with it (org.json is only a stub in unit tests) ----

/** [body] parsed; malformed JSON is the source answering nonsense: an [IOException]. */
internal fun parseJson(body: String, what: String): Any? = try {
    MiniJson.parse(body.trim().removePrefix("﻿"))
} catch (e: IllegalArgumentException) {
    throw IOException("$what: bad response", e)
}

/** Field [key] of a JSON object, or null when this isn't one */
internal fun Any?.field(key: String): Any? = (this as? Map<*, *>)?.get(key)

/** Field [key] as text: strings as they are, whole numbers without ".0"; "" when missing */
internal fun Any?.str(key: String): String = when (val v = field(key)) {
    is String -> v
    is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
    is Boolean -> v.toString()
    else -> ""
}

/** Field [key] as a whole number (also from a numeric string), or [default] */
internal fun Any?.num(key: String, default: Long = 0): Long = when (val v = field(key)) {
    is Double -> v.toLong()
    is String -> v.trim().toLongOrNull() ?: default
    else -> default
}

/** Field [key] as an array, or null */
internal fun Any?.array(key: String): List<Any?>? = field(key) as? List<Any?>
