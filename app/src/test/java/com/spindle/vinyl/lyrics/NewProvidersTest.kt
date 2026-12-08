package com.spindle.vinyl.lyrics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.zip.DeflaterOutputStream

/** Kugou (KRC), QQ Music and lyrics.ovh: decoding, parsing and matching, against canned answers. Placeholder lyrics only. */
class NewProvidersTest {
    private fun q(title: String, artist: String) = TitleCleaner.query(title, artist)
    private fun texts(l: ParsedLyrics) = l.lines.map { it.text }
    private fun translations(l: ParsedLyrics) = l.lines.map { it.translation }

    // ---- Kugou ----

    private val krcKey = intArrayOf(0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, 0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69)

    /** Built by hand, not with [Krc.encode]: deflate, XOR with the key, "krc1" in front, base64 */
    private fun encrypt(text: String): String {
        val z = ByteArrayOutputStream()
        DeflaterOutputStream(z).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val deflated = z.toByteArray()
        val xored = ByteArray(deflated.size) { (deflated[it].toInt() xor krcKey[it % 16]).toByte() }
        return Base64.getEncoder().encodeToString("krc1".toByteArray(Charsets.US_ASCII) + xored)
    }

    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    private val language = b64(
        """{"content":[{"language":0,"type":0,"lyricContent":[["ro ","one"],["ro ","two"],["ro"]]},""" +
            """{"language":0,"type":1,"lyricContent":[["第一","行"],["第二行"],[""]]}],"version":1}"""
    )

    private val krcText = """
        [id:00000000]
        [ar:Some Artist]
        [ti:Line Song]
        [by:]
        [hash:0]
        [al:]
        [sign:]
        [qq:]
        [total:200000]
        [offset:0]
        [language:$language]
        [1000,2000]<0,500,0>line <500,1500,0>one
        [3000,1500]<0,700,0>line <700,800,0>two
        [5000,1000]<0,1000,0>line three
    """.trimIndent()

    @Test
    fun krcDecodesAndKeepsItsTranslation() {
        val text = Krc.decode(encrypt(krcText))
        assertEquals(krcText, text)
        val l = Krc.parse(text!!)
        assertTrue(l.synced)
        assertEquals(listOf(1000L, 3000L, 5000L), l.lines.map { it.timeMs })
        assertEquals(listOf("line one", "line two", "line three"), texts(l))
        //Type 1 is the translation (type 0, romaji, is not); an empty row means none for that line
        assertEquals(listOf("第一行", "第二行", null), translations(l))
        //And back again
        assertEquals(krcText, Krc.decode(Krc.encode(krcText)))
    }

    @Test
    fun krcTranslationThatDoesNotLineUpIsDropped() {
        val short = b64("""{"content":[{"type":1,"lyricContent":[["第一行"]]}]}""")
        val l = Krc.parse(krcText.replace(language, short))
        assertEquals(listOf("line one", "line two", "line three"), texts(l))
        assertEquals(listOf(null, null, null), translations(l))
    }

    @Test
    fun notAKrc() {
        assertNull(Krc.decode("not base64 at all!"))
        assertNull(Krc.decode(b64("[00:01.00]line one")))
        //Right header, wrong key
        assertNull(Krc.decode(Base64.getEncoder().encodeToString("krc1".toByteArray() + ByteArray(32) { it.toByte() })))
    }

    private val kugouSearch = """
        {"status":200,"info":"OK","candidates":[
          {"id":"1","accesskey":"A1","song":"Other Song","singer":"Some Artist","duration":200000},
          {"id":"2","accesskey":"A2","song":"Line Song","singer":"Some Artist","duration":120000},
          {"id":"3","accesskey":"A3","song":"Line Song","singer":"Someone Else、Some Artist","duration":201000},
          {"id":"","accesskey":"A4","song":"Line Song","singer":"Some Artist","duration":200000}
        ]}
    """.trimIndent()

    @Test
    fun kugouCandidatesAreRanked() {
        val candidates = KugouProvider.parseCandidates(kugouSearch)
        assertEquals(listOf("1", "2", "3"), candidates.map { it.payload.id })
        assertEquals(listOf("Someone Else", "Some Artist"), candidates[2].artists)
        val ranked = Matcher.rank(q("Line Song", "Some Artist"), "Line Song", 200_000, candidates)
        //Another title and a length 80 s off are both rejected
        assertEquals(listOf("3"), ranked.map { it.candidate.payload.id })
        assertTrue(ranked[0].strong)
        assertEquals(emptyList<Any>(), KugouProvider.parseCandidates("""{"status":200,"candidates":[]}"""))
    }

    @Test
    fun kugouFindsAndFallsBackToLrc() = runBlocking {
        val urls = ArrayList<String>()
        var krcContent = encrypt(krcText)
        val provider = KugouProvider(get = { url, _ ->
            urls += url
            when {
                "/search?" in url -> kugouSearch
                "fmt=krc" in url -> """{"status":200,"content":"$krcContent"}"""
                "fmt=lrc" in url -> """{"status":200,"content":"${b64("[00:01.00]line one\n[00:03.00]line two\n")}"}"""
                else -> null
            }
        }, log = {})
        val hit = provider.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())
        assertNotNull(hit)
        assertEquals("Kugou:3", hit!!.id)
        assertEquals(listOf("第一行", "第二行", null), translations(hit.lyrics))
        assertTrue(urls.first().contains("keyword=Some+Artist+-+Line+Song") && urls.first().contains("duration=200000"))
        assertTrue(urls.any { "id=3" in it && "accesskey=A3" in it })

        //A KRC that can't be read: the LRC instead
        krcContent = b64("garbage")
        val plain = provider.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())!!
        assertEquals(listOf("line one", "line two"), texts(plain.lyrics))
        assertTrue(plain.lyrics.synced)

        //A record said to be wrong is never offered again
        assertNull(provider.find(q("Line Song", "Some Artist"), "Line Song", 200_000, setOf("Kugou:3")))
    }

    // ---- QQ Music ----

    @Test
    fun qqMergesTheTranslationAndDecodesEntities() {
        val l = QQMusicProvider.build(
            "[ti&#58;Line Song]\n[00&#58;01.00]line&#32;one\n[00&#58;03.00]it&apos;s line &amp; two\n[00&#58;05.00]line three",
            "[00&#58;01.00]第一行\n[00&#58;03.00]第二行\n[00&#58;05.00]//",
        )!!
        assertTrue(l.synced)
        assertEquals(listOf(1000L, 3000L, 5000L), l.lines.map { it.timeMs })
        assertEquals(listOf("line one", "it's line & two", "line three"), texts(l))
        assertEquals(listOf("第一行", "第二行", null), translations(l))
        assertEquals("a:b", HtmlText.decode("a&#58;b"))
        assertEquals("a:b", HtmlText.decode("a&#x3A;b"))
        assertEquals("&unknown; &", HtmlText.decode("&unknown; &amp;"))
    }

    @Test
    fun qqLyricAnswers() {
        assertNull(QQMusicProvider.parseLyric("""MusicJsonCallback({"retcode":-1901,"code":-1901,"subcode":-1901})"""))
        val instrumental = QQMusicProvider.parseLyric("""{"code":0,"lyric":"[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏","trans":""}""")!!
        assertTrue(instrumental.instrumental)
        val l = QQMusicProvider.parseLyric("""{"retcode":0,"code":0,"lyric":"[00:01.00]line one\n[00:02.00]line two","trans":""}""")!!
        assertEquals(listOf("line one", "line two"), texts(l))
        try {
            QQMusicProvider.parseLyric("""{"code":-1310}""")
            throw AssertionError("expected a failure")
        } catch (e: IOException) {
            //A failure, not "no lyrics"
        }
    }

    private val qqSearch = """{"code":0,"data":{"song":{"count":3,"itemlist":[
        {"docid":"1","id":"101","mid":"m1","name":"Line Song","singer":"Some Artist"},
        {"docid":"2","id":"102","mid":"m2","name":"Line Song (Live)","singer":"Some Artist"},
        {"docid":"3","id":"103","mid":"m3","name":"Tom &amp; Jerry","singer":"Someone Else"}]}}}"""

    private val qqDetails = """{"code":0,"req":{"code":0,"data":{"tracks":[
        {"id":101,"mid":"m1","name":"Line Song","title":"Line Song","singer":[{"name":"Some Artist"}],"interval":201},
        {"id":102,"mid":"m2","name":"Line Song (Live)","title":"Line Song (Live)","singer":[{"name":"Some Artist"}],"interval":260},
        {"id":103,"mid":"m3","name":"Tom & Jerry","title":"Tom & Jerry","singer":[{"name":"Someone Else"}],"interval":180}]}}}"""

    @Test
    fun qqSearchAndDetails() {
        val found = QQMusicProvider.parseSearch(qqSearch)
        assertEquals(listOf("m1", "m2", "m3"), found.map { it.payload.mid })
        //The search's ids are strings; kept as numbers (the translated lyric call wants a number)
        assertEquals(listOf(101L, 102L, 103L), found.map { it.payload.id })
        assertEquals("Tom & Jerry", found[2].title)
        assertTrue(found.all { it.durationMs == 0L })
        val details = QQMusicProvider.parseDetails(qqDetails)
        assertEquals(201_000L, details.getValue("m1").durationMs)
        assertEquals(listOf("Some Artist"), details.getValue("m1").artists)
        assertEquals(101L, details.getValue("m1").payload.id)
    }

    private fun playLyric(lyric: String, trans: String, code: Int = 0, crypt: Int = 0) =
        """{"code":0,"req":{"code":$code,"data":{"songID":101,"crypt":$crypt,"lyric":"${b64(lyric)}","trans":"${b64(trans)}"}}}"""

    @Test
    fun qqPlayLyricIsBase64WithItsTranslation() {
        val l = QQMusicProvider.parsePlayLyric(playLyric("[00:01.00]line&#32;one\n[00:03.00]line two", "[00:01.00]第一行\n[00:03.00]第二行"))!!
        assertEquals(listOf("line one", "line two"), texts(l))
        assertEquals(listOf("第一行", "第二行"), translations(l))
        assertNull(QQMusicProvider.parsePlayLyric(playLyric("", "")))
        for (bad in listOf(playLyric("[00:01.00]line one", "", code = 10006), playLyric("[00:01.00]line one", "", crypt = 1))) {
            try {
                QQMusicProvider.parsePlayLyric(bad)
                throw AssertionError("expected a failure")
            } catch (e: IOException) {
            }
        }
    }

    @Test
    fun qqFindsASureMatchWithTheLengths() = runBlocking {
        val provider = QQMusicProvider(log = {}, get = { url, headers ->
            assertEquals("https://y.qq.com/", headers["Referer"])
            when {
                "smartbox_new" in url -> qqSearch
                "musicu.fcg" in url && "CgiGetTrackInfo" in url -> qqDetails
                //songID as a number, as the call needs
                "musicu.fcg" in url && "GetPlayLyricInfo" in url && Http.enc("\"songMID\":\"m1\",\"songID\":101,") in url ->
                    playLyric("[00:01.00]line one\n[00:03.00]line two\n[00:05.00]line three", "[00:01.00]第一行\n[00:03.00]第二行\n[00:05.00]第三行")
                else -> null
            }
        })
        val hit = provider.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())!!
        assertEquals("QQMusic:m1", hit.id)
        assertTrue(hit.match.strong)
        assertTrue(LyricsResolver.hasChineseTranslation(hit.lyrics))

        //Without the lengths a match is never sure, but the very same title still counts; and with
        //the translated lyric call failing too, the plain lyric endpoint answers
        val urls = ArrayList<String>()
        val noDetails = QQMusicProvider(log = {}, get = { url, _ ->
            urls += url
            if ("musicu.fcg" in url) throw IOException("HTTP 500") else if ("smartbox_new" in url) qqSearch else """{"code":0,"lyric":"[00:01.00]line one","trans":""}"""
        })
        val unsure = noDetails.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())!!
        assertFalse(unsure.match.strong)
        assertEquals(listOf("line one"), texts(unsure.lyrics))
        assertTrue(urls.any { "GetPlayLyricInfo" in it } && urls.any { "fcg_query_lyric_new" in it && "songmid=m1" in it })
    }

    // ---- lyrics.ovh ----

    @Test
    fun lyricsOvhAnswerToPlainLyrics() {
        val l = LyricsOvhProvider.parse("""{"lyrics":"Paroles de la chanson Line Song par Some Artist\r\nLine one\r\nLine two\r\n\r\n\r\nLine three"}""")!!
        assertFalse(l.synced)
        //The French header gone, \r\n made \n, one stanza break
        assertEquals(listOf("Line one", "Line two", "", "Line three"), texts(l))
        assertTrue(l.lines.all { it.timeMs == -1L })
        assertEquals(listOf("Line one", "Line two"), texts(LyricsOvhProvider.parse("""{"lyrics":"Line one\nLine two"}""")!!))
        assertNull(LyricsOvhProvider.parse("""{"lyrics":""}"""))
        assertNull(LyricsOvhProvider.parse("""{"error":"No lyrics found"}"""))
        try {
            LyricsOvhProvider.parse("<html>oops</html>")
            throw AssertionError("expected a failure")
        } catch (e: IOException) {
        }
    }

    @Test
    fun lyricsOvhAsksThePrimaryArtistAndTheCleanedTitleThenTheRawOne() = runBlocking {
        val urls = ArrayList<String>()
        val provider = LyricsOvhProvider(log = {}, get = { url, _ ->
            urls += url
            if (url.endsWith("/Line%20Song%20%28Official%20Video%29")) """{"lyrics":"Line one\nLine two"}""" else null
        })
        val query = q("Line Song (Official Video)", "Some Artist & Other One")
        val hit = provider.find(query, "Line Song (Official Video)", 200_000, emptySet())
        assertEquals(
            listOf("https://api.lyrics.ovh/v1/Some%20Artist/Line%20Song", "https://api.lyrics.ovh/v1/Some%20Artist/Line%20Song%20%28Official%20Video%29"),
            urls,
        )
        assertNotNull(hit)
        assertEquals("lyrics.ovh", hit!!.source)
        //No length to compare: never a sure match
        assertFalse(hit.match.strong)
        assertFalse(hit.match.timingUnreliable)
        //A "wrong lyrics" report skips it
        urls.clear()
        assertNull(provider.find(query, "Line Song (Official Video)", 200_000, setOf(hit.id)))
        assertEquals(1, urls.size)
        //The same title twice: asked once
        urls.clear()
        assertNull(provider.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet()))
        assertEquals(listOf("https://api.lyrics.ovh/v1/Some%20Artist/Line%20Song"), urls)
        //No artist: nothing to ask
        urls.clear()
        assertNull(provider.find(q("Line Song", ""), "Line Song", 200_000, emptySet()))
        assertTrue(urls.isEmpty())
    }

    @Test
    fun lyricsOvhFailuresAreNotNotFound() = runBlocking {
        val broken = LyricsOvhProvider(log = {}, get = { _, _ -> throw HttpStatusException(503) })
        try {
            broken.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())
            throw AssertionError("expected a failure")
        } catch (e: HttpStatusException) {
        }
        val slow = LyricsOvhProvider(log = {}, requestTimeoutMs = 50, get = { _, _ ->
            kotlinx.coroutines.delay(5_000)
            """{"lyrics":"Line one"}"""
        })
        try {
            slow.find(q("Line Song", "Some Artist"), "Line Song", 200_000, emptySet())
            throw AssertionError("expected a failure")
        } catch (e: IOException) {
        }
    }
}
