package com.spindle.vinyl.floating

import com.spindle.vinyl.core.FloatingLines
import com.spindle.vinyl.core.LyricWord
import kotlin.math.min

/** A place in the floating lyrics: how big and how bright its words are, next to the line being sung. */
internal enum class Slot(
    /** Text size, relative to the line being sung */
    val scale: Float,
    /** How far the words' colour goes toward grey */
    val dim: Float,
) {
    /** The line being sung */
    Current(1f, 0f),
    /** Its translation, just under it */
    Translation(0.74f, 0.25f),
    /** The line just before or after */
    Near(0.8f, 0.45f),
    /** Two lines away */
    Far(0.7f, 0.62f),
}

/**
 *  One row of the floating lyrics. [standIn]: in the [Slot.Current] slot but not a line being sung (the song's name, "♪"), so dimmer.
 *  [words]: the line being sung, timed word by word by its source; the row fills as they are sung.
 */
internal data class LyricRow(val slot: Slot, val text: String, val standIn: Boolean = false, val words: List<LyricWord>? = null)

/** Lines shown before the one being sung */
internal val FloatingLines.before: Int
    get() = when (this) {
        FloatingLines.One, FloatingLines.Two -> 0
        FloatingLines.Three -> 1
        FloatingLines.Five -> 2
    }

/** Lines shown after the one being sung */
internal val FloatingLines.after: Int
    get() = when (this) {
        FloatingLines.One -> 0
        FloatingLines.Two, FloatingLines.Three -> 1
        FloatingLines.Five -> 2
    }

internal val FloatingLines.count: Int get() = before + 1 + after

/**
 *  The floating lyrics' width, in dp, in a room [room] dp wide (the screen less its bars and a
 *  margin). The width setting runs from the narrowest, which still fits the controls in two rows,
 *  to the widest: the whole room on a phone; on a tablet or a phone on its side, [MAX_DP] for
 *  text of [REFERENCE_SP], more for bigger text, so a short line isn't lost in a long bar.
 */
internal object FloatingWidth {
    const val MIN_DP = 240f
    const val MAX_DP = 520f
    private const val REFERENCE_SP = 18f

    fun widest(room: Float, textSp: Float): Float = min(room, MAX_DP * textSp / REFERENCE_SP)

    fun narrowest(room: Float, textSp: Float): Float = min(MIN_DP, widest(room, textSp))

    /** The width for the setting [t] (0..1) */
    fun of(t: Float, room: Float, textSp: Float): Float {
        val lo = narrowest(room, textSp)
        return lo + (widest(room, textSp) - lo) * t.coerceIn(0f, 1f)
    }

    /** The setting that gives [width]: the inverse of [of] */
    fun settingFor(width: Float, room: Float, textSp: Float): Float {
        val lo = narrowest(room, textSp)
        val span = widest(room, textSp) - lo
        return if (span <= 0f) 1f else ((width - lo) / span).coerceIn(0f, 1f)
    }
}
