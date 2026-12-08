package com.spindle.vinyl.core

import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 *  OLED burn-in protection, the parts that are plain arithmetic: where the pixel shift puts things
 *  and when an idle screen fades its buttons, dims and is let sleep. One switch in settings
 *  ([Settings.oledProtection]); every number here is fixed.
 *
 *  **Pixel shift.** Content drifts round a small orbit, [ORBIT_STEPS] places a turn, spiralling
 *  in from [SHIFT_DP] to half that over one turn and out again over the next, so over
 *  [ORBIT_STEPS] × 2 × [Timing.shiftEveryMs] every pixel near an edge takes a turn at many
 *  neighbours. A new place every [Timing.shiftEveryMs]; the move there goes one pixel at a time
 *  ([stepToward]), a frame each, a moment apart: no animation clock, nothing anyone can see.
 *
 *  **Idle.** Counted from the last touch (a touch in progress keeps it at zero): see [Idle].
 */
object BurnIn {
    /** Furthest the content goes from where it belongs, in dp, either way on each axis */
    const val SHIFT_DP = 4f
    /** Places round each ring */
    const val ORBIT_STEPS = 16
    /** Between single-pixel steps on the way to the next place */
    const val PIXEL_STEP_MS = 160L

    /** How long each stage of idleness takes to arrive. Debug builds may shorten them for testing. */
    data class Timing(
        val chromeAfterMs: Long,
        val dimAfterMs: Long,
        val sleepAfterMs: Long,
        val shiftEveryMs: Long,
    ) {
        companion object {
            val Default = Timing(chromeAfterMs = 8_000, dimAfterMs = 5 * 60_000L, sleepAfterMs = 30 * 60_000L, shiftEveryMs = 2 * 60_000L)
            /** Debug only, for trying it out: see DemoMode */
            val Fast = Timing(chromeAfterMs = 4_000, dimAfterMs = 15_000, sleepAfterMs = 45_000, shiftEveryMs = 5_000)
        }
    }

    @Volatile
    var timing: Timing = Timing.Default

    /** Window brightness (0..1) the idle dim eases down to */
    const val DIM_BRIGHTNESS = 0.05f
    /** How long the dim takes to settle */
    const val DIM_RAMP_MS = 6_000L
    /** Brightness steps in that ramp: a window update each, not a frame-by-frame animation */
    const val DIM_STEPS = 24

    /**
     *  The system brightness as 0..1 for the dim to start from, or null when it can't be trusted
     *  (then the dim goes straight to [DIM_BRIGHTNESS]: starting brighter than the screen is would
     *  flash it). [float]: the system's own 0..1 value ("screen_brightness_float", Android 11+),
     *  preferred when readable. Else [setting] (SCREEN_BRIGHTNESS) over the device's maximum [max]:
     *  ColorOS, HyperOS and OriginOS count to 4095 or more, not 255, so without a known maximum, or
     *  with a setting past it, the number means nothing.
     */
    fun systemBrightness(float: Float?, setting: Int?, max: Int?): Float? {
        if (float != null && float in 0f..1f) return float
        if (setting == null || setting < 0 || max == null || max <= 0 || setting > max) return null
        return setting.toFloat() / max
    }

    /** The floating lyrics' words keep this much of their brightness */
    const val FLOATING_TEXT_LEVEL = 0.82f

    /** The orbit's place [n] (any integer, it wraps), in dp from home. */
    fun orbit(n: Long): Pair<Float, Float> {
        val turn = Math.floorMod(n, (ORBIT_STEPS * 2).toLong()).toInt()
        //In to half the size over one turn, out again over the next: a spiral, never a jump
        val radius = SHIFT_DP * (1f - 0.5f * (if (turn <= ORBIT_STEPS) turn else ORBIT_STEPS * 2 - turn) / ORBIT_STEPS)
        val angle = 2.0 * PI * (turn % ORBIT_STEPS) / ORBIT_STEPS
        return (radius * cos(angle)).toFloat() to (radius * sin(angle)).toFloat()
    }

    /** The orbit's place at [timeMs] (any clock), in whole pixels at [density] px per dp */
    fun orbitPx(timeMs: Long, density: Float): Pair<Int, Int> {
        val (x, y) = orbit(timeMs / timing.shiftEveryMs)
        return (x * density).roundToInt() to (y * density).roundToInt()
    }

    /** Milliseconds from [timeMs] until the orbit moves on */
    fun nextShiftIn(timeMs: Long): Long {
        val every = timing.shiftEveryMs
        return every - Math.floorMod(timeMs, every)
    }

    /** One pixel from [from] toward [to] on each axis that isn't there yet */
    fun stepToward(from: Pair<Int, Int>, to: Pair<Int, Int>): Pair<Int, Int> =
        (from.first + (to.first - from.first).sign) to (from.second + (to.second - from.second).sign)

    /** Single-pixel steps it takes from [from] to [to] */
    fun stepsBetween(from: Pair<Int, Int>, to: Pair<Int, Int>): Int =
        maxOf(abs(to.first - from.first), abs(to.second - from.second))

    /**
     *  Walks the orbit forever from [start]: a pixel per step toward each place, then a wait for
     *  the next. [apply] gets every new offset; [clock] is milliseconds on any steady clock.
     */
    suspend fun walkOrbit(density: Float, start: Pair<Int, Int>, clock: () -> Long, apply: (Pair<Int, Int>) -> Unit): Nothing {
        var at = start
        while (true) {
            val target = orbitPx(clock(), density)
            while (at != target) {
                at = stepToward(at, target)
                apply(at)
                delay(PIXEL_STEP_MS)
            }
            delay(nextShiftIn(clock()))
        }
    }

    /** How far idleness has gone: each stage includes the ones before it. */
    enum class Idle {
        /** Touched lately: everything shows */
        Awake,
        /** The buttons, seek bar and times have faded; the record, title and lyrics stay */
        ChromeHidden,
        /** The window's brightness is turned down (only while Spindle keeps the screen on) */
        Dimmed,
        /** Spindle stops keeping the screen on, so the system's timeout can turn it off */
        Sleep;

        companion object {
            /** The stage after [idleMs] without a touch */
            fun at(idleMs: Long, t: Timing = timing): Idle = when {
                idleMs >= t.sleepAfterMs -> Sleep
                idleMs >= t.dimAfterMs -> Dimmed
                idleMs >= t.chromeAfterMs -> ChromeHidden
                else -> Awake
            }

            /** Milliseconds from [idleMs] until the next stage; null once at the last */
            fun nextIn(idleMs: Long, t: Timing = timing): Long? {
                val next = listOf(t.chromeAfterMs, t.dimAfterMs, t.sleepAfterMs).firstOrNull { it > idleMs } ?: return null
                return next - idleMs
            }
        }
    }

    /** [argb]'s colour at [FLOATING_TEXT_LEVEL] of its brightness, alpha kept */
    fun dimmed(argb: Int, level: Float = FLOATING_TEXT_LEVEL): Int {
        val a = argb ushr 24 and 0xFF
        val r = ((argb shr 16 and 0xFF) * level).roundToInt()
        val g = ((argb shr 8 and 0xFF) * level).roundToInt()
        val b = ((argb and 0xFF) * level).roundToInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
