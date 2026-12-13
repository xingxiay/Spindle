package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout

/** How one lookup ended. */
internal sealed interface Outcome {
    /** [tried]: the sources asked, so one left out (a translating one, a lazy plain-only one) can still be asked later */
    data class Found(val lyrics: ParsedLyrics, val source: String, val id: String, val tried: Set<LyricsSourceId>) : Outcome

    /** Nothing in [tried]. [partial]: a source failed (not for lack of a connection) while another found nothing */
    data class NotFound(val tried: Set<LyricsSourceId>, val partial: Boolean) : Outcome
    data class Failed(val offline: Boolean) : Outcome
}

/**
 *  What asking for a translated version came to: [answered], the sources that answered (with
 *  something or with nothing), so they aren't asked again; [hit], the version taken (null: nothing
 *  sure enough).
 */
internal data class TranslatedAsk(val answered: Set<LyricsSourceId>, val hit: ProviderHit?)

/**
 *  Asks the providers in the user's order, skipping those switched off, and keeps the best answer:
 *  synced lyrics (or a clear "instrumental") end the search at once; plain text is kept in case a
 *  later source has timing, so synced beats plain whatever the order, and the order breaks ties.
 *  A match whose length is too far off has its timing dropped.
 *
 *  Plain-only sources ([LyricsSourceId.plainOnly]: lyrics.ovh) are lazy: asked only once every other
 *  source on has had its say without synced lyrics, and only when they rank above the first plain
 *  answer (otherwise they couldn't change the result).
 *
 *  When Chinese translations are on and the synced lyrics chosen have none (a bilingual LRC's
 *  romaji or English line isn't one), the sources on that carry translations ([LyricsSourceId.translations]:
 *  NetEase, QQ Music, Kugou) and haven't had their say in this lookup are asked for the same song,
 *  all at once; the first in the user's order with a sure match whose synced lyrics have a Chinese
 *  translation replaces the answer.
 *
 *  Pure apart from [log] and the providers themselves; unit-tested with fakes.
 */
internal class LyricsResolver(
    private val providers: Map<LyricsSourceId, LyricsProvider> =
        listOf(LrclibProvider(), NeteaseProvider(), QQMusicProvider(), KugouProvider(), LyricsOvhProvider()).associateBy { it.id },
    private val timeoutMs: Long = PROVIDER_TIMEOUT_MS,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
) {
    /** [sources]: the ones switched on, in order; [translate]: Chinese translations are wanted. */
    suspend fun resolve(track: Track, sources: List<LyricsSourceId>, translate: Boolean, exclude: Set<String>): Outcome {
        val query = TitleCleaner.query(track.title, track.artist)
        val order = sources.distinct().filter { it in providers }
        //Plain answers by position in the order: the first one is kept if nothing has timing
        val plain = arrayOfNulls<ProviderHit>(order.size)
        //Some source answered, if only with "nothing"
        var answered = false
        //One per source that failed: whether it was for lack of a connection
        val errors = ArrayList<Boolean>()
        //The sources that have had their say: they aren't asked again for a translation
        val asked = LinkedHashSet<LyricsSourceId>()
        var offline = false

        //Asks source [i]; returns its answer when that settles the lookup (synced, or "instrumental")
        suspend fun ask(i: Int): ProviderHit? {
            val id = order[i]
            val provider = providers.getValue(id)
            asked += id
            val hit = try {
                withTimeout(timeoutMs) { provider.find(query, track.title, track.durationMs, exclude) }
            } catch (e: TimeoutCancellationException) {
                log("${provider.name} lookup timed out")
                errors += false
                return null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("${provider.name} lookup failed: $e")
                val off = Http.isOffline(e)
                errors += off
                //No connection: the next provider won't fare better
                if (off) offline = true
                return null
            }
            answered = true
            if (hit == null) return null
            val adjusted = if (hit.match.timingUnreliable && hit.lyrics.synced) hit.copy(lyrics = unsync(hit.lyrics)) else hit
            if (adjusted.lyrics.synced || adjusted.lyrics.instrumental) return adjusted
            plain[i] = adjusted
            return null
        }

        for (i in order.indices) {
            if (offline) break
            if (order[i].plainOnly) continue
            val settled = ask(i) ?: continue
            var pick = settled
            if (translate && settled.lyrics.synced && !hasChineseTranslation(settled.lyrics)) {
                val others = order.filter { it.translations && it !in asked }
                if (others.isNotEmpty()) {
                    val t = translatedVersion(query, track, exclude, others)
                    asked += t.answered
                    t.hit?.let { pick = it }
                }
            }
            return Outcome.Found(pick.lyrics, pick.source, pick.id, asked)
        }
        //Nothing synced: the plain-only sources ranked above the first plain answer get their turn
        val firstPlain = plain.indexOfFirst { it != null }.let { if (it < 0) order.size else it }
        for (i in 0 until firstPlain) {
            if (offline) break
            if (!order[i].plainOnly) continue
            //A plain-only source can still say "instrumental": as good as anything plain
            ask(i)?.let { plain[i] = it }
            if (plain[i] != null) break
        }
        plain.firstOrNull { it != null }?.let { return Outcome.Found(it.lyrics, it.source, it.id, asked) }
        return when {
            errors.isEmpty() -> Outcome.NotFound(order.toSet(), partial = false)
            answered && errors.none { it } -> Outcome.NotFound(order.toSet(), partial = true)
            else -> Outcome.Failed(offline = errors.all { it })
        }
    }

    /**
     *  Synced lyrics with Chinese translations for a song another source already answered, from the
     *  first of [sources] (in order) that is just as sure it's the same recording. They are asked at
     *  once, so this takes as long as the slowest, not the sum. Any problem asking one means keeping
     *  the answer there is, so errors here never fail the lookup (they leave it out of [TranslatedAsk.answered]).
     */
    suspend fun translatedVersion(track: Track, exclude: Set<String>, sources: List<LyricsSourceId>): TranslatedAsk =
        translatedVersion(TitleCleaner.query(track.title, track.artist), track, exclude, sources)

    private suspend fun translatedVersion(query: TitleCleaner.Query, track: Track, exclude: Set<String>, sources: List<LyricsSourceId>): TranslatedAsk {
        val list = sources.distinct().filter { it in providers }
        if (list.isEmpty()) return TranslatedAsk(emptySet(), null)
        return coroutineScope {
            val asks = list.map { id -> async { askForTranslation(providers.getValue(id), query, track, exclude) } }
            val answered = LinkedHashSet<LyricsSourceId>()
            for ((k, a) in asks.withIndex()) {
                val (ok, hit) = a.await()
                if (ok) answered += list[k]
                if (hit != null) {
                    //Those further down the order can't win any more
                    asks.forEach { it.cancel() }
                    return@coroutineScope TranslatedAsk(answered, hit)
                }
            }
            TranslatedAsk(answered, null)
        }
    }

    /** Whether [provider] answered, and its version when it is a sure match with Chinese translations. */
    private suspend fun askForTranslation(provider: LyricsProvider, query: TitleCleaner.Query, track: Track, exclude: Set<String>): Pair<Boolean, ProviderHit?> {
        val hit = try {
            withTimeout(timeoutMs) { provider.find(query, track.title, track.durationMs, exclude) }
        } catch (e: TimeoutCancellationException) {
            return false to null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("${provider.name} translation lookup failed: $e")
            return false to null
        }
        return true to hit?.takeIf { it.match.strong && it.lyrics.synced && hasChineseTranslation(it.lyrics) }
    }

    /** The match's length differs too much for its timing to fit this recording: keep the words only. */
    private fun unsync(l: ParsedLyrics): ParsedLyrics {
        val lines = ArrayList<LyricLine>(l.lines.size)
        for (line in l.lines) {
            if (line.text.isEmpty() && (lines.isEmpty() || lines.last().text.isEmpty())) continue
            lines += line.copy(timeMs = -1, words = null)
        }
        while (lines.isNotEmpty() && lines.last().text.isEmpty()) lines.removeAt(lines.lastIndex)
        return l.copy(synced = false, lines = lines)
    }

    companion object {
        private const val TAG = "SpindleLyrics"
        /** One source taking longer than this counts as a failure of that source */
        const val PROVIDER_TIMEOUT_MS = 15_000L

        /**
         *  A Chinese translation under at least a third of the sung lines: worth preferring for it. A
         *  bilingual LRC's romaji or English line doesn't count, so NetEase is still asked for its own.
         */
        fun hasChineseTranslation(l: ParsedLyrics): Boolean {
            val sung = l.lines.count { it.text.isNotBlank() }
            return sung > 0 && l.lines.count { line -> line.translation?.let(TranslationRules::isChinese) == true } * 3 >= sung
        }
    }
}
