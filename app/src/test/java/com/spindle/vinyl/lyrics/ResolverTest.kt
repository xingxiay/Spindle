package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.LyricsSourceId
import com.spindle.vinyl.core.LyricsSourceId.LyricsOvh
import com.spindle.vinyl.core.LyricsSourceId.Kugou
import com.spindle.vinyl.core.LyricsSourceId.Lrclib
import com.spindle.vinyl.core.LyricsSourceId.Netease
import com.spindle.vinyl.core.LyricsSourceId.QQMusic
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The lookup asks the sources in the user's order, skipping those switched off. */
class ResolverTest {
    private val track = Track("A song", "An artist", "", 200_000, "key")
    private val calls = ArrayList<LyricsSourceId>()

    private inner class Fake(override val id: LyricsSourceId, var hit: ProviderHit? = null, var error: Exception? = null) : LyricsProvider {
        override val name = id.key

        override suspend fun find(query: TitleCleaner.Query, rawTitle: String, durationMs: Long, exclude: Set<String>): ProviderHit? {
            calls += id
            error?.let { throw it }
            return hit
        }
    }

    private val lrclib = Fake(Lrclib)
    private val netease = Fake(Netease)
    private val qq = Fake(QQMusic)
    private val kugou = Fake(Kugou)
    private val ovh = Fake(LyricsOvh)
    private val resolver = LyricsResolver(listOf(lrclib, netease, qq, kugou, ovh).associateBy { it.id }, log = {})
    private val all = listOf(Lrclib, Netease, QQMusic, Kugou, LyricsOvh)

    private fun hit(source: LyricsSourceId, synced: Boolean = true, chinese: Boolean = false): ProviderHit {
        val lines = listOf("line one", "line two", "line three").mapIndexed { i, t ->
            LyricLine(if (synced) i * 1000L else -1, t, if (chinese) listOf("第一行", "第二行", "第三行")[i] else null)
        }
        val match = Scored(Candidate("A song", emptyList(), listOf("An artist"), 200_000, Unit), 1.0, 1.0, 0L)
        return ProviderHit(ParsedLyrics(synced, lines), source.key, "${source.key}:1", match)
    }

    private fun resolve(sources: List<LyricsSourceId>, translate: Boolean = true) = runBlocking { resolver.resolve(track, sources, translate, emptySet()) }

    @Test
    fun theUsersOrderDecides() {
        lrclib.hit = hit(Lrclib)
        netease.hit = hit(Netease, chinese = true)
        val r = resolve(listOf(Netease, Lrclib)) as Outcome.Found
        assertEquals(Netease.key, r.source)
        assertEquals(listOf(Netease), calls)
    }

    @Test
    fun aSongInChineseNoLongerJumpsTheQueue() {
        val cjk = track.copy(title = "第一行", artist = "第二行")
        lrclib.hit = hit(Lrclib, chinese = true)
        netease.hit = hit(Netease, chinese = true)
        val r = runBlocking { resolver.resolve(cjk, listOf(Lrclib, Netease), true, emptySet()) } as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib), calls)
    }

    @Test
    fun aSourceSwitchedOffIsNeverAsked() {
        lrclib.hit = hit(Lrclib)
        netease.hit = hit(Netease, chinese = true)
        val r = resolve(listOf(Lrclib)) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib), calls)
        assertEquals(setOf(Lrclib), r.tried)
    }

    @Test
    fun neteaseIsAskedForATranslatedVersion() {
        lrclib.hit = hit(Lrclib)
        netease.hit = hit(Netease, chinese = true)
        val r = resolve(listOf(Lrclib, Netease)) as Outcome.Found
        assertEquals(Netease.key, r.source)
        assertEquals(setOf(Lrclib, Netease), r.tried)
    }

    @Test
    fun noTranslatedVersionWithTranslationsOff() {
        lrclib.hit = hit(Lrclib)
        netease.hit = hit(Netease, chinese = true)
        val r = resolve(listOf(Lrclib, Netease), translate = false) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib), calls)
        //NetEase can still offer its version once translations are on
        assertEquals(setOf(Lrclib), r.tried)
    }

    @Test
    fun syncedBeatsPlainAndNeteaseIsAskedOnce() {
        netease.hit = hit(Netease, synced = false, chinese = true)
        lrclib.hit = hit(Lrclib)
        val r = resolve(listOf(Netease, Lrclib)) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertTrue(r.lyrics.synced)
        assertEquals(listOf(Netease, Lrclib), calls)
    }

    @Test
    fun plainIsKeptWhenNothingHasTiming() {
        lrclib.hit = hit(Lrclib, synced = false)
        val r = resolve(listOf(Lrclib, Netease)) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib, Netease), calls)
    }

    @Test
    fun notFoundRemembersWhichSourcesWereAsked() {
        assertEquals(Outcome.NotFound(setOf(Lrclib, Netease), partial = false), resolve(listOf(Netease, Lrclib)))
        assertEquals(Outcome.NotFound(setOf(Lrclib), partial = false), resolve(listOf(Lrclib)))
        netease.error = IOException("server error")
        assertEquals(Outcome.NotFound(setOf(Lrclib, Netease), partial = true), resolve(listOf(Lrclib, Netease)))
        lrclib.error = IOException("server error")
        assertEquals(Outcome.Failed(offline = false), resolve(listOf(Lrclib, Netease)))
    }

    @Test
    fun aFailedTranslationLookupKeepsTheAnswer() {
        lrclib.hit = hit(Lrclib)
        netease.error = IOException("server error")
        val r = resolve(listOf(Lrclib, Netease)) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        //Not answered: it may be asked again later
        assertEquals(setOf(Lrclib), r.tried)
    }

    // ---- QQ Music, Kugou, lyrics.ovh ----

    @Test
    fun lyricsOvhIsNeverAskedWhenAnotherSourceHasTiming() {
        lrclib.hit = hit(Lrclib)
        ovh.hit = hit(LyricsOvh, synced = false)
        //Even at the top of the list
        val r = resolve(listOf(LyricsOvh, Lrclib, Netease), translate = false) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib), calls)
        //Not asked, so not in tried: it can still be asked if these lyrics ever need it
        assertEquals(setOf(Lrclib), r.tried)
    }

    @Test
    fun lyricsOvhIsTheLastResort() {
        ovh.hit = hit(LyricsOvh, synced = false)
        val r = resolve(all, translate = false) as Outcome.Found
        assertEquals(LyricsOvh.key, r.source)
        assertFalse(r.lyrics.synced)
        assertEquals(all, calls)
    }

    @Test
    fun plainAnswersAreWeighedInTheUsersOrder() {
        //A plain answer ranked above lyrics.ovh: it couldn't change the result, so it isn't asked
        lrclib.hit = hit(Lrclib, synced = false)
        ovh.hit = hit(LyricsOvh, synced = false)
        val r = resolve(listOf(Lrclib, Netease, LyricsOvh), translate = false) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        assertEquals(listOf(Lrclib, Netease), calls)
        //lyrics.ovh ranked above it: asked (after the others), and it wins the tie
        calls.clear()
        val g = resolve(listOf(LyricsOvh, Lrclib, Netease), translate = false) as Outcome.Found
        assertEquals(LyricsOvh.key, g.source)
        assertEquals(listOf(Lrclib, Netease, LyricsOvh), calls)
        //Synced still beats it from below
        calls.clear()
        kugou.hit = hit(Kugou)
        val k = resolve(listOf(LyricsOvh, Lrclib, Kugou), translate = false) as Outcome.Found
        assertEquals(Kugou.key, k.source)
        assertEquals(listOf(Lrclib, Kugou), calls)
    }

    @Test
    fun aTranslatedVersionFromQqOrKugou() {
        lrclib.hit = hit(Lrclib)
        qq.hit = hit(QQMusic)
        kugou.hit = hit(Kugou, chinese = true)
        val r = resolve(all) as Outcome.Found
        assertEquals(Kugou.key, r.source)
        assertEquals(setOf(Lrclib, Netease, QQMusic, Kugou), r.tried)
        //lyrics.ovh is no help here
        assertFalse(LyricsOvh in calls)
    }

    @Test
    fun theTranslatedVersionFollowsTheUsersOrder() {
        lrclib.hit = hit(Lrclib)
        netease.hit = hit(Netease, chinese = true)
        kugou.hit = hit(Kugou, chinese = true)
        assertEquals(Kugou.key, (resolve(listOf(Lrclib, Kugou, Netease)) as Outcome.Found).source)
        assertEquals(Netease.key, (resolve(listOf(Lrclib, Netease, Kugou)) as Outcome.Found).source)
        //Switched off: never asked
        calls.clear()
        assertEquals(Lrclib.key, (resolve(listOf(Lrclib, QQMusic)) as Outcome.Found).source)
        assertEquals(listOf(Lrclib, QQMusic), calls)
    }

    @Test
    fun aTranslatedVersionMustBeASureMatch() {
        lrclib.hit = hit(Lrclib)
        val unsure = hit(QQMusic, chinese = true)
        qq.hit = unsure.copy(match = Scored(unsure.match.candidate, 0.8, 1.0, null))
        val r = resolve(listOf(Lrclib, QQMusic)) as Outcome.Found
        assertEquals(Lrclib.key, r.source)
        //It answered, so it isn't asked again for this song
        assertEquals(setOf(Lrclib, QQMusic), r.tried)
    }

    @Test
    fun notFoundCoversEverySourceAsked() {
        val r = resolve(all) as Outcome.NotFound
        assertEquals(all.toSet(), r.tried)
        assertEquals(all, calls)
    }

    @Test
    fun lyricsOvhFailingIsNotANotFound() {
        //Nothing anywhere else, and lyrics.ovh timed out or answered 5xx: not remembered for days as "not found"
        ovh.error = IOException("lyrics.ovh: timed out")
        assertEquals(Outcome.NotFound(all.toSet(), partial = true), resolve(all, translate = false))
        assertEquals(all, calls)
    }

    @Test
    fun offlineStopsBeforeLyricsOvh() {
        lrclib.error = java.net.UnknownHostException("lrclib.net")
        assertEquals(Outcome.Failed(offline = true), resolve(all))
        assertEquals(listOf(Lrclib), calls)
    }

    // ---- Remembered answers and the sources added since ----

    private fun found(source: LyricsSourceId, synced: Boolean, chinese: Boolean, tried: Set<LyricsSourceId>) =
        hit(source, synced, chinese).let { CacheEntry.Found(it.lyrics, LyricsSourceNames.getValue(source), it.id, 0, tried) }

    private val LyricsSourceNames = mapOf(
        Lrclib to LrclibProvider.NAME, Netease to NeteaseProvider.NAME, QQMusic to QQMusicProvider.NAME,
        Kugou to KugouProvider.NAME, LyricsOvh to LyricsOvhProvider.NAME,
    )

    @Test
    fun aNotFoundFromBeforeANewSourceDoesNotStick() {
        val old = CacheEntry.NotFound(setOf(Lrclib, Netease), partial = false, savedAt = 0)
        assertTrue(old.covers(listOf(Netease, Lrclib)))
        assertFalse(old.covers(listOf(Lrclib, Netease, Kugou)))
        assertFalse(old.covers(all))
        assertTrue(CacheEntry.NotFound(all.toSet(), partial = false, savedAt = 0).covers(listOf(Kugou, LyricsOvh)))
    }

    @Test
    fun rememberedLyricsAskOnlyTheSourcesThatCouldBetterThem() {
        //Plain, from before QQ Music and Kugou: they may have timing (lyrics.ovh can't)
        assertEquals(listOf(QQMusic, Kugou), found(Lrclib, synced = false, chinese = false, tried = setOf(Lrclib, Netease)).worthAsking(all, true))
        //Synced with no Chinese translation: the translating sources not yet asked, only with translations on
        assertEquals(listOf(QQMusic, Kugou), found(Lrclib, synced = true, chinese = false, tried = setOf(Lrclib, Netease)).worthAsking(all, true))
        assertEquals(emptyList<LyricsSourceId>(), found(Lrclib, synced = true, chinese = false, tried = setOf(Lrclib, Netease)).worthAsking(all, false))
        //The source an answer came from counts as asked, even when its tried set is from before it was kept
        assertEquals(listOf(Netease, QQMusic), found(Kugou, synced = true, chinese = false, tried = emptySet()).worthAsking(all, true))
        //Nothing to better
        assertEquals(emptyList<LyricsSourceId>(), found(Kugou, synced = true, chinese = true, tried = setOf(Kugou)).worthAsking(all, true))
        assertEquals(emptyList<LyricsSourceId>(), found(LyricsOvh, synced = false, chinese = false, tried = all.toSet()).worthAsking(all, true))
    }
}
