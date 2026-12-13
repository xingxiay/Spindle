package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Made-up lines only: the formats are what matters */
class WordTimingTest {
    private fun ParsedLyrics.sung() = lines.filter { it.text.isNotBlank() }

    @Test
    fun krcWordsCountFromTheLineStart() {
        val krc = "[ti:x]\n[1000,1200]<0,300,0>Hel<300,300,0>lo <600,600,0>moon\n[3000,800]<0,400,0>blue <400,400,0>sky\n"
        val l = Krc.parse(krc)
        val first = l.sung()[0]
        assertEquals("Hello moon", first.text)
        assertEquals(listOf(LyricWord(1000, 1300, "Hel"), LyricWord(1300, 1600, "lo "), LyricWord(1600, 2200, "moon")), first.words)
        assertEquals("blue sky", l.sung()[1].words!!.joinToString("") { it.text })
    }

    @Test
    fun krcOffsetMovesWordsWithTheirLines() {
        val l = Krc.parse("[offset:500]\n[1000,1000]<0,500,0>a<500,500,0>b\n")
        val line = l.sung()[0]
        assertEquals(500L, line.timeMs)
        assertEquals(500L, line.words!![0].startMs)
        assertEquals(1500L, line.words!![1].endMs)
    }

    @Test
    fun yrcSkipsCreditsAndKeepsBrackets() {
        val yrc = "{\"t\":0,\"c\":[{\"tx\":\"作词: \"},{\"tx\":\"x\"}]}\n[2000,1000](2000,300,0)((2300,300,0)oh(2600,400,0))\n"
        val lines = WordTiming.yrc(yrc)
        assertEquals(1, lines.size)
        assertEquals("(oh)", lines[0].text)
        assertEquals(2000L, lines[0].startMs)
    }

    @Test
    fun qrcTimesTheTextBeforeEachTag() {
        val lines = WordTiming.qrc("[ti:x]\n[500,1000]star(500,250) (750,10)light(760,740)\n")
        assertEquals("star light", lines[0].text)
        assertEquals(LyricWord(760, 1500, "light"), lines[0].words.last())
        val lrc = LrcParser.parse(WordTiming.asLrc(lines))
        assertEquals("star light", lrc.sung()[0].text)
    }

    @Test
    fun attachesOnlyMatchingLinesNearby() {
        val lrc = LrcParser.parse("[00:01.00]hello moon\n[00:05.00]other words\n[00:09.00]far away\n")
        val timed = listOf(
            WordTiming.TimedLine(1200, listOf(LyricWord(1200, 1500, "Hello "), LyricWord(1500, 2000, "moon"))),
            //Different words: not this line's
            WordTiming.TimedLine(5000, listOf(LyricWord(5000, 6000, "other wordz"))),
            //Same words, too far from the line
            WordTiming.TimedLine(14_000, listOf(LyricWord(14_000, 15_000, "far away"))),
        )
        val out = WordTiming.attach(lrc, timed).sung()
        assertEquals(1200L, out[0].timeMs)
        assertEquals("Hello moon", out[0].text)
        assertNotNull(out[0].words)
        assertNull(out[1].words)
        assertNull(out[2].words)
    }

    @Test
    fun attachKeepsTheOrder() {
        val lrc = LrcParser.parse("[00:01.00]a\n[00:01.50]b\n")
        val out = WordTiming.attach(lrc, listOf(WordTiming.TimedLine(1_600, listOf(LyricWord(1600, 1700, "a"))))).sung()
        //Starting it at 1.6 s would put it after "b": the words come, the line stays put
        assertEquals(1000L, out[0].timeMs)
        assertNotNull(out[0].words)
    }

    @Test
    fun normalizeSpacing() {
        val w = WordTiming.normalize(listOf(LyricWord(0, 1, " "), LyricWord(1, 2, "a  "), LyricWord(2, 3, " b"), LyricWord(3, 4, " ")))!!
        assertEquals("a b", w.joinToString("") { it.text })
        assertNull(WordTiming.normalize(listOf(LyricWord(0, 1, "  "))))
    }

    @Test
    fun qqQrcAnswer() {
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><QrcInfos><LyricInfo LyricCount=\"1\"><Lyric_1 LyricType=\"1\" LyricContent=\"[offset:0]\n[1000,1000]sun(1000,500)ny(1500,500)\n[3000,1000]da(3000,500)y(3500,500)\n\"/></LyricInfo></QrcInfos>"
        val body = "{\"code\":0,\"req\":{\"code\":0,\"data\":{\"lyric\":\"${QrcCipher.encrypt(xml)}\",\"trans\":\"\",\"crypt\":0}}}"
        val l = QQMusicProvider.parsePlayQrc(body)!!
        assertEquals(listOf("sunny", "day"), l.sung().map { it.text })
        assertEquals(2, l.sung().count { it.words != null })
    }

    @Test
    fun qqQrcUnreadableFallsBack() {
        assertNull(QQMusicProvider.parsePlayQrc("{\"code\":0,\"req\":{\"code\":0,\"data\":{\"lyric\":\"00112233\",\"trans\":\"\"}}}"))
        assertNull(QQMusicProvider.parsePlayQrc("{\"code\":0,\"req\":{\"code\":0,\"data\":{\"lyric\":\"W1RJOg==\",\"trans\":\"\"}}}"))
    }

    /** A real NetEase answer, when one is given (NETEASE_SAMPLE=path to its JSON): prints only counts */
    @Test
    fun liveNeteaseSample() {
        val path = System.getenv("NETEASE_SAMPLE") ?: return
        val root = MiniJson.parse(File(path).readText())
        val main = LrcParser.parse(root.field("lrc").str("lyric"))
        val timed = WordTiming.yrc(root.field("yrc").str("lyric"))
        val out = WordTiming.attach(main, timed)
        println("NETEASE_SAMPLE lrc lines=${main.sung().size} yrc lines=${timed.size} with words=${out.sung().count { it.words != null }}")
    }

    /** A real QQ QRC, when one is given (QRC_SAMPLE=path to its hex): prints only counts */
    @Test
    fun liveQrcSample() {
        val path = System.getenv("QRC_SAMPLE") ?: return
        val body = "{\"code\":0,\"req\":{\"code\":0,\"data\":{\"lyric\":\"${File(path).readText().trim()}\",\"trans\":\"\"}}}"
        val l = finish(QQMusicProvider.parsePlayQrc(body)!!, TitleCleaner.query("晴天", "周杰伦"))
        val sung = l.sung()
        println("QRC_SAMPLE lines=${sung.size} with words=${sung.count { it.words != null }} words joined==text: ${sung.all { it.words == null || it.words!!.joinToString("") { w -> w.text } == it.text }}")
    }
}
