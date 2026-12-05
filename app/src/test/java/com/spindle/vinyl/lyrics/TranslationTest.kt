package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale

/** Invented lines only. */
class TranslationTest {

    // ---- Response parsing ----

    @Test
    fun parsesSegmentsAndDetectedLanguage() {
        val body = """[[["晨光柔和\n","the morning light is soft\n",null,null,3,null,null,[[]],[[["abc","x.md"],true]]],""" +
            """["我们沿河而行","we walk along the river",null,null,3]],null,"en",null,null,null,1,[],[["en"],null,[1],["en"]]]"""
        val r = GoogleTranslateApi.parse(body)
        assertEquals("en", r.detected)
        assertEquals(listOf("晨光柔和\n" to "the morning light is soft\n", "我们沿河而行" to "we walk along the river"), r.segments)
        assertEquals(listOf("晨光柔和", "我们沿河而行"), GoogleTranslateApi.align(2, r.segments))
    }

    @Test
    fun parsesEscapesAndSkipsTransliterationSegments() {
        val body = """[[["café \"bleu\"\\n","blue \/ cafe",null,null,1],[null,null,"kafe"]],null,"en"]"""
        val r = GoogleTranslateApi.parse(body)
        assertEquals(listOf("café \"bleu\"\\n" to "blue / cafe"), r.segments)
    }

    @Test
    fun emptyOrMissingSegmentsParse() {
        assertEquals(emptyList<Pair<String, String>>(), GoogleTranslateApi.parse("""[null,null,"fr"]""").segments)
        assertNull(GoogleTranslateApi.parse("""[[],null,""]""").detected)
    }

    @Test(expected = IOException::class)
    fun garbageIsAnIoError() {
        GoogleTranslateApi.parse("<html>rate limited</html>")
    }

    @Test(expected = IOException::class)
    fun wrongShapeIsAnIoError() {
        GoogleTranslateApi.parse("""{"error":1}""")
    }

    @Test
    fun miniJsonHandlesNestingNumbersAndLiterals() {
        assertEquals(listOf(1.0, -2.5, true, false, null, mapOf("a" to listOf("b"))), MiniJson.parse(""" [1, -2.5e0, true, false, null, {"a": ["b"]}] """))
    }

    // ---- Line mapping ----

    @Test
    fun alignsLinesSplitAcrossSegments() {
        //One line in two segments (two sentences), the next on its own
        val segs = listOf("Hola. " to "Hello. ", "Adiós.\n" to "Bye.\n", "Gato" to "Cat")
        assertEquals(listOf("Hola. Adiós.", "Gato"), GoogleTranslateApi.align(2, segs))
    }

    @Test
    fun segmentWithMismatchedBreaksLeavesItsLinesEmpty() {
        val segs = listOf("uno\n" to "one\n", "dos tres\n" to "two\nthree\n", "cuatro" to "four")
        assertEquals(listOf("uno", null, null, "cuatro"), GoogleTranslateApi.align(4, segs))
    }

    @Test
    fun wrongLineCountGivesNothing() {
        val segs = listOf("uno\n" to "one\n", "dos" to "two")
        assertEquals(listOf(null, null, null), GoogleTranslateApi.align(3, segs))
    }

    @Test
    fun translatorSplitsBatchesThatDontMapBack() = runBlocking {
        var calls = 0
        val translator = GoogleTranslator { _, form, _ ->
            calls++
            val text = java.net.URLDecoder.decode(form.removePrefix("q="), "UTF-8")
            val lines = text.split('\n')
            //Pretend the service merges lines when asked for more than one
            if (lines.size > 1) """[[["${lines.joinToString(" ") { it.uppercase() }}","${lines.joinToString("\\n")}"]],null,"en"]"""
            else """[[["${text.uppercase()}","$text"]],null,"en"]"""
        }
        val r = translator.translate(listOf("red kite", "blue lake", "green hill"), "auto", "fr")
        assertEquals(listOf("RED KITE", "BLUE LAKE", "GREEN HILL"), r.lines)
        assertEquals("en", r.detected)
        assertTrue(calls in 4..GoogleTranslator.MAX_REQUESTS)
    }

    @Test
    fun batchesStayUnderTheLimit() {
        val texts = listOf("aaaa", "bbbb", "cccc", "dddddddddddd", "e")
        //"aaaa\nbbbb" = 9; adding "\ncccc" would make 14
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3), listOf(4)), TranslationRules.batches(texts, 10))
        assertEquals(listOf(listOf(0, 1, 2, 3, 4)), TranslationRules.batches(texts, 1000))
    }

    // ---- Skip rules ----

    @Test
    fun linesWithoutLettersAreNotSent() {
        val lines = listOf(
            LyricLine(0, "the morning light is soft"),
            LyricLine(1000, ""),
            LyricLine(2000, "♪ ♪"),
            LyricLine(3000, "..."),
            LyricLine(4000, "  we walk along the river  "),
            LyricLine(5000, "the morning light is soft"),
        )
        val plan = TranslationRules.plan(lines, "ja") as TranslationPlan.Machine
        assertEquals(listOf("the morning light is soft", null, null, null, "we walk along the river", "the morning light is soft"), plan.sources)
        assertEquals(listOf("the morning light is soft", "we walk along the river"), plan.unique)
        assertEquals("auto", plan.from)
        assertEquals("ja", plan.to)
        assertTrue(plan.detect)
    }

    @Test
    fun translationIdenticalToItsLineIsDropped() {
        val lines = listOf(LyricLine(0, "OK, okay!"), LyricLine(1, "la la la"), LyricLine(2, "the river is wide"))
        val plan = TranslationRules.plan(lines, "es") as TranslationPlan.Machine
        val out = TranslationRules.apply(lines, plan, mapOf("OK, okay!" to "ok okay", "la la la" to "  ", "the river is wide" to "el río es ancho"))
        assertEquals(listOf(null, null, "el río es ancho"), out.map { it.translation })
        //Script variants of the same Chinese count as the same
        assertTrue(TranslationRules.sameText("河边的风", "河邊的風"))
    }

    @Test
    fun songsAlreadyInTheTargetScriptAreSkipped() {
        val ja = listOf("あさのひかり", "川に沿って歩く", "静寂", "small english line")
        assertTrue(TranslationRules.alreadyIn(ja, "ja"))
        assertFalse(TranslationRules.alreadyIn(ja, "zh-Hans"))
        val zh = listOf("清晨的光很柔和", "我们沿着河走", "hey")
        assertTrue(TranslationRules.alreadyIn(zh, "zh-Hans"))
        assertTrue(TranslationRules.alreadyIn(zh, "zh-Hant"))
        assertFalse(TranslationRules.alreadyIn(zh, "ja"))
        assertTrue(TranslationRules.alreadyIn(listOf("아침 햇살", "강을 따라 걸어요"), "ko"))
        assertTrue(TranslationRules.alreadyIn(listOf("แสงตอนเช้า", "เดินริมแม่น้ำ"), "th"))
        //Latin-script languages are left to the translator's detection
        assertFalse(TranslationRules.alreadyIn(listOf("the morning light"), "en"))
        assertEquals(TranslationPlan.None, TranslationRules.plan(zh.map { LyricLine(-1, it) }, "zh-Hans"))
    }

    @Test
    fun detectedLanguageMatchesTarget() {
        assertTrue(TranslationRules.sameLanguage("en", "en"))
        assertTrue(TranslationRules.sameLanguage("zh-CN", "zh-Hant"))
        assertTrue(TranslationRules.sameLanguage("zh-TW", "zh-Hans"))
        assertTrue(TranslationRules.sameLanguage("iw", "he"))
        assertFalse(TranslationRules.sameLanguage("en", "fr"))
        assertFalse(TranslationRules.sameLanguage(null, "fr"))
    }

    // ---- Target selection ----

    @Test
    fun humanTranslationIsKeptForSimplifiedAndConvertedForTraditional() {
        val lines = listOf(LyricLine(0, "the morning light is soft", "晨光柔和"), LyricLine(1, "♪", null), LyricLine(2, "we walk on", null))
        assertEquals(TranslationPlan.Human, TranslationRules.plan(lines, "zh-Hans"))
        val tw = TranslationRules.plan(lines, "zh-Hant") as TranslationPlan.Machine
        assertEquals(listOf("晨光柔和", null, null), tw.sources)
        assertEquals("zh-CN", tw.from)
        assertEquals("zh-TW", tw.to)
        assertFalse(tw.detect)
        //Without a human one: the original, machine translated
        val plain = lines.map { it.copy(translation = null) }
        val zh = TranslationRules.plan(plain, "zh-Hans") as TranslationPlan.Machine
        assertEquals("zh-CN", zh.to)
        assertEquals(listOf("the morning light is soft", null, "we walk on"), zh.sources)
        //Other languages translate the original even when a Chinese one exists
        assertEquals(listOf("the morning light is soft", null, "we walk on"), (TranslationRules.plan(lines, "de") as TranslationPlan.Machine).sources)
        assertEquals(TranslationPlan.None, TranslationRules.plan(lines, null))
    }

    @Test
    fun settingResolvesToALanguage() {
        assertNull(TranslationLanguages.resolve(TranslationLanguages.OFF, Locale.US))
        assertEquals("ko", TranslationLanguages.resolve("ko", Locale.US))
        assertEquals("en", TranslationLanguages.resolve(TranslationLanguages.SYSTEM, Locale.US))
        assertEquals("zh-Hant", TranslationLanguages.resolve(TranslationLanguages.SYSTEM, Locale.TAIWAN))
        assertEquals("zh-Hant", TranslationLanguages.resolve(TranslationLanguages.SYSTEM, Locale.forLanguageTag("zh-Hant-MY")))
        assertEquals("zh-Hans", TranslationLanguages.resolve(TranslationLanguages.SYSTEM, Locale.forLanguageTag("zh-SG")))
        assertEquals("id", TranslationLanguages.fromLocale(Locale.forLanguageTag("id-ID")))
        assertEquals("pt", TranslationLanguages.resolve(TranslationLanguages.SYSTEM, Locale.forLanguageTag("pt-BR")))
        assertEquals("zh-CN", TranslationLanguages.googleCode("zh-Hans"))
        assertEquals("zh-TW", TranslationLanguages.googleCode("zh-Hant"))
        assertEquals("ms", TranslationLanguages.googleCode("ms"))
        assertEquals("Deutsch", TranslationLanguages.nativeName("de"))
    }

    // ---- The whole fill ----

    private class MemoryStore : TranslationStore {
        val map = HashMap<String, TranslationEntry>()
        override fun peek(key: String) = map[key]
        override suspend fun get(key: String) = map[key]
        override suspend fun put(key: String, entry: TranslationEntry) {
            map[key] = entry
        }
    }

    private class FakeTranslator(var detected: String = "en", var fail: Boolean = false) : Translator {
        var calls = 0
        override val name = "fake"
        override val maxBatchChars = 1000
        override suspend fun translate(texts: List<String>, from: String, to: String): Translated {
            calls++
            if (fail) throw IOException("HTTP 429")
            return Translated(texts.map { "[$to] $it" }, detected)
        }
    }

    private val song = listOf(LyricLine(0, "the morning light is soft"), LyricLine(1000, ""), LyricLine(2000, "we walk along the river"))

    @Test
    fun fillShowsWordsFirstThenTranslationsAndCaches() = runBlocking {
        val store = MemoryStore()
        val t = FakeTranslator()
        val lt = LyricsTranslator(t, store, retryDelaysMs = LongArray(0), log = {})
        val shown = ArrayList<LyricsTranslator.Shown>()
        lt.fill(song, "fr") { shown += it }
        assertEquals(listOf(null, null, null), shown.first().lines.map { it.translation })
        assertFalse(shown.first().machine)
        assertEquals(listOf("[fr] the morning light is soft", null, "[fr] we walk along the river"), shown.last().lines.map { it.translation })
        assertTrue(shown.last().machine)
        assertEquals(1, store.map.size)

        //Again: straight from the cache, no request, no flash of untranslated lines
        shown.clear()
        lt.fill(song, "fr") { shown += it }
        assertEquals(1, t.calls)
        assertEquals(1, shown.size)
        assertTrue(shown.single().machine)
    }

    @Test
    fun songInTheTargetLanguageIsSkippedAndRemembered() = runBlocking {
        val store = MemoryStore()
        val t = FakeTranslator(detected = "en")
        val lt = LyricsTranslator(t, store, retryDelaysMs = LongArray(0), log = {})
        val shown = ArrayList<LyricsTranslator.Shown>()
        lt.fill(song, "en") { shown += it }
        assertTrue(shown.last().lines.all { it.translation == null })
        assertTrue(store.map.values.single().skipped)
        lt.fill(song, "en") { shown += it }
        assertEquals(1, t.calls)
    }

    @Test
    fun failuresAreRetriedAndNotCached() = runBlocking {
        val store = MemoryStore()
        val t = FakeTranslator(fail = true)
        val lt = LyricsTranslator(t, store, retryDelaysMs = longArrayOf(1, 1), log = {})
        val shown = ArrayList<LyricsTranslator.Shown>()
        lt.fill(song, "fr") { shown += it }
        assertEquals(3, t.calls)
        assertTrue(store.map.isEmpty())
        assertTrue(shown.all { s -> s.lines.all { it.translation == null } })
    }
}
