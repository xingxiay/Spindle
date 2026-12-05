package com.spindle.vinyl.ui.turntable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.spindle.vinyl.core.Turntable
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 *  The platter: an angle that only ever moves forward by speed × time, so pausing freezes it
 *  exactly where it is and playing again carries on from there. Lives in the ViewModel so
 *  configuration changes and trips to the background never reset it.
 */
@Stable
class SpinEngine(initialAngle: Float = Turntable.angle, private val publish: Boolean = true) {
    /** Degrees, 0 until 360. Read it in draw/layer lambdas only, it changes every frame. */
    var angle by mutableFloatStateOf(initialAngle)
        private set

    /** Degrees per second */
    var velocity by mutableFloatStateOf(0f)
        private set

    var scratching by mutableStateOf(false)
        private set

    //After a scratch the platter always eases back, even with inertia off
    private var recovering = false

    val atRest: Boolean get() = velocity == 0f && !scratching

    fun step(dt: Float, target: Float, inertia: Boolean) {
        if (scratching) return
        val diff = target - velocity
        if (diff != 0f) {
            if (inertia || recovering) {
                //Spinning up is a motor (quick); spinning down is friction (a little longer).
                //Proportional plus a constant term, so it settles crisply instead of creeping.
                val speedingUp = abs(target) > abs(velocity) && velocity * target >= 0f
                val tau = if (recovering) 0.14f else if (speedingUp) 0.18f else 0.3f
                val rate = abs(diff) / tau + 70f
                velocity += sign(diff) * min(abs(diff), rate * dt)
            } else {
                velocity = target
            }
            if (velocity == target) recovering = false
        } else {
            recovering = false
        }
        if (velocity != 0f) rotateBy(velocity * dt)
    }

    fun beginScratch() {
        scratching = true
        velocity = 0f
    }

    fun scratchBy(degrees: Float) = rotateBy(degrees)

    fun endScratch(releaseVelocity: Float) {
        velocity = releaseVelocity.coerceIn(-1440f, 1440f)
        recovering = true
        scratching = false
    }

    private fun rotateBy(degrees: Float) {
        var a = (angle + degrees) % 360f
        if (a < 0f) a += 360f
        angle = a
        if (publish) Turntable.angle = a
    }
}

/**
 *  Drives [engine] on the display's frame clock while it has somewhere to go, and sleeps when
 *  the platter is still, so a paused record costs no frames at all.
 */
@Composable
fun SpinDriver(engine: SpinEngine, targetSpeed: Float, inertia: Boolean, frozen: Boolean = false) {
    val target by rememberUpdatedState(targetSpeed)
    //Frozen (hidden behind Settings): no frames at all; the platter carries on where it stopped
    val hold by rememberUpdatedState(frozen)
    val withInertia by rememberUpdatedState(inertia)
    LaunchedEffect(engine) {
        //A scratch cut short (the deck left the screen mid-drag) would otherwise hold the record forever
        if (engine.scratching) engine.endScratch(0f)
        //The display's frame interval, learnt from the frames themselves
        var frame = 1f / 60f
        while (true) {
            if (hold || (engine.atRest && target == 0f)) {
                snapshotFlow { !hold && (!engine.atRest || target != 0f) }.first { it }
            }
            var last = 0L
            while (!hold && !(engine.atRest && target == 0f)) {
                withFrameNanos { now ->
                    //The first frame after waking has no interval. A gap of more than two frames (back
                    //from the background, a long stall) moves on by one frame, so nothing jumps.
                    val gap = if (last == 0L) 0f else (now - last) / 1e9f
                    last = now
                    val dt = if (gap > 2f * frame) frame else gap
                    if (gap > 0f) frame += (min(gap, 0.05f) - frame) * 0.1f
                    engine.step(dt, target, withInertia)
                }
            }
        }
    }
}

/** Degrees per second for a record speed in rpm */
fun rpmToDegrees(rpm: Float) = rpm * 6f
