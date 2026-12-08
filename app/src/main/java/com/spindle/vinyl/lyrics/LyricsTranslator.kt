package com.spindle.vinyl.lyrics

import android.util.Log
import com.spindle.vinyl.core.LyricLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.security.MessageDigest

/**
 *  Puts translations in the target language under a song's lyric lines, as [TranslationRules]
 *  plans: the source's own translation kept, NetEase's Simplified Chinese converted, or the
 *  original lines machine-translated by [translator].
 *
 *  [fill] shows the lines at once — with the translations already known, from memory — and again as
 *  each batch comes back. Finished translations are kept in [store]; a song already in the target
 *  language is remembered as such. A failure is only logged: what came back stays on screen, and
 *  the rest is asked again after each of [retryDelaysMs], then no more until the song comes round
 *  again. Cancel the call (a new song, another language) to stop.
 */
internal class LyricsTranslator(
    private val translator: Translator,
    private val store: TranslationStore,
    private val retryDelaysMs: LongArray = longArrayOf(30_000, 120_000),
    private val log: (String) -> Unit = { Log.w(TAG, it) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** What to show: [lines] with their translations; [machine] when any of those is a machine translation */
    data class Shown(val lines: List<LyricLine>, val machine: Boolean)

    /** [target]: a language tag ("zh-Hans", "zh-Hant": Settings.translationTarget), null for no translations. */
    suspend fun fill(lines: List<LyricLine>, target: String?, show: (Shown) -> Unit) {
        when (val plan = TranslationRules.plan(lines, target)) {
            TranslationPlan.None -> show(Shown(TranslationRules.stripped(lines), false))
            TranslationPlan.Human -> show(Shown(lines, false))
            is TranslationPlan.Machine -> machine(lines, plan, target!!, show)
        }
    }

    private suspend fun machine(lines: List<LyricLine>, plan: TranslationPlan.Machine, target: String, show: (Shown) -> Unit) {
        val unique = plan.unique
        val key = keyOf(translator.name, plan.from, plan.to, unique)
        var cached = store.peek(key)
        if (cached == null) {
            //The words now, translations when they come
            show(Shown(TranslationRules.stripped(lines), false))
            cached = store.get(key)
        }
        if (cached != null) {
            show(if (cached.skipped) Shown(TranslationRules.stripped(lines), false) else shown(lines, plan, cached.found))
            return
        }

        val found = HashMap<String, String>()
        //Texts the translator has answered for, with or without a usable translation
        val done = HashSet<String>()
        var attempt = 0
        while (true) {
            val pending = unique.filter { it !in done }
            var failed = false
            for (indices in TranslationRules.batches(pending, translator.maxBatchChars)) {
                val batch = indices.map { pending[it] }
                val r = try {
                    translator.translate(batch, plan.from, plan.to)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("${translator.name} translation failed: $e")
                    failed = true
                    //No connection: the next batch won't fare better
                    if (Http.isOffline(e)) break else continue
                }
                if (plan.detect && done.isEmpty() && TranslationRules.sameLanguage(r.detected, target)) {
                    //Already in the target language
                    store.put(key, TranslationEntry(skipped = true, found = emptyMap(), savedAt = now()))
                    show(Shown(TranslationRules.stripped(lines), false))
                    return
                }
                batch.forEachIndexed { i, s -> r.lines.getOrNull(i)?.let { found[s] = it } }
                if (r.complete) {
                    done += batch
                } else {
                    //Some lines went unanswered: never store this as finished, ask for those again later
                    log("${translator.name} translation incomplete")
                    done += batch.filter { it in found }
                    failed = true
                }
                show(shown(lines, plan, found))
            }
            if (!failed) {
                store.put(key, TranslationEntry(skipped = false, found = HashMap(found), savedAt = now()))
                return
            }
            if (attempt >= retryDelaysMs.size) return
            delay(retryDelaysMs[attempt++])
        }
    }

    private fun shown(lines: List<LyricLine>, plan: TranslationPlan.Machine, found: Map<String, String>): Shown {
        val out = TranslationRules.apply(lines, plan, found)
        return Shown(out, out.any { it.translation != null })
    }

    companion object {
        private const val TAG = "SpindleLyrics"

        /** The cache key: which engine, which languages, and exactly which lines. */
        fun keyOf(engine: String, from: String, to: String, texts: List<String>): String {
            val id = listOf("1", engine, from, to, texts.joinToString("\n")).joinToString("\u0001")
            val digest = MessageDigest.getInstance("SHA-1").digest(id.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
