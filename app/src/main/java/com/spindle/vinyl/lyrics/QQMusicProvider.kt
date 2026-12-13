package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricsSourceId
import java.io.IOException

/**
 *  QQ Music (QQ 音乐), through the web player's endpoints: unofficial, no key or login, but they want
 *  y.qq.com as the Referer. Good for Chinese songs. Endpoints (verified):
 *  - GET c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&key= → data.song.itemlist[]
 *    {mid, id (a string), name, singer}: the search box's suggestions, no lengths. (The full
 *    search, musicu.fcg DoSearch*, now wants a request signature.)
 *  - GET u.y.qq.com/cgi-bin/musicu.fcg?data={music.trackInfo.UniformRuleCtrl CgiGetTrackInfo, mids}
 *    → req.data.tracks[] {mid, name, title, singer[].name, interval (s)}: the lengths, so a match can
 *    be sure. A failure here only costs the lengths (then the title must be all but identical).
 *  - GET u.y.qq.com/cgi-bin/musicu.fcg?data={music.musichallSong.PlayLyricInfo GetPlayLyricInfo,
 *    songMID, songID, trans:1} → req.data.lyric, .trans: base64 LRC, the Chinese translation on the
 *    same timestamps. songID must be a JSON number: as a string the answer is code 10006.
 *    crypt != 0 is treated as a failure. With qrc:1 the lyric is instead QQ's encrypted QRC (hex),
 *    word-timed: asked for first, the LRC only when that can't be read (see [parsePlayQrc]).
 *  - fallback GET c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=&format=json&nobase64=1&g_tk=5381
 *    → lyric, trans (plain LRC; trans came back empty when tested); code -1901: no lyrics.
 *  Lyric text may carry HTML entities (&#58; for ':'), decoded before parsing.
 *
 *  Failures are handled as for NetEase (see [NeteaseProvider]).
 */
internal class QQMusicProvider(
    private val get: suspend (String, Map<String, String>) -> String? = { url, headers -> Http.get(url, headers) },
    private val log: (String) -> Unit = { Log.w("SpindleLyrics", it) },
) : LyricsProvider {
    override val id = LyricsSourceId.QQMusic
    override val name = NAME

    /** A song as QQ Music knows it: [mid] for the lyrics, [id] (numeric) for the translated ones */
    data class Song(val mid: String, val id: Long)

    override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
        val searches = buildList {
            if (query.artist.isNotEmpty()) add("${query.title} ${query.artist}")
            add(query.title)
        }.distinct()
        val found = LinkedHashMap<String, Candidate<Song>>()
        var ranked: List<Scored<Song>> = emptyList()
        var answered = false
        var error: IOException? = null
        for (s in searches) {
            val hits = try {
                search(s)
            } catch (e: IOException) {
                if (Http.isOffline(e)) throw e
                log("QQ Music search failed, trying the next: $e")
                error = e
                continue
            }
            answered = true
            val fresh = hits.filter { idOf(it.payload) !in exclude && it.payload.mid !in found }.distinctBy { it.payload.mid }
            //The search has no lengths: ask for them, or a match can never be sure
            val details = if (fresh.isEmpty()) emptyMap() else details(fresh.map { it.payload.mid })
            for (c in fresh) {
                val d = details[c.payload.mid]
                //The search's id is the one to keep if the details lack it
                found[c.payload.mid] = if (d == null) c else d.copy(payload = Song(c.payload.mid, d.payload.id.takeIf { it > 0 } ?: c.payload.id))
            }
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
                log("QQ Music lyric request failed, trying the next match: $e")
                lyricError = e
                null
            } ?: continue
            val cleaned = finish(lyrics, query)
            if (!cleaned.isEmpty) return ProviderHit(cleaned, name, idOf(match.candidate.payload), match)
        }
        lyricError?.let { throw it }
        return null
    }

    private fun idOf(s: Song) = "QQMusic:${s.mid}"

    private suspend fun search(key: String): List<Candidate<Song>> {
        val body = get("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&key=${Http.enc(key)}", HEADERS) ?: return emptyList()
        return parseSearch(body)
    }

    /** Candidates with lengths, by mid. Trouble short of being offline just means none. */
    private suspend fun details(mids: List<String>): Map<String, Candidate<Song>> {
        val quoted = mids.joinToString(",") { "\"${it.filter(Char::isLetterOrDigit)}\"" }
        val zeros = mids.joinToString(",") { "0" }
        val data = """{"comm":{"ct":24,"cv":0},"req":{"module":"music.trackInfo.UniformRuleCtrl","method":"CgiGetTrackInfo",""" +
            """"param":{"types":[$zeros],"mids":[$quoted],"ids":[$zeros],"ctx":0}}}"""
        val body = try {
            get("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=${Http.enc(data)}", HEADERS)
        } catch (e: IOException) {
            if (Http.isOffline(e)) throw e
            log("QQ Music details failed: $e")
            null
        } ?: return emptyMap()
        return try {
            parseDetails(body)
        } catch (e: IOException) {
            emptyMap()
        }
    }

    /** The lyrics with their translation; the plain lyric endpoint when that fails. */
    private suspend fun lyric(song: Song): ParsedLyrics? {
        val primaryError: IOException = try {
            if (song.id > 0) return playLyric(song)
            IOException("QQ Music: no song id")
        } catch (e: IOException) {
            if (Http.isOffline(e)) throw e
            log("QQ Music lyric (with translation) failed, trying the plain one: $e")
            e
        }
        return try {
            val body = get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${Http.enc(song.mid)}&format=json&nobase64=1&g_tk=5381", HEADERS)
                ?: return null
            parseLyric(body)
        } catch (e: IOException) {
            if (Http.isOffline(e)) throw e
            throw primaryError
        }
    }

    /** The word-timed QRC when it can be read; the plain LRC otherwise */
    private suspend fun playLyric(song: Song): ParsedLyrics? {
        val qrc = try {
            playLyricInfo(song, qrc = true)?.let(::parsePlayQrc)
        } catch (e: IOException) {
            if (Http.isOffline(e)) throw e
            log("QQ Music QRC failed, asking for the LRC: $e")
            null
        }
        if (qrc != null) return qrc
        val body = playLyricInfo(song, qrc = false) ?: return null
        return parsePlayLyric(body)
    }

    private suspend fun playLyricInfo(song: Song, qrc: Boolean): String? {
        val mid = song.mid.filter(Char::isLetterOrDigit)
        val data = """{"comm":{"ct":24,"cv":0},"req":{"module":"music.musichallSong.PlayLyricInfo","method":"GetPlayLyricInfo",""" +
            """"param":{"songMID":"$mid","songID":${song.id},"trans":1,"roma":0,"crypt":0,"qrc":${if (qrc) 1 else 0},"type":-1}}}"""
        return get("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=${Http.enc(data)}", HEADERS)
    }

    companion object {
        /** Shown as where lyrics came from, and kept in the cache */
        const val NAME = "QQ Music"
        private val HEADERS = mapOf("User-Agent" to BROWSER_AGENT, "Referer" to "https://y.qq.com/")
        /** "此歌曲为没有填词的纯音乐，请您欣赏" */
        private const val INSTRUMENTAL = "没有填词的纯音乐"

        /** A JSONP answer ("MusicJsonCallback({...})") as its JSON */
        private fun unwrap(body: String): String {
            val t = body.trim()
            if (t.startsWith("{") || t.startsWith("[")) return t
            val open = t.indexOf('(')
            val close = t.lastIndexOf(')')
            return if (open in 0 until close) t.substring(open + 1, close) else t
        }

        fun parseSearch(body: String): List<Candidate<Song>> {
            val root = parseJson(unwrap(body), "QQ Music")
            val code = root.num("code", 0)
            if (code != 0L) throw IOException("QQ Music: code $code")
            val items = root.field("data").field("song").array("itemlist") ?: return emptyList()
            return items.mapNotNull { o ->
                val mid = o.str("mid")
                if (mid.isEmpty()) return@mapNotNull null
                Candidate(HtmlText.decode(o.str("name")), emptyList(), TitleCleaner.splitArtists(HtmlText.decode(o.str("singer"))), 0L, Song(mid, o.num("id")))
            }
        }

        fun parseDetails(body: String): Map<String, Candidate<Song>> {
            val tracks = parseJson(body, "QQ Music").field("req").field("data").array("tracks") ?: return emptyMap()
            val out = LinkedHashMap<String, Candidate<Song>>()
            for (t in tracks) {
                val mid = t.str("mid")
                if (mid.isEmpty()) continue
                val name = t.str("name")
                val title = t.str("title")
                val artists = t.array("singer").orEmpty().map { it.str("name") }.filter { it.isNotBlank() }
                out[mid] = Candidate(
                    title = name.ifEmpty { title },
                    altTitles = if (title.isNotEmpty() && title != name) listOf(title) else emptyList(),
                    artists = artists,
                    durationMs = t.num("interval") * 1000,
                    payload = Song(mid, t.num("id")),
                )
            }
            return out
        }

        /**
         *  PlayLyricInfo's answer when asked for QRC: the lyric is hex, QQ's encrypted QRC (see
         *  [QrcCipher]), each line with its words' timing. Null when there is none this can read
         *  (then the LRC is asked for instead).
         */
        fun parsePlayQrc(body: String): ParsedLyrics? {
            val req = parseJson(body, "QQ Music lyric").field("req")
            if (req.num("code", -1) != 0L) return null
            val data = req.field("data")
            val hex = data.str("lyric")
            if (hex.isBlank() || !isHex(hex)) return null
            val content = QrcCipher.decrypt(hex)?.let(::qrcContent) ?: return null
            if (content.contains(INSTRUMENTAL)) return ParsedLyrics(synced = false, lines = emptyList(), instrumental = true)
            val timed = WordTiming.qrc(content)
            if (timed.isEmpty()) return null
            val main = LrcParser.parse(WordTiming.asLrc(timed))
            if (main.lines.isEmpty()) return null
            //The translation is timed to QQ's LRC, a little off the QRC's lines at times
            val trans = LrcParser.parse(HtmlText.decode(transText(data.str("trans"))))
            return WordTiming.attach(LrcParser.mergeTranslation(main, trans, toleranceMs = 500), timed)
        }

        /** A translation in a QRC answer: encrypted like the lyric, or base64; "" when unreadable */
        private fun transText(s: String): String = when {
            s.isBlank() -> ""
            isHex(s) -> QrcCipher.decrypt(s)?.let { qrcContent(it) } ?: ""
            else -> try {
                fromBase64(s)
            } catch (e: IOException) {
                ""
            }
        }

        /** The lyric text in a decrypted QRC: its XML's LyricContent, entities decoded; or the text itself when it isn't XML */
        fun qrcContent(text: String): String? {
            val t = text.trim()
            if (!t.startsWith("<")) return t.takeIf { it.isNotEmpty() }
            val m = QRC_CONTENT.find(t) ?: return null
            return HtmlText.decode(m.groupValues[1])
        }

        private val QRC_CONTENT = Regex("LyricContent=\"(.*?)\"\\s*/>", RegexOption.DOT_MATCHES_ALL)

        private fun isHex(s: String) = s.length % 2 == 0 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

        /** PlayLyricInfo's answer: base64 lyric and translation. Null when the song has none on file. */
        fun parsePlayLyric(body: String): ParsedLyrics? {
            val req = parseJson(body, "QQ Music lyric").field("req")
            val code = req.num("code", -1)
            if (code != 0L) throw IOException("QQ Music: code $code")
            val data = req.field("data")
            if (data.num("crypt") != 0L) throw IOException("QQ Music: encrypted lyric")
            return build(fromBase64(data.str("lyric")), fromBase64(data.str("trans")))
        }

        private fun fromBase64(s: String): String {
            if (s.isBlank()) return ""
            return try {
                String(java.util.Base64.getMimeDecoder().decode(s), Charsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                throw IOException("QQ Music: bad lyric", e)
            }
        }

        /** The plain lyric endpoint's answer as lyrics with their translation; null when the song has none on file. */
        fun parseLyric(body: String): ParsedLyrics? {
            val root = parseJson(unwrap(body), "QQ Music lyric")
            val code = root.num("code", 0)
            if (code == -1901L) return null
            if (code != 0L) throw IOException("QQ Music: code $code")
            return build(root.str("lyric"), root.str("trans"))
        }

        /** The LRC with its translation under each line; entities decoded. Null for no lyrics. */
        fun build(lyric: String, trans: String): ParsedLyrics? {
            val text = HtmlText.decode(lyric)
            if (text.contains(INSTRUMENTAL)) return ParsedLyrics(synced = false, lines = emptyList(), instrumental = true)
            val main = LrcParser.parse(text)
            if (main.lines.isEmpty()) return null
            return LrcParser.mergeTranslation(main, LrcParser.parse(HtmlText.decode(trans)))
        }
    }
}
