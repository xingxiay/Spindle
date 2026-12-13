package com.spindle.vinyl.ui.lyrics

import com.spindle.vinyl.core.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

class SungLineTest {
    private val words = listOf(LyricWord(1000, 1400, "ab "), LyricWord(1600, 2000, "cd"))
    private val starts = words.runningFold(0) { at, w -> at + w.text.length }
    private fun at(t: Long) = sungChars(words, starts, t)

    @Test
    fun fillsWithTheVoice() {
        assertEquals(0f, at(900), 0f)
        assertEquals(1.5f, at(1200), 1e-4f)
        //Between words: the first stays sung, the next not begun
        assertEquals(3f, at(1500), 0f)
        assertEquals(4f, at(1800), 1e-4f)
        assertEquals(5f, at(2500), 0f)
    }

    @Test
    fun zeroLengthWordCountsOnceReached() {
        val w = listOf(LyricWord(100, 100, "x"))
        assertEquals(1f, sungChars(w, listOf(0, 1), 100), 0f)
    }
}
