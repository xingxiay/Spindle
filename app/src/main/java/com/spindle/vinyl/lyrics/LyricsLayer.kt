package com.spindle.vinyl.lyrics

import android.app.Application
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.util.Log
import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.Lyrics
import com.spindle.vinyl.core.LyricsHub
import com.spindle.vinyl.core.LyricsState
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.core.Track
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 *  Looks up lyrics for whatever [PlayerHub] says is playing and publishes them to [LyricsHub].
 *
 *  **Privacy.** Only the playing song's title, artist and duration leave the device: they are sent
 *  to LRCLIB (lrclib.net) and, when "NetEase" is on in settings, to NetEase Cloud Music
 *  (music.163.com). No account, device identifier, player app, listening history or position is
 *  sent; requests carry a generic User-Agent and no cookies. Results are cached on the device
 *  (cacheDir/lyrics), so a song already looked up is not sent again for weeks. When lyrics are
 *  translated by machine (any language but Simplified Chinese with NetEase's own translation, see
 *  [LyricsTranslator]), the lyric lines alone are sent to Google Translate; those translations are
 *  cached too (cacheDir/lyrics-translations).
 *
 *  **States.** Lyrics off → Disabled. Nothing playing → Idle. A new song → Loading, then Found /
 *  NotFound / Failed. Failed means no source could answer (offline = no connection); when one
 *  answered "nothing" and another had a server error or timed out, it is NotFound, remembered only
 *  for hours. Rapid skipping is debounced (400 ms) and a lookup still running for the previous song
 *  is cancelled. The translation language only changes what is published, never looks the lyrics up
 *  again: the lines found are shown at once and their translations filled in when they come.
 *
 *  **Asking again.** [LyricsHub.retry] looks the song up afresh, past anything cached. Over lyrics
 *  on screen it means "these are the wrong song": that record is left out of this song's lookups
 *  until the app restarts.
 *
 *  **Sources.** LRCLIB first, then NetEase — except for songs with Chinese, Japanese or Korean in
 *  the title or artist, where NetEase goes first (it has better-curated, simplified-Chinese lyrics
 *  and translations for them). Synced lyrics beat plain ones from either source. When LRCLIB's
 *  synced lyrics have no Chinese translation (a bilingual LRC's romaji or English line isn't one),
 *  NetEase is asked as well, unless it already was for this lookup, and its version is taken if it
 *  is a sure match with translated lines. See [Matcher] for
 *  how a search result is judged to be the same song, and [LrcParser] for line conventions
 *  (empty-text lines are gaps; credit lines are removed; translations come from NetEase only).
 */
object LyricsLayer {
    private const val TAG = "SpindleLyrics"
    private const val DEBOUNCE_MS = 400L
    /** One source taking longer than this counts as a failure of that source */
    private const val PROVIDER_TIMEOUT_MS = 15_000L
    /** After a failure, look again on our own this many times, this far apart (then only on retry) */
    private val AUTO_RETRY_DELAYS_MS = longArrayOf(30_000, 120_000)

    private val retries = MutableStateFlow(0)

    /** The lookup's answer with translations, published with or without them as the setting says */
    private val results = MutableStateFlow<LyricsState>(LyricsState.Idle)

    /** Per cache key, the records ([ProviderHit.id]) the user said were the wrong song. Main thread only. */
    private val rejected = HashMap<String, MutableSet<String>>()

    private data class Prefs(val enabled: Boolean, val netease: Boolean)

    fun start(app: Application, scope: CoroutineScope) {
        val cache = LyricsCache(File(app.cacheDir, "lyrics"))
        val resolver = Resolver()
        LyricsHub.retry = { retries.update { it + 1 } }

        val settings = SettingsRepository.get(app).settings
        val prefs = settings.map { Prefs(it.lyricsEnabled, it.lyricsNetease) }.distinctUntilChanged()
        //The device language, for "follow system"; a per-app language change counts too
        val locale = MutableStateFlow<Locale>(app.resources.configuration.locales[0])
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                locale.value = newConfig.locales[0]
            }

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {}
        })
        val target = combine(settings.map { it.translationLanguage }.distinctUntilChanged(), locale) { value, l ->
            TranslationLanguages.resolve(value, l)
        }.distinctUntilChanged()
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

    private suspend fun lookUp(initial: Track, p: Prefs, forced: Boolean, cache: LyricsCache, resolver: Resolver) {
        val key = initial.key
        //A remembered answer is shown at once, without the debounce
        if (!forced) cache.peek(cache.keyOf(initial))?.let { if (publishCached(it, key, p)) return }
        results.value = LyricsState.Loading(key)
        if (!forced) delay(DEBOUNCE_MS)
        //Same song, but the player may have filled in the duration meanwhile
        val track = PlayerHub.state.value.nowPlaying?.track?.takeIf { it.key == key } ?: initial
        val cacheKey = cache.keyOf(track)
        val cached = cache.get(cacheKey)
        if (!forced) {
            if (cached != null && publishCached(cached, key, p)) return
        } else if (cached is CacheEntry.Found && cached.id.isNotEmpty()) {
            //Asked again over lyrics on screen: they were someone else's song
            rejected.getOrPut(cacheKey) { HashSet() } += cached.id
        }
        val exclude = rejected[cacheKey]?.toSet().orEmpty()

        var attempt = 0
        while (true) {
            //Parsing and matching are CPU work: never on the main thread
            when (val r = withContext(Dispatchers.Default) { resolver.resolve(track, p.netease, exclude) }) {
                is Outcome.Found -> {
                    cache.put(cacheKey, CacheEntry.Found(r.lyrics, r.source, r.id, System.currentTimeMillis()))
                    results.value = LyricsState.Found(toLyrics(r.lyrics, r.source, key))
                    return
                }
                is Outcome.NotFound -> {
                    cache.put(cacheKey, CacheEntry.NotFound(r.neteaseTried, r.partial, System.currentTimeMillis()))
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
            //A NetEase that has been switched on since is asked
            val usable = entry.neteaseTried || !p.netease
            if (usable) results.value = LyricsState.NotFound(key)
            usable
        }
    }

    private fun toLyrics(l: ParsedLyrics, source: String, key: String): Lyrics = Lyrics(
        trackKey = key,
        synced = l.synced,
        lines = l.lines,
        source = source,
        instrumental = l.instrumental,
    )

    internal sealed interface Outcome {
        data class Found(val lyrics: ParsedLyrics, val source: String, val id: String) : Outcome
        /** [partial]: a source failed (not for lack of a connection) while another found nothing */
        data class NotFound(val neteaseTried: Boolean, val partial: Boolean) : Outcome
        data class Failed(val offline: Boolean) : Outcome
    }

    /** Asks the providers in turn and keeps the best answer. */
    private class Resolver {
        private val lrclib = LrclibProvider()
        private val netease = NeteaseProvider()

        suspend fun resolve(track: Track, useNetease: Boolean, exclude: Set<String>): Outcome {
            val query = TitleCleaner.query(track.title, track.artist)
            val cjk = TextMatch.hasCjk(track.title) || TextMatch.hasCjk(track.artist)
            val providers = when {
                !useNetease -> listOf(lrclib)
                cjk -> listOf(netease, lrclib)
                else -> listOf(lrclib, netease)
            }
            var fallback: ProviderHit? = null
            //Some source answered, if only with "nothing"
            var answered = false
            //One per source that failed: whether it was for lack of a connection
            val errors = ArrayList<Boolean>()
            //NetEase has had its say on this song (CJK songs ask it first): don't ask it again for a translation
            var neteaseAsked = false
            for (provider in providers) {
                if (provider === netease) neteaseAsked = true
                val hit = try {
                    withTimeout(PROVIDER_TIMEOUT_MS) { provider.find(query, track.title, track.durationMs, exclude) }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "${provider.name} lookup timed out")
                    errors += false
                    continue
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "${provider.name} lookup failed: $e")
                    val offline = Http.isOffline(e)
                    errors += offline
                    //No connection: the next provider won't fare better
                    if (offline) break
                    continue
                }
                answered = true
                if (hit == null) continue
                val adjusted = if (hit.match.timingUnreliable && hit.lyrics.synced) hit.copy(lyrics = unsync(hit.lyrics)) else hit
                //Synced (or a clear "instrumental") is as good as it gets; plain text: see if the next source has timing
                if (adjusted.lyrics.synced || adjusted.lyrics.instrumental) {
                    val translated = if (provider !== netease && !neteaseAsked && useNetease && adjusted.lyrics.synced && !adjusted.lyrics.translated()) {
                        translatedVersion(query, track, exclude)
                    } else null
                    val pick = translated ?: adjusted
                    return Outcome.Found(pick.lyrics, pick.source, pick.id)
                }
                if (fallback == null) fallback = adjusted
            }
            fallback?.let { return Outcome.Found(it.lyrics, it.source, it.id) }
            return when {
                errors.isEmpty() -> Outcome.NotFound(neteaseTried = useNetease, partial = false)
                answered && errors.none { it } -> Outcome.NotFound(neteaseTried = useNetease, partial = true)
                else -> Outcome.Failed(offline = errors.all { it })
            }
        }

        /**
         *  Synced lyrics with translations from NetEase for a song LRCLIB already answered (LRCLIB has
         *  none), when NetEase is just as sure it's the same recording; null otherwise. Any problem
         *  asking means keeping LRCLIB's answer, so errors here never fail the lookup.
         */
        private suspend fun translatedVersion(query: TitleCleaner.Query, track: Track, exclude: Set<String>): ProviderHit? {
            val hit = try {
                withTimeout(PROVIDER_TIMEOUT_MS) { netease.find(query, track.title, track.durationMs, exclude) }
            } catch (e: TimeoutCancellationException) {
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "NetEase translation lookup failed: $e")
                null
            } ?: return null
            return hit.takeIf { it.match.strong && it.lyrics.synced && it.lyrics.translated() }
        }

        /**
         *  A Chinese translation under at least a third of the sung lines: worth preferring for it. A
         *  bilingual LRC's romaji or English line doesn't count, so NetEase is still asked for its own.
         */
        private fun ParsedLyrics.translated(): Boolean {
            val sung = lines.count { it.text.isNotBlank() }
            return sung > 0 && lines.count { l -> l.translation?.let(TranslationRules::isChinese) == true } * 3 >= sung
        }

        /** The match's length differs too much for its timing to fit this recording: keep the words only. */
        private fun unsync(l: ParsedLyrics): ParsedLyrics {
            val lines = ArrayList<LyricLine>(l.lines.size)
            for (line in l.lines) {
                if (line.text.isEmpty() && (lines.isEmpty() || lines.last().text.isEmpty())) continue
                lines += line.copy(timeMs = -1)
            }
            while (lines.isNotEmpty() && lines.last().text.isEmpty()) lines.removeAt(lines.lastIndex)
            return l.copy(synced = false, lines = lines)
        }
    }
}
