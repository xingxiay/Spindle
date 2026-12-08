package com.spindle.vinyl.lyrics

import com.spindle.vinyl.core.LyricLine
import com.spindle.vinyl.core.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun multipleTimestampsAreExpandedAndSorted() {
        val p = LrcParser.parse("[00:12.34][01:02.00]chorus\n[00:05.00]verse")
        assertTrue(p.synced)
        assertEquals(
            listOf(LyricLine(5_000, "verse"), LyricLine(12_340, "chorus"), LyricLine(62_000, "chorus")),
            p.lines,
        )
    }

    @Test
    fun fractionsOfOneTwoAndThreeDigitsAndLongMinutes() {
        val p = LrcParser.parse("[00:01.5]a\n[00:02.05]b\n[00:03.123]c\n[75:00.00]d\n[00:04]e\n[00:06:50]f")
        assertEquals(listOf(1_500L, 2_050L, 3_123L, 4_000L, 6_500L, 4_500_000L), p.lines.map { it.timeMs })
    }

    @Test
    fun metadataTagsAreSkippedAndOffsetApplied() {
        val p = LrcParser.parse("[ar:Artist]\n[ti:Title]\n[by:someone]\n[offset:+500]\n[00:10.00]line\n[length: 03:20]")
        assertEquals(listOf(LyricLine(9_500, "line")), p.lines)
        val n = LrcParser.parse("[offset:-250]\n[00:10.00]line")
        assertEquals(10_250L, n.lines.single().timeMs)
    }

    @Test
    fun duplicatesAndRedundantGapsAreDropped() {
        val p = LrcParser.parse("[00:00.00]\n[00:01.00]a\n[00:01.00]a\n[00:02.00]\n[00:02.50]\n[00:03.00]b\n[00:04.00]\n[00:04.00]c")
        assertEquals(
            listOf(LyricLine(1_000, "a"), LyricLine(2_000, ""), LyricLine(3_000, "b"), LyricLine(4_000, "c")),
            p.lines,
        )
    }

    @Test
    fun wordTimingAndSpacesAreCleaned() {
        val p = LrcParser.parse("[00:01.00]<00:01.00>Hello <00:01.50>world  \n[00:02.00] [00:03.00]  spaced")
        assertEquals(listOf("Hello world", "spaced", "spaced"), p.lines.map { it.text })
    }

    @Test
    fun plainTextIsUnsyncedWithSingleStanzaBreaks() {
        val p = LrcParser.parse("\n\nfirst\nsecond\n\n\nthird\n\n")
        assertFalse(p.synced)
        assertEquals(listOf("first", "second", "", "third"), p.lines.map { it.text })
        assertTrue(p.lines.all { it.timeMs == -1L })
    }

    @Test
    fun emptyInputIsEmpty() {
        assertTrue(LrcParser.parse(null).isEmpty)
        assertTrue(LrcParser.parse("  \n ").isEmpty)
        assertTrue(LrcParser.parse("[ar:x]\n[ti:y]").isEmpty)
    }

    @Test
    fun translationIsMergedByNearestTimestamp() {
        val main = LrcParser.parse("[00:19.64]あの日見渡した渚を\n[00:24.50]今も思い出すんだ\n[00:30.00]\n[00:40.00]no translation")
        val tr = LrcParser.parse("[00:19.700]那天所眺望的海岸\n[00:24.40]直至今日仍能想起\n[00:30.00]//\n[00:41.00]too far")
        val m = LrcParser.mergeTranslation(main, tr)
        assertEquals("那天所眺望的海岸", m.lines[0].translation)
        assertEquals("直至今日仍能想起", m.lines[1].translation)
        assertNull(m.lines[2].translation)
        assertNull(m.lines[3].translation)
    }

    @Test
    fun leadingAndTrailingCreditsAreStripped() {
        val lrc = """
            [00:00.000] 作词 : 唐恬
            [00:00.463] 作曲 : 钱雷
            [00:01.389] 制作人 : 钱雷
            [00:04.630]词版权管理方：北京梦织音传媒有限公司
            [00:05.000]联合出品：拳头游戏/腾讯游戏/腾讯视频
            [00:05.100]未经著作权人书面许可，不得翻唱、翻录或使用
            [00:22.290]都 是勇敢的
            [00:28.500]他们说: 要带着光
            [04:10.000]OP : Some Publisher
        """.trimIndent()
        val p = LrcParser.stripCredits(LrcParser.parse(lrc), "孤勇者", "陈奕迅")
        assertEquals(listOf("都 是勇敢的", "他们说: 要带着光", ""), p.lines.map { it.text })
        assertEquals(250_000L, p.lines.last().timeMs)
    }

    @Test
    fun englishCreditsAndTitleHeaderAreStripped() {
        val p = LrcParser.stripCredits(
            LrcParser.parse("[00:00.00]Blinding Lights - The Weeknd\n[00:01.00]Written by: A. Tesfaye\n[00:02.00]Producer: Max Martin\n[00:27.39]I been tryna call"),
            "Blinding Lights", "The Weeknd",
        )
        assertEquals(listOf("I been tryna call"), p.lines.map { it.text })
    }

    @Test
    fun instrumentalMarkerIsRecognised() {
        assertTrue(LrcParser.isInstrumentalMarker(LrcParser.parse("[00:00.00]纯音乐，请欣赏")))
        assertTrue(LrcParser.isInstrumentalMarker(LrcParser.parse("[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏")))
        assertTrue(LrcParser.isInstrumentalMarker(LrcParser.parse("[Instrumental]")))
        assertFalse(LrcParser.isInstrumentalMarker(LrcParser.parse("[00:01.00]a real line\n[00:02.00]another")))
    }

    @Test
    fun bilingualPairsAtTheSameTimestampBecomeTranslations() {
        val p = LrcParser.parse("[00:01.00]a\n[00:01.00]A\n[00:02.00]b\n[00:02.00]B\n[00:03.00]c\n[00:03.00]C\n[00:04.00]d\n[00:05.00]e\n[00:05.00]E")
        assertEquals(listOf("a", "b", "c", "d", "e"), p.lines.map { it.text })
        assertEquals(listOf("A", "B", "C", null, "E"), p.lines.map { it.translation })
        //A few same-time lines in an otherwise normal file are left alone
        val n = LrcParser.parse("[00:01.00]a\n[00:01.00]A\n[00:02.00]b\n[00:03.00]c\n[00:04.00]d\n[00:05.00]e")
        assertEquals(6, n.lines.size)
    }

    @Test
    fun titleArtistHeaderWithExtrasIsStripped() {
        val p = LrcParser.stripCredits(LrcParser.parse("[00:00.00]晴天 - 周杰伦 (Jay Chou)\n[00:02.25]词：周杰伦\n[00:29.36]故事的小黄花"), "晴天", "周杰伦")
        assertEquals(listOf("故事的小黄花"), p.lines.map { it.text })
    }

    @Test
    fun firstLyricThatIsTheTitleIsKept() {
        //Sung at 0:12: a lyric, not a header
        val sung = LrcParser.stripCredits(LrcParser.parse("[00:12.00]Yesterday\n[00:15.00]All my troubles seemed so far away"), "Yesterday", "The Beatles")
        assertEquals(listOf("Yesterday", "All my troubles seemed so far away"), sung.lines.map { it.text })
        //At the very start but with no credits after it: still a lyric
        val opening = LrcParser.stripCredits(LrcParser.parse("[00:00.50]Yesterday\n[00:03.00]All my troubles seemed so far away"), "Yesterday", "The Beatles")
        assertEquals("Yesterday", opening.lines.first().text)
        //At 0:00 over the credits: a header
        val header = LrcParser.stripCredits(LrcParser.parse("[00:00.00]孤勇者\n[00:00.50]作词 : 唐恬\n[00:22.29]都是勇敢的"), "孤勇者", "陈奕迅")
        assertEquals(listOf("都是勇敢的"), header.lines.map { it.text })
    }

    @Test
    fun trailingCreditAtTheLastLinesTimeLeavesTheLastLineHighlighted() {
        //A credit sharing the last line's timestamp: a gap there would win the highlight from it
        val same = LrcParser.stripCredits(LrcParser.parse("[00:01.00]line one\n[00:02.00]line two\n[00:03.00]line three\n[00:03.00]作曲 : someone"))
        assertEquals(listOf("line one", "line two", "line three"), same.lines.map { it.text })
        assertEquals(2, Lyrics("k", synced = true, lines = same.lines, source = "test").lineIndexAt(3_500))
        //A later credit still ends the last line's highlight
        val later = LrcParser.stripCredits(LrcParser.parse("[00:01.00]line one\n[00:02.00]line two\n[00:03.00]line three\n[00:05.00]作曲 : someone"))
        assertEquals(listOf(1_000L, 2_000L, 3_000L, 5_000L), later.lines.map { it.timeMs })
        assertEquals("", later.lines.last().text)
    }
}
