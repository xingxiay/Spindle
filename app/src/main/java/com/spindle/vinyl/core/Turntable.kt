package com.spindle.vinyl.core

/**
 *  The record's current rotation, shared so the notification and widget can draw the disc at
 *  the same angle the app last showed (they are static between updates).
 *  The app UI writes it as it animates; the surfaces only read it.
 */
object Turntable {
    /** Degrees, 0 until 360 */
    @Volatile
    var angle: Float = 0f
}
