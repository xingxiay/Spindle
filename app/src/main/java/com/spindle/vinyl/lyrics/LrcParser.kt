package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine

/** Lyrics as a provider returned them, before they are tied to a track key. */
internal data class ParsedLyrics(
    val synced: Boolean,
    val lines: List<LyricLine>,
    val instrumental: Boolean = false,
) {
    val isEmpty: Boolean get() = !instrumental && lines.none { it.text.isNotBlank() }
}

/**
 *  LRC parsing and clean-up. Pure Kotlin, unit-tested.
 *
 *  Line rules shared by everything this layer publishes:
 *  - Synced lyrics are sorted by time; exact duplicates (same time and text) are dropped.
 *  - A line with empty text marks a gap (an instrumental break): it ends the previous line's
 *    highlight. Runs of gaps are collapsed, and leading gaps are dropped.
 *  - Plain lyrics have timeMs = -1; an empty line there separates stanzas (never two in a row).
 *  - Credit lines at the start or end ("作词 : 唐恬", "Composer: ...", "未经许可，不得翻唱") are removed:
 *    they are metadata, and highlighting them while the intro plays reads as if they were sung.
 */
internal object LrcParser {

    /** [00:12.34], [00:12:34], [00:12], [123:04.5]: minutes may exceed 59, fraction is 1–3 digits */
    private val TIME_TAG = Regex("\\[(\\d{1,4}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val META_TAG = Regex("^\\[([A-Za-z#]+):(.*)]$")
    /** Enhanced-LRC word timing: <00:12.34> */
    private val WORD_TAG = Regex("<\\d{1,4}:\\d{1,2}(?:[.:]\\d{1,3})?>")

    fun parse(text: String?): ParsedLyrics {
        if (text.isNullOrBlank()) return ParsedLyrics(false, emptyList())
        var offset = 0L
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<String>()
        for (rawLine in text.split(LINE_BREAK)) {
            val line = rawLine.trim()
            if (line.isEmpty()) {
                plain += ""
                continue
            }
            var pos = 0
            val times = ArrayList<Long>(2)
            while (true) {
                val m = TIME_TAG.matchAt(line, pos) ?: break
                times += toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                pos = m.range.last + 1
                while (pos < line.length && line[pos] == ' ' && TIME_TAG.matchAt(line, pos + 1) != null) pos++
            }
            if (times.isEmpty()) {
                val meta = META_TAG.matchEntire(line)
                if (meta != null) {
                    if (meta.groupValues[1].equals("offset", ignoreCase = true)) {
                        offset = meta.groupValues[2].trim().removePrefix("+").toLongOrNull() ?: offset
                    }
                    continue
                }
                plain += cleanText(line)
                continue
            }
            val content = cleanText(line.substring(pos))
            for (t in times) timed += LyricLine(t, content)
        }

        if (timed.isNotEmpty()) {
            //Positive offset: the lyrics come earlier (LRC convention)
            val shifted = if (offset != 0L) timed.map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) } else timed
            return ParsedLyrics(true, foldBilingualPairs(normaliseSynced(shifted)))
        }
        return ParsedLyrics(false, normalisePlain(plain))
    }

    /** Puts [translation]'s lines under the [main] line within [toleranceMs] of each; both synced. */
    fun mergeTranslation(main: ParsedLyrics, translation: ParsedLyrics, toleranceMs: Long = 200): ParsedLyrics {
        if (!main.synced || !translation.synced) return main
        val tr = translation.lines.filter { isUsefulTranslation(it.text) }
        if (tr.isEmpty()) return main
        val merged = main.lines.map { line ->
            if (line.text.isBlank()) return@map line
            val best = nearest(tr, line.timeMs)
            if (best != null && kotlin.math.abs(best.timeMs - line.timeMs) <= toleranceMs && best.text != line.text) {
                line.copy(translation = best.text)
            } else line
        }
        return main.copy(lines = merged)
    }

    /**
     *  Drops credit lines from the start and the end (see the class doc), and header lines at the
     *  start: the title with the artist ("孤勇者 - 陈奕迅"), or the bare title when it comes in the
     *  first second and credits follow it. A song may well open by singing its title, so a bare
     *  title anywhere else stays. Lines in the middle are never touched.
     */
    fun stripCredits(lyrics: ParsedLyrics, title: String = "", artist: String = ""): ParsedLyrics {
        val lines = lyrics.lines
        if (lines.isEmpty()) return lyrics
        val titleC = TextMatch.compact(title)
        val artistC = TextMatch.compact(artist)
        //"晴天 - 周杰伦 (Jay Chou)", "Artist - Title"; "孤勇者" at 0:00 over "作词 : 唐恬"
        fun isHeader(i: Int): Boolean {
            if (titleC.isEmpty()) return false
            val line = lines[i]
            val c = TextMatch.compact(line.text)
            if (artistC.isNotEmpty() && c.contains(titleC) && c.contains(artistC) && (c.startsWith(titleC) || c.startsWith(artistC))) return true
            if (c != titleC || line.timeMs > HEADER_WINDOW_MS) return false
            val next = lines.subList(i + 1, lines.size).firstOrNull { it.text.isNotBlank() } ?: return false
            return isCredit(next.text)
        }

        var start = 0
        while (start < lines.size) {
            val t = lines[start].text
            if (t.isBlank() || isCredit(t) || isHeader(start)) start++ else break
        }
        var end = lines.size
        while (end > start) {
            val t = lines[end - 1].text
            if (t.isBlank() || isCredit(t)) end-- else break
        }
        if (start == 0 && end == lines.size) return lyrics
        //Keep a trailing gap after the last sung line so its highlight ends
        if (start >= end) return lyrics.copy(lines = emptyList())
        val kept = lines.subList(start, end).toMutableList()
        //Only when strictly later: a gap at the last line's own time would win the highlight from it
        if (lyrics.synced && end < lines.size && lines[end].timeMs > kept.last().timeMs) kept += LyricLine(lines[end].timeMs, "")
        return lyrics.copy(lines = kept)
    }

    /** The whole text is an "instrumental, enjoy" marker (NetEase: "纯音乐，请欣赏"). */
    fun isInstrumentalMarker(lyrics: ParsedLyrics): Boolean {
        val texts = lyrics.lines.map { it.text }.filter { it.isNotBlank() }
        return texts.isNotEmpty() && texts.size <= 2 && texts.all { INSTRUMENTAL.containsMatchIn(it) }
    }

    fun isCredit(text: String): Boolean {
        val t = TextMatch.nfkc(text)
        if (NOTICE.containsMatchIn(t)) return true
        val m = CREDIT.matchEntire(t) ?: return false
        val key = m.groupValues[1].trim()
        return key.length <= 24 && CREDIT_KEY.containsMatchIn(key)
    }

    private fun toMs(min: String, sec: String, frac: String): Long {
        val f = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.toLong()
        }
        return min.toLong() * 60_000 + sec.toLong() * 1000 + f
    }

    private fun cleanText(s: String): String = WORD_TAG.replace(s, "").replace(SPACES, " ").trim()

    private fun normaliseSynced(lines: List<LyricLine>): List<LyricLine> {
        val sorted = lines.sortedBy { it.timeMs } //stable: same-time lines keep file order
        val out = ArrayList<LyricLine>(sorted.size)
        val seen = HashSet<Pair<Long, String>>()
        for (l in sorted) {
            if (!seen.add(l.timeMs to l.text)) continue
            if (l.text.isEmpty()) {
                //Leading gaps, runs of gaps, and gaps at the same instant as a real line carry nothing
                if (out.isEmpty() || out.last().text.isEmpty()) continue
                if (out.last().timeMs == l.timeMs) continue
            } else if (out.isNotEmpty() && out.last().text.isEmpty() && out.last().timeMs == l.timeMs) {
                out.removeAt(out.lastIndex)
            }
            out += l
        }
        return out
    }

    /**
     *  Bilingual LRC files repeat each timestamp: the original line, then its translation. When most
     *  timestamps come in such pairs, the second line of each pair becomes the first one's translation.
     */
    private fun foldBilingualPairs(lines: List<LyricLine>): List<LyricLine> {
        val sung = lines.filter { it.text.isNotEmpty() }
        val groups = sung.groupBy { it.timeMs }
        val pairs = groups.values.count { it.size == 2 }
        if (groups.size < 4 || pairs * 2 < groups.size) return lines
        val out = ArrayList<LyricLine>(lines.size)
        var i = 0
        while (i < lines.size) {
            val a = lines[i]
            val b = lines.getOrNull(i + 1)
            if (a.text.isNotEmpty() && b != null && b.text.isNotEmpty() && b.timeMs == a.timeMs && groups[a.timeMs]?.size == 2) {
                out += a.copy(translation = b.text)
                i += 2
            } else {
                out += a
                i++
            }
        }
        return out
    }

    private fun normalisePlain(lines: List<String>): List<LyricLine> {
        val out = ArrayList<LyricLine>(lines.size)
        for (t in lines) {
            if (t.isEmpty() && (out.isEmpty() || out.last().text.isEmpty())) continue
            out += LyricLine(-1, t)
        }
        while (out.isNotEmpty() && out.last().text.isEmpty()) out.removeAt(out.lastIndex)
        return out
    }

    private fun nearest(lines: List<LyricLine>, time: Long): LyricLine? {
        var lo = 0
        var hi = lines.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs < time) lo = mid + 1 else hi = mid - 1
        }
        val a = lines.getOrNull(lo)
        val b = lines.getOrNull(lo - 1)
        return when {
            a == null -> b
            b == null -> a
            kotlin.math.abs(a.timeMs - time) <= kotlin.math.abs(b.timeMs - time) -> a
            else -> b
        }
    }

    /** NetEase fills untranslated lines with "//" or leaves them empty */
    private fun isUsefulTranslation(s: String) = s.isNotBlank() && s.trim('/', ' ').isNotEmpty()

    /** A bare-title header sits at the very start (plain lyrics, timed -1, count as the start too) */
    private const val HEADER_WINDOW_MS = 1_000L
    private val LINE_BREAK = Regex("\r\n|\r|\n")
    private val SPACES = Regex("[ \\t\\u3000]+")
    private val CREDIT = Regex("^([^:：]{1,24}?)\\s*[:：]\\s*(.+)$")
    private val CREDIT_KEY = Regex(
        "(?i)作词|作詞|作曲|编曲|編曲|词|詞|曲|制作|製作|监制|監製|出品|发行|發行|版权|版權|混音|母带|母帶|录音|錄音|" +
            "和声|和聲|合声|吉他|贝斯|貝斯|鼓|键盘|鍵盤|钢琴|鋼琴|弦乐|弦樂|小提琴|大提琴|演奏|配唱|人声|人聲|后期|後期|" +
            "统筹|統籌|企划|企劃|策划|策劃|营销|營銷|宣传|宣傳|推广|推廣|视觉|視覺|设计|設計|封面|摄影|攝影|原唱|翻唱|演唱|歌手|" +
            "出版|厂牌|廠牌|音乐|音樂|工作室|艺人|藝人|经纪|經紀|^op$|^sp$|isrc|" +
            "lyric|lyricist|written|writer|compos|arrang|produc|mix|master|record|engineer|vocal|guitar|bass|drum|" +
            "keyboard|piano|string|publish|label|programm|backing|chorus|executive|a&r|art direct|photograph|design"
    )
    private val NOTICE = Regex("未经.{0,12}许可|未經.{0,12}許可|不得翻唱|版权所有|版權所有|all rights reserved", RegexOption.IGNORE_CASE)
    private val INSTRUMENTAL = Regex("纯音乐|純音樂|请欣赏|請欣賞|^\\W*instrumental\\W*$|^\\W*inst\\.?\\W*$", RegexOption.IGNORE_CASE)
}
