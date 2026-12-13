package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricsSourceId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

/**
 *  Kugou (酷狗音乐), through the lyrics API its desktop client uses: unofficial, no key. Good for
 *  Chinese songs, and its KRC lyrics often carry a Chinese translation. Endpoints (verified):
 *  - GET lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=&duration=<ms>&hash= → candidates[]
 *    {id, accesskey, song, singer, duration (ms)}. The keyword is picky: "Artist - Title" finds some
 *    songs, "Title - Artist" others, a bare title almost none; the duration helps.
 *  - GET lyrics.kugou.com/download?ver=1&client=pc&id=&accesskey=&fmt=krc&charset=utf8 → content:
 *    base64 KRC (see [Krc]); fmt=lrc gives base64 LRC instead, used when the KRC can't be read.
 *
 *  As with NetEase: a search that fails is skipped and the others still count; the lookup fails
 *  when no search got an answer, when lyrics were found but couldn't be loaded, or at once when offline.
 */
internal class KugouProvider(
    private val get: suspend (String, Map<String, String>) -> String? = { url, headers -> Http.get(url, headers) },
    private val log: (String) -> Unit = { Log.w("SpindleLyrics", it) },
) : LyricsProvider {
    override val id = LyricsSourceId.Kugou
    override val name = NAME

    /** What it takes to download one lyrics record */
    data class Entry(val id: String, val accessKey: String)

    override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
        val searches = buildList {
            if (query.artist.isNotEmpty()) {
                add("${query.artist} - ${query.title}")
                add("${query.title} - ${query.artist}")
            } else {
                add(query.title)
            }
        }.distinct()
        val found = LinkedHashMap<String, Candidate<Entry>>()
        var ranked: List<Scored<Entry>> = emptyList()
        var answered = false
        var error: IOException? = null
        for (s in searches) {
            val hits = try {
                search(s, durationMs)
            } catch (e: IOException) {
                if (Http.isOffline(e)) throw e
                log("Kugou search failed, trying the next: $e")
                error = e
                continue
            }
            answered = true
            hits.forEach { if (idOf(it.payload) !in exclude) found.putIfAbsent(it.payload.id, it) }
            ranked = Matcher.rank(query, rawTitle, durationMs, found.values.toList())
            if (ranked.firstOrNull()?.strong == true) break
        }
        if (!answered && error != null) throw error
        var lyricError: IOException? = null
        for (match in ranked.take(2)) {
            val lyrics = try {
                lyric(match.candidate.payload)
            } catch (e: IOException) {
                if (Http.isOffline(e)) throw e
                log("Kugou download failed, trying the next match: $e")
                lyricError = e
                null
            } ?: continue
            val cleaned = finish(lyrics, query)
            if (!cleaned.isEmpty) return ProviderHit(cleaned, name, idOf(match.candidate.payload), match)
        }
        lyricError?.let { throw it }
        return null
    }

    private fun idOf(e: Entry) = "Kugou:${e.id}"

    private suspend fun search(keyword: String, durationMs: Long): List<Candidate<Entry>> {
        val duration = if (durationMs > 0) durationMs.toString() else ""
        val body = get("$BASE/search?ver=1&man=yes&client=pc&keyword=${Http.enc(keyword)}&duration=$duration&hash=", HEADERS) ?: return emptyList()
        return parseCandidates(body)
    }

    private suspend fun lyric(e: Entry): ParsedLyrics? {
        val q = "ver=1&client=pc&id=${Http.enc(e.id)}&accesskey=${Http.enc(e.accessKey)}&charset=utf8"
        val krc = get("$BASE/download?$q&fmt=krc", HEADERS)?.let { parseJson(it, "Kugou").str("content") }
        if (!krc.isNullOrBlank()) {
            val parsed = Krc.decode(krc)?.let(Krc::parse)
            if (parsed != null && parsed.lines.isNotEmpty()) return parsed
        }
        //A KRC this code can't read (or none): the same lyrics as plain LRC, without the translation
        val lrc = get("$BASE/download?$q&fmt=lrc", HEADERS)?.let { parseJson(it, "Kugou").str("content") }
        if (lrc.isNullOrBlank()) return null
        val text = try {
            String(Base64.getMimeDecoder().decode(lrc), Charsets.UTF_8)
        } catch (ex: IllegalArgumentException) {
            throw IOException("Kugou: bad LRC", ex)
        }
        return LrcParser.parse(text).takeIf { it.lines.isNotEmpty() }
    }

    companion object {
        /** Shown as where lyrics came from, and kept in the cache */
        const val NAME = "Kugou"
        private const val BASE = "https://lyrics.kugou.com"
        /** A stock desktop browser identity, nothing about the user */
        private val HEADERS = mapOf("User-Agent" to BROWSER_AGENT)

        /** The search answer's candidates; an answer that isn't JSON is an [IOException]. */
        fun parseCandidates(body: String): List<Candidate<Entry>> {
            val list = parseJson(body, "Kugou").array("candidates") ?: return emptyList()
            return list.mapNotNull { o ->
                val id = o.str("id")
                val key = o.str("accesskey")
                if (id.isEmpty() || key.isEmpty()) return@mapNotNull null
                Candidate(
                    title = HtmlText.decode(o.str("song")),
                    altTitles = emptyList(),
                    artists = TitleCleaner.splitArtists(HtmlText.decode(o.str("singer"))),
                    durationMs = o.num("duration"),
                    payload = Entry(id, key),
                )
            }
        }
    }
}

/**
 *  Kugou's KRC format. On the wire: base64 of "krc1" + the zlib-deflated text XOR-ed with a fixed
 *  16-byte key (the one every KRC reader uses, e.g. LyricsX and LDDC). The text has one line per
 *  lyric, "[startMs,durationMs]<offsetMs,durationMs,0>word<...>word...", header lines such as
 *  [ti:...] and [offset:...], and [language:base64 JSON] whose content[] entries of type 1 are a
 *  translation (lyricContent: per lyric line, an array of words) and of type 0 romaji. Pure Kotlin.
 */
internal object Krc {
    private val KEY = byteArrayOf(0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, 0x51, 0x36, 0x31, 0x2d, 0xce.toByte(), 0xd2.toByte(), 0x6e, 0x69)
    private val MAGIC = "krc1".toByteArray(Charsets.US_ASCII)
    /** Lyrics are a few KB; anything this big is not lyrics */
    private const val MAX_TEXT_BYTES = 2 shl 20
    private val LINE = Regex("^\\[(\\d{1,9}),(\\d{1,9})](.*)$")
    private val WORD_TAG = Regex("<\\d+,-?\\d+,-?\\d+>")
    private val META = Regex("^\\[([A-Za-z#]+):(.*)]$")
    private val LINE_BREAK = Regex("\r\n|\r|\n")

    /** The KRC text inside Kugou's base64 [content], or null when it isn't one. */
    fun decode(content: String): String? {
        val raw = try {
            Base64.getMimeDecoder().decode(content.trim())
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (raw.size <= MAGIC.size || !raw.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val data = ByteArray(raw.size - MAGIC.size) { i -> (raw[i + MAGIC.size].toInt() xor KEY[i % KEY.size].toInt()).toByte() }
        return try {
            InflaterInputStream(ByteArrayInputStream(data)).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_TEXT_BYTES) return null
                }
                out.toString(Charsets.UTF_8.name()).removePrefix("﻿")
            }
        } catch (e: ZipException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    /** The inverse of [decode] (tests build their samples with it). */
    fun encode(text: String): String {
        val z = ByteArrayOutputStream()
        DeflaterOutputStream(z, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val data = z.toByteArray()
        for (i in data.indices) data[i] = (data[i].toInt() xor KEY[i % KEY.size].toInt()).toByte()
        return Base64.getEncoder().encodeToString(MAGIC + data)
    }

    /**
     *  Synced lyrics with each line's word timing, and the type-1 translation under each line
     *  when it has exactly one row per lyric line (otherwise they can't be paired safely).
     */
    fun parse(krc: String): ParsedLyrics {
        val main = StringBuilder()
        val stamps = ArrayList<Long>()
        var language: String? = null
        var offset: String? = null
        for (raw in krc.split(LINE_BREAK)) {
            val line = raw.trim()
            val m = LINE.matchEntire(line)
            if (m != null) {
                val t = m.groupValues[1].toLong()
                stamps += t
                main.append(stamp(t)).append(WORD_TAG.replace(m.groupValues[3], "")).append('\n')
                continue
            }
            val meta = META.matchEntire(line) ?: continue
            when (meta.groupValues[1].lowercase()) {
                "language" -> language = meta.groupValues[2]
                "offset" -> offset = line
            }
        }
        val prefix = offset?.let { "$it\n" } ?: ""
        val lyrics = LrcParser.parse(prefix + main)
        //Then each line's words, timed as Kugou timed them
        val words = WordTiming.krc(krc)
        val tr = translation(language, stamps) ?: return WordTiming.attach(lyrics, words)
        return WordTiming.attach(LrcParser.mergeTranslation(lyrics, LrcParser.parse(prefix + tr), toleranceMs = 0), words)
    }

    /** The type-1 translation as LRC on the lyric lines' own timestamps, or null. */
    private fun translation(language: String?, stamps: List<Long>): String? {
        if (language.isNullOrBlank() || stamps.isEmpty()) return null
        val root = try {
            MiniJson.parse(String(Base64.getMimeDecoder().decode(language.trim()), Charsets.UTF_8))
        } catch (e: IllegalArgumentException) {
            return null
        }
        for (item in root.array("content").orEmpty()) {
            if (item.num("type", -1) != 1L) continue
            val rows = item.array("lyricContent") ?: continue
            if (rows.size != stamps.size) return null
            val sb = StringBuilder()
            for ((i, row) in rows.withIndex()) {
                //Words as they are: a space between them is a word of its own
                val words = (row as? List<*>)?.joinToString("") { it as? String ?: "" } ?: ""
                sb.append(stamp(stamps[i])).append(words.trim()).append('\n')
            }
            return sb.toString()
        }
        return null
    }

    private fun stamp(ms: Long) = "[%d:%02d.%03d]".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)
}
