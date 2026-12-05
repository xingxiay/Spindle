package com.spindle.vinyl.lyrics

import kotlin.math.abs

/** A search result from any provider, reduced to what matching needs. */
internal data class Candidate<T>(
    val title: String,
    /** Other names the source lists for the song (aliases, translated titles) */
    val altTitles: List<String>,
    val artists: List<String>,
    /** <= 0 when unknown */
    val durationMs: Long,
    val payload: T,
)

internal data class Scored<T>(val candidate: Candidate<T>, val score: Double, val titleSim: Double, val durationDeltaMs: Long?) {
    /** Good enough to stop asking further queries / providers. Never without both lengths to compare. */
    val strong: Boolean get() = durationDeltaMs != null && score >= Matcher.STRONG && titleSim >= 0.9 && !timingUnreliable

    /** Duration is off by enough that synced timing would be wrong; show the words unsynced */
    val timingUnreliable: Boolean get() = durationDeltaMs != null && durationDeltaMs > Matcher.SYNC_TOLERANCE_MS
}

/**
 *  Scores search results against the playing track and rejects weak ones: better no lyrics than
 *  someone else's. Pure Kotlin, unit-tested.
 *
 *  - Title: best similarity between any cleaned query title and the candidate's cleaned title or
 *    alias (normalised: NFKC, case, accents, common traditional → simplified; see [titleSimilarity]
 *    for one title inside another). Must be ≥ 0.75.
 *  - Artist: best overlap between the artist names; must be ≥ 0.5. When the "artist" is only a
 *    channel name (YouTube "XYZ - Topic", "...VEVO"), an exact title within 3 s will do instead.
 *    A romanised name ("Kenshi Yonezu") can't match the original ("米津玄師") here: the provider
 *    looks the artist up and adds the original names to the query (see NeteaseProvider).
 *  - Duration: |Δ| ≤ 3 s is strong, ≤ 5 s good, ≤ 15 s acceptable; > 15 s only for the very same
 *    title (≥ 0.99), and then the lyrics are shown unsynced; > 60 s is rejected. With a length
 *    missing on either side the title must be all but identical (≥ 0.97), and the match is never
 *    [Scored.strong], so every query and source is still asked.
 *  - A version the track doesn't have (live, remix, cover, sped up...) costs enough to reject it
 *    unless everything else is perfect; an instrumental or karaoke version is always rejected.
 */
internal object Matcher {
    const val SYNC_TOLERANCE_MS = 15_000L
    private const val MAX_DELTA_MS = 60_000L
    const val ACCEPT = 0.62
    const val STRONG = 0.85
    /** Titles one inside the other with real words left over: below the 0.75 a title needs */
    private const val CONTAINED_OTHER_SONG = 0.7

    fun <T> score(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, c: Candidate<T>): Scored<T>? {
        val wanted = query.titles.filter { TextMatch.compact(it).isNotEmpty() }
        if (wanted.isEmpty()) return null
        val names = (listOf(c.title) + c.altTitles).filter { it.isNotBlank() }
        var titleSim = 0.0
        for (n in names) {
            val cleaned = TitleCleaner.clean(n).ifEmpty { n }
            for (w in wanted) titleSim = maxOf(titleSim, titleSimilarity(w, cleaned), titleSimilarity(w, n) * 0.95)
        }
        if (titleSim < 0.75) return null

        val hasArtist = query.artists.isNotEmpty()
        val artistSim = if (hasArtist) TextMatch.artistSimilarity(query.artists, c.artists) else 0.5

        val delta = if (durationMs > 0 && c.durationMs > 0) abs(durationMs - c.durationMs) else null
        if (delta != null && delta > MAX_DELTA_MS) return null
        //Part 1 vs Part 2, the single vs the album cut: lengths this far apart need the very same title
        if (delta != null && delta > SYNC_TOLERANCE_MS && titleSim < 0.99) return null
        //Nothing to check the length against: only the title can vouch for it
        if (delta == null && titleSim < 0.97) return null
        val durScore = when {
            delta == null -> 0.5
            delta <= 3_000 -> 1.0
            delta <= 5_000 -> 0.85
            delta <= SYNC_TOLERANCE_MS -> 0.55
            else -> 0.0
        }

        if (hasArtist && artistSim < 0.5) {
            //A real artist must match. A channel name may not: then an exact title of the same length will do
            if (query.artistTrusted || !(titleSim >= 0.99 && delta != null && delta <= 3_000)) return null
        }

        //Versions the candidate is that the track isn't
        val trackMarkers = TitleCleaner.versionMarkers(rawTitle)
        val candMarkers = names.flatMapTo(HashSet()) { TitleCleaner.versionMarkers(it) }
        val extra = candMarkers - trackMarkers
        //An instrumental / karaoke track has no words to show, whatever else matches
        if ("instrumental" in extra) return null
        val penalty = 0.45 * extra.size

        var score = 0.5 * titleSim + 0.3 * artistSim + 0.2 * durScore - penalty
        if (delta != null && delta > SYNC_TOLERANCE_MS) score -= 0.15
        return if (score >= ACCEPT) Scored(c, score, titleSim, delta) else null
    }

    /** Every name in Latin letters (no Chinese / Japanese / Korean): maybe a romanised name, "Kenshi Yonezu" */
    fun romanised(names: List<String>): Boolean =
        names.isNotEmpty() && names.all { n -> !TextMatch.hasCjk(n) && n.any { it.isLetter() } }

    /**
     *  0..1 similarity of a wanted title and a candidate's, both as written. One inside the other
     *  counts as close only when what is left over is decoration (video noise, a version marker,
     *  which [score] then weighs) or when the shorter one is most of the longer, as whole words.
     *  Otherwise it is another song ("Love" / "Lovers", "晴天" / "晴天娃娃") and stays below the bar,
     *  however many letters they share.
     */
    fun titleSimilarity(wanted: String, name: String): Double {
        val a = TextMatch.compact(wanted)
        val b = TextMatch.compact(name)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val dice = TextMatch.dice(a, b)
        val aShorter = a.length <= b.length
        val (short, long) = if (aShorter) a to b else b to a
        val at = long.indexOf(short)
        if (at < 0) return dice
        val rest = long.removeRange(at, at + short.length)
        val decoration = TitleCleaner.clean(rest).isEmpty() || TitleCleaner.versionMarkers(rest).isNotEmpty()
        val mostOf = short.length >= 0.6 * long.length &&
            (if (aShorter) TextMatch.containsWords(name, wanted) else TextMatch.containsWords(wanted, name))
        return if (decoration || mostOf) maxOf(dice, TextMatch.containment(short, long)) else minOf(dice, CONTAINED_OTHER_SONG)
    }

    /** Best first; ties go to the earlier candidate (the source's own ranking) */
    fun <T> rank(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, candidates: List<Candidate<T>>): List<Scored<T>> =
        candidates.mapNotNull { score(query, rawTitle, durationMs, it) }.sortedByDescending { it.score }
}
