package com.spindle.vinyl.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Haptic feedback that respects the user's setting. */
@Stable
class Haptics(private val feedback: HapticFeedback, private val enabled: () -> Boolean) {
    private fun perform(type: HapticFeedbackType) {
        if (enabled()) feedback.performHapticFeedback(type)
    }

    /** Light detent, e.g. while scratching the record */
    fun tick() = perform(HapticFeedbackType.SegmentFrequentTick)
    fun segment() = perform(HapticFeedbackType.SegmentTick)
    fun click() = perform(HapticFeedbackType.VirtualKey)
    fun confirm() = perform(HapticFeedbackType.Confirm)
    fun toggle(on: Boolean) = perform(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    fun threshold() = perform(HapticFeedbackType.GestureThresholdActivate)
    fun longPress() = perform(HapticFeedbackType.LongPress)
}

@Composable
fun rememberHaptics(enabled: Boolean): Haptics {
    val feedback = LocalHapticFeedback.current
    val on by rememberUpdatedState(enabled)
    return remember(feedback) { Haptics(feedback) { on } }
}

/** 3:07, 1:02:03 */
fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
