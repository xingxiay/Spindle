package com.spindle.vinyl.core

import com.spindle.vinyl.core.BurnIn.Idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class BurnInTest {
    private val t = BurnIn.Timing.Default

    @Test
    fun orbitStaysWithinTheShift() {
        for (n in -100L..100L) {
            val (x, y) = BurnIn.orbit(n)
            assertTrue("x $x at $n", abs(x) <= BurnIn.SHIFT_DP + 1e-4f)
            assertTrue("y $y at $n", abs(y) <= BurnIn.SHIFT_DP + 1e-4f)
        }
    }

    @Test
    fun orbitMovesInSmallStepsAndWraps() {
        val period = BurnIn.ORBIT_STEPS * 2L
        for (n in 0 until period * 2) {
            val (ax, ay) = BurnIn.orbit(n)
            val (bx, by) = BurnIn.orbit(n + 1)
            //Neighbouring places on the spiral: never a jump across it
            assertTrue("step $n", hypot(bx - ax, by - ay) <= BurnIn.SHIFT_DP * 0.45f)
        }
        assertEquals(BurnIn.orbit(3), BurnIn.orbit(3 + period))
        assertEquals(BurnIn.orbit(-1), BurnIn.orbit(period - 1))
    }

    @Test
    fun orbitVisitsBothRingsAndManyPlaces() {
        val places = (0 until BurnIn.ORBIT_STEPS * 2L).map { BurnIn.orbit(it) }
        val radii = places.map { (x, y) -> hypot(x, y) }
        assertTrue(radii.any { abs(it - BurnIn.SHIFT_DP) < 1e-3f })
        assertTrue(radii.any { abs(it - BurnIn.SHIFT_DP / 2) < 1e-3f })
        val pixels = places.map { (x, y) -> Math.round(x * 3f) to Math.round(y * 3f) }.toSet()
        assertTrue("${pixels.size} distinct pixel offsets", pixels.size >= 24)
    }

    @Test
    fun orbitChangesPlaceOnceAnInterval() {
        BurnIn.timing = t
        val every = t.shiftEveryMs
        assertEquals(BurnIn.orbitPx(0, 3f), BurnIn.orbitPx(every - 1, 3f))
        assertTrue(BurnIn.orbitPx(0, 3f) != BurnIn.orbitPx(every, 3f))
        assertEquals(every, BurnIn.nextShiftIn(0))
        assertEquals(1L, BurnIn.nextShiftIn(every - 1))
        assertEquals(every - 500, BurnIn.nextShiftIn(5 * every + 500))
    }

    @Test
    fun stepsOnePixelAtATime() {
        var at = 0 to 0
        val to = 5 to -3
        var steps = 0
        while (at != to) {
            val next = BurnIn.stepToward(at, to)
            assertTrue(abs(next.first - at.first) <= 1 && abs(next.second - at.second) <= 1)
            at = next
            steps++
        }
        assertEquals(BurnIn.stepsBetween(0 to 0, to), steps)
        assertEquals(to, BurnIn.stepToward(to, to))
    }

    @Test
    fun idleStagesInOrder() {
        assertEquals(Idle.Awake, Idle.at(0, t))
        assertEquals(Idle.Awake, Idle.at(t.chromeAfterMs - 1, t))
        assertEquals(Idle.ChromeHidden, Idle.at(t.chromeAfterMs, t))
        assertEquals(Idle.ChromeHidden, Idle.at(t.dimAfterMs - 1, t))
        assertEquals(Idle.Dimmed, Idle.at(t.dimAfterMs, t))
        assertEquals(Idle.Sleep, Idle.at(t.sleepAfterMs, t))
        assertEquals(Idle.Sleep, Idle.at(Long.MAX_VALUE / 2, t))
    }

    @Test
    fun idleWakesOnlyAtEachStage() {
        assertEquals(8_000L, Idle.nextIn(0, t))
        assertEquals(3_000L, Idle.nextIn(5_000, t))
        assertEquals(5 * 60_000L - 8_000L, Idle.nextIn(8_000, t))
        assertEquals(25 * 60_000L, Idle.nextIn(5 * 60_000L, t))
        assertNull(Idle.nextIn(30 * 60_000L, t))
        //Walking the wake-ups lands on every stage, in order
        var idle = 0L
        val seen = mutableListOf(Idle.at(idle, t))
        while (true) {
            idle += Idle.nextIn(idle, t) ?: break
            seen += Idle.at(idle, t)
        }
        assertEquals(Idle.entries.toList(), seen)
    }

    @Test
    fun shippedTimingsAreTheDocumentedOnes() {
        assertEquals(8_000L, t.chromeAfterMs)
        assertEquals(5 * 60_000L, t.dimAfterMs)
        assertEquals(30 * 60_000L, t.sleepAfterMs)
        assertEquals(2 * 60_000L, t.shiftEveryMs)
        assertEquals(t, BurnIn.Timing.Default)
    }

    @Test
    fun dimmedKeepsAlphaAndLowersBrightness() {
        val c = BurnIn.dimmed(0xCCFFFFFF.toInt(), 0.8f)
        assertEquals(0xCC, c ushr 24)
        assertEquals(204, c shr 16 and 0xFF)
        assertEquals(204, c shr 8 and 0xFF)
        assertEquals(204, c and 0xFF)
        assertEquals(0xFF000000.toInt(), BurnIn.dimmed(0xFF000000.toInt()))
    }

    @Test
    fun systemBrightnessIsReadOnTheDevicesOwnScale() {
        //The system's float wins when it is readable
        assertEquals(0.3f, BurnIn.systemBrightness(0.3f, 4000, 4095)!!, 1e-6f)
        //Stock 0..255
        assertEquals(0.5f, BurnIn.systemBrightness(null, 51, 102)!!, 1e-6f)
        assertEquals(1f, BurnIn.systemBrightness(null, 255, 255)!!, 1e-6f)
        //ColorOS / HyperOS: 0..4095, not 255 — a low setting stays low
        assertEquals(200f / 4095, BurnIn.systemBrightness(null, 200, 4095)!!, 1e-6f)
        assertEquals(200f / 4095, BurnIn.systemBrightness(Float.NaN, 200, 4095)!!, 1e-6f)
        assertEquals(200f / 4095, BurnIn.systemBrightness(-1f, 200, 4095)!!, 1e-6f)
        //Past the maximum, or with no maximum known: not trusted
        assertNull(BurnIn.systemBrightness(null, 2000, 255))
        assertNull(BurnIn.systemBrightness(null, 100, null))
        assertNull(BurnIn.systemBrightness(null, 100, 0))
        assertNull(BurnIn.systemBrightness(null, null, 255))
        assertNull(BurnIn.systemBrightness(null, -1, 255))
    }
}
