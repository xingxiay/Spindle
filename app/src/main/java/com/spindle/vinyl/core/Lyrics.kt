package com.spindle.vinyl.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One line of lyrics. [timeMs] is -1 for unsynced (plain) lyrics. */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    /** Translated line from the same source, if it has one */
    val translation: String? = null,
    /**
     *  When each word is sung, as the source timed it (Kugou KRC, NetEase yrc, QQ Music QRC); null
     *  for sources that time only lines, which are never split up by guesswork. The words' texts,
     *  in order, make up [text] exactly.
     */
    val words: List<LyricWord>? = null,
)

/** One word (or syllable, or character) of a line, sung from [startMs] to [endMs] */
data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

data class Lyrics(
    /** The [Track.key] these lyrics belong to */
    val trackKey: String,
    /** True when every line has a timestamp, sorted ascending */
    val synced: Boolean,
    val lines: List<LyricLine>,
    /** Human-readable source, e.g. "LRCLIB" or "NetEase Cloud Music" */
    val source: String,
    /** The song is instrumental (the source said so); show that instead of lines */
    val instrumental: Boolean = false,
    /** Some [LyricLine.translation]s are machine translations (Google), not the source's own */
    val machineTranslated: Boolean = false,
) {
    /** Index of the line being sung at [positionMs], or -1 before the first line / when unsynced. */
    fun lineIndexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }
}

sealed interface LyricsState {
    /** Nothing playing */
    data object Idle : LyricsState
    /** Turned off in settings */
    data object Disabled : LyricsState
    data class Loading(val trackKey: String) : LyricsState
    data class Found(val lyrics: Lyrics) : LyricsState
    data class NotFound(val trackKey: String) : LyricsState
    /** Lookup failed for a reason worth telling (offline...); the UI may offer a retry */
    data class Failed(val trackKey: String, val offline: Boolean) : LyricsState
}

/**
 *  Lyrics for the song in [PlayerHub]: the lyrics layer publishes, the UI observes.
 */
object LyricsHub {
    private val _state = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val state: StateFlow<LyricsState> = _state.asStateFlow()

    /** Only the lyrics layer calls this. */
    fun publish(state: LyricsState) {
        _state.value = state
    }

    /** Asks the lyrics layer to look the current song up again (e.g. after a failure). Set by the lyrics layer. */
    @Volatile
    var retry: () -> Unit = {}
}

/** No line in this place of [neighbourLines]: an empty row (past either end, or no lyrics at all) */
const val NO_LINE = Int.MIN_VALUE

/**
 *  Which lines stand around line [index] in a few-line view (the floating lyrics, stage mode's 3 and 5 lines):
 *  [before] rows above it, the line itself, [after] rows below, top to bottom. The neighbours skip the gaps
 *  between verses (blank lines): a gap shows only while it is the line being sung, as ♪, never as an empty
 *  row beside it. -1 (before the first line, where the song's name stands in) may come right above line 0.
 */
fun neighbourLines(lines: List<LyricLine>?, index: Int, before: Int, after: Int): IntArray {
    val rows = IntArray(before + 1 + after) { NO_LINE }
    rows[before] = index
    if (lines == null) return rows
    fun gap(k: Int) = k in lines.indices && lines[k].text.isBlank()
    var k = index - 1
    for (row in before - 1 downTo 0) {
        while (k >= 0 && gap(k)) k--
        if (k < -1) break
        rows[row] = k--
    }
    k = index + 1
    for (row in before + 1 until rows.size) {
        while (k < lines.size && gap(k)) k++
        if (k >= lines.size) break
        rows[row] = k++
    }
    return rows
}
