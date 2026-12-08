package com.spindle.vinyl.lyrics

import android.app.Application
import android.util.Log
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 *  Looks up lyrics for whatever [PlayerHub] says is playing and publishes them to [LyricsHub].
 *
 *  **Privacy.** Only the playing song's title, artist and duration leave the device: they are sent
 *  to the lyrics sources switched on in settings — LRCLIB (lrclib.net), NetEase Cloud Music
 *  (music.163.com), QQ Music (y.qq.com), Kugou (lyrics.kugou.com) and lyrics.ovh (api.lyrics.ovh, asked
 *  only when no other source had synced lyrics). No account, device identifier, player app, listening history or position is
 *  sent; requests carry a generic User-Agent and no cookies. Results are cached on the device
 *  (cacheDir/lyrics), so a song already looked up is not sent again for weeks. When lyrics are
 *  translated by machine (Traditional Chinese with no NetEase translation to convert, or a song
 *  with no Chinese translation at all, see [LyricsTranslator]), the lyric lines alone are sent to
 *  Google Translate; those translations are cached too (cacheDir/lyrics-translations).
 *
 *  **States.** Lyrics off → Disabled. Nothing playing → Idle. A new song → Loading, then Found /
 *  NotFound / Failed. Failed means no source could answer (offline = no connection); when one
 *  answered "nothing" and another had a server error or timed out, it is NotFound, remembered only
 *  for hours. Rapid skipping is debounced (400 ms) and a lookup still running for the previous song
 *  is cancelled. Simplified or Traditional only changes what is published, never looks the lyrics
 *  up again: the lines found are shown at once and their translations filled in when they come.
 *
 *  **Asking again.** [LyricsHub.retry] looks the song up afresh, past anything cached. Over lyrics
 *  on screen it means "these are the wrong song": that record is left out of this song's lookups
 *  until the app restarts.
 *
 *  **Sources.** Asked in the user's order, skipping those switched off; see [LyricsResolver]. A
 *  remembered "not found" counts only if every source on now was asked for it. Remembered plain
 *  lyrics get the synced-capable sources not yet asked for them asked; remembered synced lyrics
 *  with no Chinese translation get the translating sources (NetEase, QQ Music, Kugou) not yet
 *  asked for a translated version, once Chinese translations are on (see [improve]). See [Matcher] for how a
 *  search result is judged to be the same song, and [LrcParser] for line conventions (empty-text
 *  lines are gaps; credit lines are removed; translations come from NetEase, QQ Music and Kugou).
 */
object LyricsLayer {
    private const val TAG = "SpindleLyrics"
    private const val DEBOUNCE_MS = 400L
    /** After a failure, look again on our own this many times, this far apart (then only on retry) */
    private val AUTO_RETRY_DELAYS_MS = longArrayOf(30_000, 120_000)

    private val retries = MutableStateFlow(0)

    /** The lookup's answer with translations, published with or without them as the setting says */
    private val results = MutableStateFlow<LyricsState>(LyricsState.Idle)

    /** Per cache key, the records ([ProviderHit.id]) the user said were the wrong song. Main thread only. */
    private val rejected = HashMap<String, MutableSet<String>>()

    /** What the lookup depends on: [sources] on, in order; [translate]: Chinese translations wanted */
    private data class Prefs(val enabled: Boolean, val sources: List<LyricsSourceId>, val translate: Boolean)

    fun start(app: Application, scope: CoroutineScope) {
        val cache = LyricsCache(File(app.cacheDir, "lyrics"))
        val resolver = LyricsResolver()
        LyricsHub.retry = { retries.update { it + 1 } }

        val settings = SettingsRepository.get(app).settings
        val prefs = settings.map { Prefs(it.lyricsEnabled, it.enabledLyricsSources, it.translateToChinese) }.distinctUntilChanged()
        val target = settings.map { it.translationTarget }.distinctUntilChanged()
        val translator = LyricsTranslator(GoogleTranslator(Http::post), TranslationCache(File(app.cacheDir, "lyrics-translations")))
        //Only a different song restarts the lookup, not position or play/pause updates
        val tracks = PlayerHub.state
            .map { it.nowPlaying?.track }
            .distinctUntilChanged { a, b -> a?.key == b?.key }

        scope.launch {
            var handledRetry = retries.value
            combine(tracks, prefs, retries) { t, p, r -> Triple(t, p, r) }.collectLatest { (track, p, retry) ->
                val forced = retry != handledRetry
                handledRetry = retry
                when {
                    !p.enabled -> results.value = LyricsState.Disabled
                    track == null -> results.value = LyricsState.Idle
                    else -> try {
                        lookUp(track, p, forced, cache, resolver)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        //A bug, not the network: say so rather than end this collector (and leave Loading up)
                        Log.e(TAG, "Lyrics lookup crashed", e)
                        results.value = LyricsState.Failed(track.key, offline = false)
                    }
                }
            }
        }
        scope.launch {
            combine(results, target) { r, t -> r to t }.collectLatest { (r, t) ->
                if (r !is LyricsState.Found) {
                    LyricsHub.publish(r)
                    return@collectLatest
                }
                try {
                    translator.fill(r.lyrics.lines, t) { shown ->
                        LyricsHub.publish(LyricsState.Found(r.lyrics.copy(lines = shown.lines, machineTranslated = shown.machine)))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    //A bug: show the lyrics without translations rather than end this collector
                    Log.e(TAG, "Lyrics translation crashed", e)
                    LyricsHub.publish(LyricsState.Found(r.lyrics.copy(lines = TranslationRules.stripped(r.lyrics.lines))))
                }
            }
        }
    }

    private suspend fun lookUp(initial: Track, p: Prefs, forced: Boolean, cache: LyricsCache, resolver: LyricsResolver) {
        val key = initial.key
        //A remembered answer is shown at once, without the debounce
        if (!forced) {
            val peekKey = cache.keyOf(initial)
            cache.peek(peekKey)?.let {
                if (publishCached(it, key, p)) {
                    improve(it, peekKey, initial, p, cache, resolver)
                    return
                }
            }
        }
        results.value = LyricsState.Loading(key)
        if (!forced) delay(DEBOUNCE_MS)
        //Same song, but the player may have filled in the duration meanwhile
        val track = PlayerHub.state.value.nowPlaying?.track?.takeIf { it.key == key } ?: initial
        val cacheKey = cache.keyOf(track)
        val cached = cache.get(cacheKey)
        if (!forced) {
            if (cached != null && publishCached(cached, key, p)) {
                improve(cached, cacheKey, track, p, cache, resolver)
                return
            }
        } else if (cached is CacheEntry.Found && cached.id.isNotEmpty()) {
            //Asked again over lyrics on screen: they were someone else's song
            rejected.getOrPut(cacheKey) { HashSet() } += cached.id
        }
        val exclude = rejected[cacheKey]?.toSet().orEmpty()

        var attempt = 0
        while (true) {
            //Parsing and matching are CPU work: never on the main thread
            when (val r = withContext(Dispatchers.Default) { resolver.resolve(track, p.sources, p.translate, exclude) }) {
                is Outcome.Found -> {
                    cache.put(cacheKey, CacheEntry.Found(r.lyrics, r.source, r.id, System.currentTimeMillis(), r.tried))
                    results.value = LyricsState.Found(toLyrics(r.lyrics, r.source, key))
                    return
                }
                is Outcome.NotFound -> {
                    cache.put(cacheKey, CacheEntry.NotFound(r.tried, r.partial, System.currentTimeMillis()))
                    results.value = LyricsState.NotFound(key)
                    return
                }
                is Outcome.Failed -> {
                    results.value = LyricsState.Failed(key, r.offline)
                    if (attempt >= AUTO_RETRY_DELAYS_MS.size) return
                    delay(AUTO_RETRY_DELAYS_MS[attempt++])
                }
            }
        }
    }

    /** True when [entry] answers the lookup (and was published). */
    private fun publishCached(entry: CacheEntry, key: String, p: Prefs): Boolean = when (entry) {
        is CacheEntry.Found -> {
            results.value = LyricsState.Found(toLyrics(entry.lyrics, entry.source, key))
            true
        }
        is CacheEntry.NotFound -> {
            //A source switched on since is asked
            val usable = entry.covers(p.sources)
            if (usable) results.value = LyricsState.NotFound(key)
            usable
        }
    }

    /**
     *  A remembered answer that sources switched on since (or never asked) might better:
     *  - plain lyrics, and a source that can have timing hasn't been asked: ask those (they come
     *    first: synced beats plain), and take synced lyrics if one has them;
     *  - synced lyrics with no Chinese translation, Chinese translations on, and a source that
     *    carries translations (NetEase, QQ Music, Kugou) hasn't been asked: see if it has a
     *    translated version of the same recording.
     *  Asked once per entry (the sources asked join its [CacheEntry.tried]); a failure to ask leaves
     *  it to the next time the song comes round.
     */
    private suspend fun improve(entry: CacheEntry, cacheKey: String, track: Track, p: Prefs, cache: LyricsCache, resolver: LyricsResolver) {
        if (entry !is CacheEntry.Found) return
        val ask = entry.worthAsking(p.sources, p.translate)
        if (ask.isEmpty()) return
        val tried = entry.asked()
        val exclude = rejected[cacheKey]?.toSet().orEmpty()
        //As for a lookup: skipping past the song asks nothing
        delay(DEBOUNCE_MS)
        if (!entry.lyrics.synced) {
            when (val r = withContext(Dispatchers.Default) { resolver.resolve(track, ask, p.translate, exclude) }) {
                is Outcome.Found -> if (r.lyrics.synced || r.lyrics.instrumental) {
                    cache.put(cacheKey, CacheEntry.Found(r.lyrics, r.source, r.id, System.currentTimeMillis(), tried + r.tried))
                    results.value = LyricsState.Found(toLyrics(r.lyrics, r.source, track.key))
                } else {
                    cache.put(cacheKey, entry.copy(tried = tried + r.tried))
                }
                is Outcome.NotFound -> if (!r.partial) cache.put(cacheKey, entry.copy(tried = tried + r.tried))
                is Outcome.Failed -> Unit
            }
            return
        }
        val t = withContext(Dispatchers.Default) { resolver.translatedVersion(track, exclude, ask) }
        if (t.answered.isEmpty()) return
        val hit = t.hit
        if (hit == null) {
            cache.put(cacheKey, entry.copy(tried = tried + t.answered))
            return
        }
        cache.put(cacheKey, CacheEntry.Found(hit.lyrics, hit.source, hit.id, System.currentTimeMillis(), tried + t.answered))
        results.value = LyricsState.Found(toLyrics(hit.lyrics, hit.source, track.key))
    }

    private fun toLyrics(l: ParsedLyrics, source: String, key: String): Lyrics = Lyrics(
        trackKey = key,
        synced = l.synced,
        lines = l.lines,
        source = source,
        instrumental = l.instrumental,
    )
}
