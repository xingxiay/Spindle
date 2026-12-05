package com.spindle.vinyl.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {

    private fun q(title: String, artist: String) = TitleCleaner.query(title, artist)

    @Test
    fun bracketedNotesAreRemoved() {
        val query = q("孤勇者（《英雄联盟：双城之战》动画剧集中文主题曲）", "陈奕迅")
        assertEquals("孤勇者", query.title)
        assertEquals(listOf("陈奕迅"), query.artists)
        assertEquals("Blinding Lights", q("Blinding Lights (Official Video)", "The Weeknd").title)
        assertEquals("Señorita", q("Señorita [MV]", "Shawn Mendes").title)
        assertEquals("晴天", q("【MV】晴天", "周杰伦").title)
    }

    @Test
    fun versionSuffixesAndFeaturingAreRemoved() {
        assertEquals("Bohemian Rhapsody", q("Bohemian Rhapsody - Remastered 2011", "Queen").title)
        assertEquals("Stay", q("Stay (feat. Justin Bieber)", "The Kid LAROI").title)
        assertEquals("Stay", q("Stay feat. Justin Bieber", "The Kid LAROI").title)
        assertEquals("Hotel California", q("Hotel California - Live", "Eagles").title)
    }

    @Test
    fun leadingParenthesesThatArePartOfTheNameStay() {
        assertEquals("(I Can't Get No) Satisfaction", q("(I Can't Get No) Satisfaction", "The Rolling Stones").title)
    }

    @Test
    fun youtubeArtistDashTitle() {
        val vevo = q("The Weeknd - Blinding Lights (Official Video)", "TheWeekndVEVO")
        assertEquals("Blinding Lights", vevo.title)
        assertEquals(listOf("The Weeknd"), vevo.artists)
        val noArtist = q("Queen - Bohemian Rhapsody", "")
        assertEquals("Bohemian Rhapsody", noArtist.title)
        assertEquals(listOf("Queen"), noArtist.artists)
        assertEquals(listOf("米津玄師"), q("Lemon", "米津玄師 - Topic").artists)
    }

    @Test
    fun quotedTitleNextToArtist() {
        assertEquals("Lemon", q("米津玄師 MV「Lemon」", "米津玄師").title)
        assertEquals("孤勇者", q("陈奕迅 Eason Chan《孤勇者》MV", "Eason Chan").title)
        assertEquals("打上花火", q("DAOKO × 米津玄師『打上花火』MUSIC VIDEO", "DAOKO").title)
    }

    @Test
    fun normalisationFoldsWidthCaseAccentsAndTraditional() {
        assertEquals(TextMatch.compact("陈奕迅"), TextMatch.compact("陳奕迅"))
        assertEquals("lemon", TextMatch.compact("Ｌｅｍｏｎ"))
        assertEquals("beyoncehalo", TextMatch.compact("Beyoncé - Halo!"))
        //Kana voicing marks are not accents
        assertEquals("がぎ", TextMatch.compact("がぎ"))
    }

    private fun cand(title: String, artist: String, durationMs: Long, alt: List<String> = emptyList()) =
        Candidate(title, alt, listOf(artist), durationMs, title)

    @Test
    fun rightSongWinsOverVersionsAndCovers() {
        val raw = "孤勇者（《英雄联盟：双城之战》动画剧集中文主题曲）"
        val query = q(raw, "陈奕迅")
        val ranked = Matcher.rank(
            query, raw, 256_000,
            listOf(
                cand("孤勇者 (Live版)", "陈奕迅", 282_733),
                cand("孤勇者 (童声版)", "王静瑶", 256_001),
                cand("孤勇者", "DJ阿福", 246_726, listOf("DJ版")),
                cand("不如不见", "陈奕迅", 249_013),
                cand("孤勇者", "陈奕迅", 256_000),
            ),
        )
        assertEquals("孤勇者", ranked.first().candidate.title)
        assertEquals(listOf("陈奕迅"), ranked.first().candidate.artists)
        assertTrue(ranked.first().strong)
        assertTrue(ranked.none { it.candidate.title == "不如不见" })
        assertTrue(ranked.none { it.candidate.artists == listOf("DJ阿福") })
    }

    @Test
    fun traditionalArtistStillMatches() {
        val s = Matcher.score(q("孤勇者", "陈奕迅"), "孤勇者", 256_000, cand("孤勇者", "陳奕迅", 256_000))
        assertNotNull(s)
        assertTrue(s!!.strong)
    }

    @Test
    fun instrumentalVersionIsRejected() {
        assertNull(Matcher.score(q("Blinding Lights", "The Weeknd"), "Blinding Lights", 200_000, cand("Blinding Lights (Instrumental)", "The Weeknd", 202_104)))
    }

    @Test
    fun durationRules() {
        val query = q("Blinding Lights", "The Weeknd")
        val near = Matcher.score(query, "Blinding Lights", 200_000, cand("Blinding Lights", "The Weeknd", 203_000))!!
        val far = Matcher.score(query, "Blinding Lights", 200_000, cand("Blinding Lights", "The Weeknd", 222_000))!!
        assertTrue(near.score > far.score)
        assertTrue(far.timingUnreliable)
        assertNull(Matcher.score(query, "Blinding Lights", 200_000, cand("Blinding Lights", "The Weeknd", 270_000)))
    }

    @Test
    fun wrongArtistIsRejectedUnlessExactAndSameLength() {
        val query = q("Lemon", "米津玄師")
        assertNull(Matcher.score(query, "Lemon", 256_000, cand("Lemon", "N.E.R.D", 200_000)))
        //YouTube channel names: exact title and same length is enough
        assertNotNull(Matcher.score(q("Lemon", "Some Channel"), "Lemon", 256_000, cand("Lemon", "米津玄師", 256_500)))
    }

    @Test
    fun sameTitleByAnotherRealArtistIsRejected() {
        assertNull(Matcher.score(q("Dynamite", "BTS"), "Dynamite", 199_000, cand("DYNAMITE", "倉木麻衣", 201_000)))
        assertNull(Matcher.score(q("晴天", "周杰伦"), "晴天", 269_000, cand("晴天 (原唱 周杰伦)", "RyaVocal", 270_000)))
    }

    @Test
    fun remixOfTheSongIsRejected() {
        assertNull(Matcher.score(q("Blinding Lights", "The Weeknd"), "Blinding Lights", 263_000, cand("Blinding Lights (Chromatics Remix)", "The Weeknd", 261_276)))
    }

    @Test
    fun titleInsideAnotherTitleIsAnotherSong() {
        assertTrue(Matcher.titleSimilarity("Love", "Lovers") < 0.75)
        assertTrue(Matcher.titleSimilarity("晴天", "晴天娃娃") < 0.75)
        assertNull(Matcher.score(q("Love", "Lana Del Rey"), "Love", 271_000, cand("Lovers", "Lana Del Rey", 271_000)))
        assertNull(Matcher.score(q("晴天", "周杰伦"), "晴天", 269_000, cand("晴天娃娃", "周杰伦", 269_000)))
    }

    @Test
    fun titleInsideAnotherWithOnlyDecorationOrMostOfItStillMatches() {
        //What's left is noise or a version marker (the version is judged on its own)
        assertTrue(Matcher.titleSimilarity("Lemon", "Lemon MV") >= 0.75)
        assertTrue(Matcher.titleSimilarity("孤勇者", "孤勇者 Live") >= 0.75)
        //Most of the longer title, as whole words
        assertTrue(Matcher.titleSimilarity("Lose Yourself", "Lose Yourself to Dance") >= 0.75)
    }

    @Test
    fun unknownDurationNeedsAnAlmostIdenticalTitleAndIsNeverStrong() {
        val query = q("Bohemian Rhapsody", "Queen")
        val exact = Matcher.score(query, "Bohemian Rhapsody", 0, cand("Bohemian Rhapsody", "Queen", 354_000))
        assertNotNull(exact)
        assertFalse(exact!!.strong)
        //A near miss is fine when the lengths agree, not when there is nothing to check them against
        assertNotNull(Matcher.score(query, "Bohemian Rhapsody", 354_000, cand("Bohemian Rapsody", "Queen", 354_000)))
        assertNull(Matcher.score(query, "Bohemian Rhapsody", 0, cand("Bohemian Rapsody", "Queen", 354_000)))
        assertNull(Matcher.score(query, "Bohemian Rhapsody", 354_000, cand("Bohemian Rapsody", "Queen", 0)))
    }

    @Test
    fun lengthsBeyondSyncToleranceNeedTheVerySameTitle() {
        val query = q("Echoes Part 1", "Pink Floyd")
        assertNull(Matcher.score(query, "Echoes Part 1", 300_000, cand("Echoes Part 2", "Pink Floyd", 330_000)))
        //Same title, 30 s apart: kept, but its timing isn't trusted
        val same = Matcher.score(query, "Echoes Part 1", 300_000, cand("Echoes Part 1", "Pink Floyd", 330_000))
        assertNotNull(same)
        assertTrue(same!!.timingUnreliable)
    }

    @Test
    fun romanisedArtistMatchesOnceTheOriginalNameIsKnown() {
        //YouTube Music romanises Japanese artists; NetEase lists them in kanji
        val romanised = q("Lemon", "Kenshi Yonezu")
        assertTrue(Matcher.romanised(romanised.artists))
        assertFalse(Matcher.romanised(listOf("米津玄師")))
        assertNull(Matcher.score(romanised, "Lemon", 255_500, cand("Lemon", "米津玄師", 256_000)))
        //With the name NetEase's artist search gives for "Kenshi Yonezu" added
        val known = romanised.copy(artists = romanised.artists + "米津玄師")
        val s = Matcher.score(known, "Lemon", 255_500, cand("Lemon", "米津玄師", 256_000))
        assertNotNull(s)
        assertTrue(s!!.strong)
        assertNull(Matcher.score(known, "Lemon", 255_500, cand("Lemon", "安亚尔", 256_000)))
    }
}
