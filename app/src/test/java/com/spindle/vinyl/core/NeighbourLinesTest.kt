package com.spindle.vinyl.core

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class NeighbourLinesTest {
    private val n = NO_LINE
    //Made-up lines: 0 a, 1 gap, 2 b, 3 c, 4 gap, 5 gap, 6 d
    private val lines = listOf("a", "", "b", "c", " ", "", "d").mapIndexed { i, t -> LyricLine(i * 1000L, t) }

    @Test
    fun neighboursSkipGaps() = assertArrayEquals(intArrayOf(0, 2, 3, 6, n), neighbourLines(lines, 3, 2, 2))

    @Test
    fun aGapBeingSungStaysInTheMiddle() = assertArrayEquals(intArrayOf(2, 3, 4, 6, n), neighbourLines(lines, 4, 2, 2))

    @Test
    fun theSongsNameStandsAboveTheFirstLine() = assertArrayEquals(intArrayOf(n, -1, 0, 2, 3), neighbourLines(lines, 0, 2, 2))

    @Test
    fun withoutLyricsOnlyTheMiddle() = assertArrayEquals(intArrayOf(n, -1, n), neighbourLines(null, -1, 1, 1))
}
