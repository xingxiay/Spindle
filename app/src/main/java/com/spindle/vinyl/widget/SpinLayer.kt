package com.spindle.vinyl.widget

import android.view.View
import android.widget.RemoteViews
import com.spindle.vinyl.R
import com.spindle.vinyl.core.Rpm
import kotlin.math.roundToInt

/**
 *  The zero-wakeup spin used by both surfaces.
 *
 *  RemoteViews can't run app-driven animation, but an indeterminate ProgressBar may live in them and
 *  the *host* (launcher / System UI) animates its indeterminateDrawable on its own render thread,
 *  only while it is on screen. Our indeterminate drawables are `<rotate>` drawables turning a static
 *  layer of asymmetric vinyl details (widget_spin_face.xml) through 360 degrees per period, with a
 *  linear interpolator; the period is the layout's android:indeterminateDuration = one revolution
 *  (33 1/3 rpm = 1800 ms, 45 = 1333 ms, 78 = 769 ms). Since that duration can't be changed at runtime
 *  every layout carries one layer per speed and we show the one matching the setting.
 *
 *  The album art is dynamic and so can't be inside the packaged drawable: it stays in the static
 *  disc bitmap underneath. See widget_spin_face.xml for what the layer carries.
 */
internal object SpinLayer {
    /** Shows the spinning layer for [rpm] when [spinning], hides the rest. */
    fun apply(views: RemoteViews, spinning: Boolean, rpm: Rpm) {
        val shown = when (rpm) {
            Rpm.R33 -> R.id.widget_spin_33
            Rpm.R45 -> R.id.widget_spin_45
            Rpm.R78 -> R.id.widget_spin_78
        }
        for (id in intArrayOf(R.id.widget_spin_33, R.id.widget_spin_45, R.id.widget_spin_78)) {
            views.setViewVisibility(id, if (spinning && id == shown) View.VISIBLE else View.GONE)
        }
    }

    /**
     *  The tonearm of a deck layout: on the record while playing, its stylus [progress] (0..1) of the way
     *  from the lead-in to the run-out; otherwise lifted onto its rest.
     */
    fun arm(views: RemoteViews, onRecord: Boolean, progress: Float) {
        views.setImageViewResource(R.id.widget_arm, if (onRecord) R.drawable.widget_arm_playing else R.drawable.widget_arm_up)
        views.setInt(R.id.widget_arm, "setImageLevel", (progress.coerceIn(0f, 1f) * 10_000).roundToInt())
    }
}
