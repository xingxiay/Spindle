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
