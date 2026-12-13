package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.LyricWord
import kotlin.math.abs

/**
 *  Word timing from the sources that have it: Kugou's KRC, NetEase's yrc, QQ Music's QRC. Each is
 *  read into [TimedLine]s, then [attach]ed to the lines the ordinary LRC path made (credits out,
 *  gaps, translations merged), each to the line with the same words starting close to it. A line
 *  nothing matches keeps whole-line timing: words are never made up. Pure Kotlin, unit-tested.
 */
internal object WordTiming {
    /** One line of a word-timed source: where it starts, and its words (see [normalize]) */
    data class TimedLine(val startMs: Long, val words: List<LyricWord>) {
        val text: String get() = words.joinToString("") { it.text }
    }

    private val LINE = Regex("^\\[(\\d{1,9}),(\\d{1,9})](.*)$")
    /** KRC: <offset from the line's start, duration, 0>word */
    private val KRC_TAG = Regex("<(\\d{1,9}),(-?\\d{1,9}),-?\\d+>")
    /** yrc: (start, duration, 0)word */
    private val YRC_TAG = Regex("\\((\\d{1,9}),(-?\\d{1,9}),-?\\d+\\)")
    /** QRC: word(start, duration) */
    private val QRC_TAG = Regex("\\((\\d{1,9}),(-?\\d{1,9})\\)")
    private val SPACES = Regex("[ \\t\\u3000]+")
    private val LINE_BREAK = Regex("\r\n|\r|\n")
    private val OFFSET = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)

    /** Kugou's KRC text: word offsets count from their line's start */
    fun krc(text: String): List<TimedLine> = read(text) { start, content ->
        tagged(content, KRC_TAG, textAfter = true) { m -> start + m.groupValues[1].toLong() to m.groupValues[2].toLong() }
    }

    /** NetEase's yrc text (its JSON credit lines are skipped) */
    fun yrc(text: String): List<TimedLine> = read(text) { _, content ->
        tagged(content, YRC_TAG, textAfter = true) { m -> m.groupValues[1].toLong() to m.groupValues[2].toLong() }
    }

    /** QQ Music's QRC lyric content (the LyricContent attribute, decoded) */
    fun qrc(text: String): List<TimedLine> = read(text) { _, content ->
        tagged(content, QRC_TAG, textAfter = false) { m -> m.groupValues[1].toLong() to m.groupValues[2].toLong() }
    }

    /**
     *  [lines] as LRC ("[mm:ss.xxx]words", their offset already applied): for sources (QRC) that
     *  have no LRC of their own to attach the words to.
     */
    fun asLrc(lines: List<TimedLine>): String {
        val sb = StringBuilder()
        for (l in lines) sb.append(stamp(l.startMs)).append(l.text).append('\n')
        return sb.toString()
    }

    /**
     *  [lyrics] with each line's words from [timed]: the unused timed line within [toleranceMs]
     *  of it, nearest first, with the same text (spaces and case aside). The line takes the timed
     *  line's start (when that keeps the order) and its text, which is what the words spell.
     */
    fun attach(lyrics: ParsedLyrics, timed: List<TimedLine>, toleranceMs: Long = 1_500): ParsedLyrics {
        if (!lyrics.synced || timed.isEmpty()) return lyrics
        val pool = timed.sortedBy { it.startMs }
        val keys = pool.map { key(it.text) }
        val used = BooleanArray(pool.size)
        val lines = lyrics.lines
        val out = ArrayList<LyricLine>(lines)
        var attached = 0
        for ((i, line) in lines.withIndex()) {
            if (line.text.isBlank()) continue
            val k = key(line.text)
            var best = -1
            var bestDistance = Long.MAX_VALUE
            for (j in pool.indices) {
                if (used[j]) continue
                val d = abs(pool[j].startMs - line.timeMs)
                if (d <= toleranceMs && d < bestDistance && keys[j] == k) {
                    best = j
                    bestDistance = d
                }
            }
            if (best < 0) continue
            used[best] = true
            val t = pool[best]
            val before = out.getOrNull(i - 1)?.timeMs ?: Long.MIN_VALUE
            val after = lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
            val start = if (t.startMs in (before + 1) until after) t.startMs else line.timeMs
            out[i] = line.copy(timeMs = start, text = t.text, words = t.words)
            attached++
        }
        return if (attached == 0) lyrics else lyrics.copy(lines = out)
    }

    /**
     *  Words as one line reads them: runs of spaces as one, none at the ends, empty words dropped,
     *  so their texts together are the line as [LrcParser] would clean it. Null: nothing sung.
     */
    fun normalize(raw: List<LyricWord>): List<LyricWord>? {
        val out = ArrayList<LyricWord>(raw.size)
        var afterSpace = true
        for (w in raw) {
            var t = w.text.replace(SPACES, " ")
            if (afterSpace) t = t.trimStart(' ')
            if (t.isEmpty()) continue
            out += w.copy(text = t)
            afterSpace = t.endsWith(' ')
        }
        while (out.isNotEmpty()) {
            val last = out.last()
            val t = last.text.trimEnd(' ')
            if (t.isEmpty()) {
                out.removeAt(out.lastIndex)
            } else {
                out[out.lastIndex] = last.copy(text = t)
                break
            }
        }
        return out.takeIf { words -> words.any { it.text.isNotBlank() } }
    }

    private fun read(text: String, words: (Long, String) -> List<LyricWord>): List<TimedLine> {
        val offset = offsetLine(text)?.let { OFFSET.matchEntire(it)?.groupValues?.get(1)?.removePrefix("+")?.toLongOrNull() } ?: 0L
        val out = ArrayList<TimedLine>()
        for (raw in text.split(LINE_BREAK)) {
            val m = LINE.matchEntire(raw.trim()) ?: continue
            val start = m.groupValues[1].toLong()
            val ws = normalize(words(start, m.groupValues[3])) ?: continue
            //Positive offset: everything comes earlier (LRC convention, as LrcParser applies it)
            val shifted = if (offset == 0L) ws else ws.map { it.copy(startMs = (it.startMs - offset).coerceAtLeast(0), endMs = (it.endMs - offset).coerceAtLeast(0)) }
            out += TimedLine((start - offset).coerceAtLeast(0), shifted)
        }
        return out
    }

    /** The words between [tag]s: each tag times the text after it ([textAfter]) or before it */
    private inline fun tagged(content: String, tag: Regex, textAfter: Boolean, times: (MatchResult) -> Pair<Long, Long>): List<LyricWord> {
        val tags = tag.findAll(content).toList()
        val out = ArrayList<LyricWord>(tags.size)
        for ((i, m) in tags.withIndex()) {
            val text = if (textAfter) {
                content.substring(m.range.last + 1, tags.getOrNull(i + 1)?.range?.first ?: content.length)
            } else {
                content.substring(tags.getOrNull(i - 1)?.range?.last?.plus(1) ?: 0, m.range.first)
            }
            val (start, duration) = times(m)
            out += LyricWord(start, start + duration.coerceAtLeast(0), text)
        }
        return out
    }

    private fun offsetLine(text: String): String? =
        text.split(LINE_BREAK).firstNotNullOfOrNull { l -> l.trim().takeIf { OFFSET.matches(it) } }

    /** Same words, whatever the spacing or case */
    private fun key(s: String): String = s.filterNot { it.isWhitespace() }.lowercase()

    private fun stamp(ms: Long) = "[%d:%02d.%03d]".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)
}
