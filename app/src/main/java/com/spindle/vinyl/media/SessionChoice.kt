package com.spindle.vinyl.media

/**
 *  Which of the system's media sessions is shown. Kept apart from [SessionTracker] and free of the
 *  framework's media classes, so the rules can be tested on their own.
 */
internal object SessionChoice {
    /**
     *  One live session. [playingSince]: when it last started playing, 0 if never seen playing.
     *  [order]: its place in the system's list (most recently active first).
     */
    class Candidate<T>(
        val item: T,
        val id: String,
        val ignored: Boolean,
        val playing: Boolean,
        val playingSince: Long,
        val hasMetadata: Boolean,
        val order: Int,
    )

    /** [keepPick] false: the user's pick is gone or was overtaken, so it is forgotten. */
    class Choice<T>(val shown: T?, val keepPick: Boolean)

    /**
     *  1. The user's pick ([pickedId], made at [pickedAt]) stays while it exists, unless it is not
     *     playing and another session started playing after the pick was made.
     *  2. Else the most recently started playing session.
     *  3. Else the session already shown ([shown], now paused), so pausing never empties the screen.
     *  4. Else the most recently played one, preferring sessions that have metadata.
     *  Ignored sessions are only ever shown when the user picks them explicitly.
     */
    fun <T> choose(all: List<Candidate<T>>, pickedId: String?, pickedAt: Long, shown: T?): Choice<T> {
        val picked = pickedId?.let { id -> all.firstOrNull { it.id == id } }
        if (picked != null) {
            val preempted = !picked.playing && all.any {
                it !== picked && !it.ignored && it.playing && it.playingSince > pickedAt
            }
            if (!preempted) return Choice(picked.item, keepPick = true)
        }
        val candidates = all.filter { !it.ignored }
        candidates.filter { it.playing }.maxByOrNull { it.playingSince }?.let { return Choice(it.item, keepPick = false) }
        if (shown != null) candidates.firstOrNull { it.item === shown }?.let { return Choice(it.item, keepPick = false) }
        val best = candidates.maxWithOrNull(
            compareBy<Candidate<T>>({ it.hasMetadata }, { it.playingSince }, { -it.order })
        )
        return Choice(best?.item, keepPick = false)
    }
}
