package com.spindle.vinyl.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.isNightMode
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ControlReceiver
import com.spindle.vinyl.ui.MainActivity
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.glance.color.ColorProvider as DayNightColorProvider

/** What every Spindle widget renders: the persisted surface state and the look from the settings. */
internal data class WidgetModel(val surface: SurfaceState, val look: SurfaceLook)

/**
 *  The whole Glance tree of every Spindle widget: an optional rounded, day/night card behind exactly
 *  ONE AndroidRemoteViews that holds the widget's own XML layout.
 *
 *  Why only one: Glance inserts each AndroidRemoteViews with RemoteViews.addStableView(..., stableId = 0).
 *  With two of them in one tree (the old large layout: the sleeve plus the time row) the host showed
 *  only the second one - the sleeve and everything after the time row (the buttons) vanished, on the
 *  Pixel launcher as on ColorOS. Plain layouts also keep us clear of Glance's generated view stubs and
 *  runtime sizing, which third-party launchers handle with varying success.
 */
@Composable
internal fun WidgetFrame(views: RemoteViews, background: Pair<Int, Int>?) {
    var modifier = GlanceModifier.fillMaxSize()
    if (background != null) {
        val color = DayNightColorProvider(day = Color(background.first), night = Color(background.second))
        modifier = modifier.appWidgetBackground()
        modifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            modifier.background(color).cornerRadius(android.R.dimen.system_app_widget_background_radius)
        } else {
            modifier.background(ImageProvider(R.drawable.widget_bg), colorFilter = ColorFilter.tint(color))
        }
    }
    Box(modifier = modifier) {
        AndroidRemoteViews(views, GlanceModifier.fillMaxSize())
    }
}

/** Binds the parts the widget layouts share (ids from widget_part_*.xml) for one [WidgetModel]. */
internal class WidgetBinder(private val context: Context, val m: WidgetModel) {
    val s: SurfaceState = m.surface
    val scheme: SurfaceColors.Scheme by lazy { SurfaceColors.widgetScheme(s.palette, m.look.themeMode) }

    /** The record turns: the "spin on surfaces" setting is on and a track is playing. */
    val spinning: Boolean get() = m.look.spin && s.hasTrack && s.isPlaying
    val playing: Boolean get() = s.hasTrack && s.isPlaying

    fun px(dp: Float, max: Int): Int = min((dp * context.resources.displayMetrics.density).roundToInt(), max)

    fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_OPEN_APP,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun control(action: String): PendingIntent = ControlReceiver.pendingIntent(context, action)

    /** Play/pause action and whether it can be pressed; null when there is nothing to control (no access). */
    fun playAction(): Pair<String, Boolean>? = when (s.mode) {
        SurfaceState.Mode.Track -> ControlReceiver.ACTION_PLAY_PAUSE to s.capabilities.canPlayPause
        // Idle it sends "play", which resumes the last player via media keys
        SurfaceState.Mode.Idle -> ControlReceiver.ACTION_PLAY to true
        SurfaceState.Mode.NoAccess -> null
    }

    data class TrackText(val eyebrow: String, val title: String, val subtitle: String)

    fun text(): TrackText = when (s.mode) {
        SurfaceState.Mode.Track -> TrackText(
            if (s.buffering) context.getString(R.string.widget_buffering) else s.appLabel, s.title, s.artist,
        )
        SurfaceState.Mode.Idle -> TrackText("", context.getString(R.string.widget_idle_title), context.getString(R.string.widget_idle_text))
        SurfaceState.Mode.NoAccess -> TrackText("", context.getString(R.string.widget_access_title), context.getString(R.string.widget_access_text))
    }

    /** Text colour that follows the launcher's day / night (Android 12+), else the current mode. */
    fun textColor(views: RemoteViews, id: Int, color: Pair<Int, Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorInt(id, "setTextColor", color.first, color.second)
        } else {
            views.setTextColor(id, if (context.isNightMode) color.second else color.first)
        }
    }

    /** Image tint that follows day / night like [textColor]. */
    fun tint(views: RemoteViews, id: Int, color: Pair<Int, Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorInt(id, "setColorFilter", color.first, color.second)
        } else {
            views.setInt(id, "setColorFilter", if (context.isNightMode) color.second else color.first)
        }
    }

    fun setText(views: RemoteViews, id: Int, text: CharSequence) {
        views.setTextViewText(id, text)
        views.setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE)
    }

    /** widget_part_text.xml (or the same ids): eyebrow in the accent, title, artist. */
    fun bindText(views: RemoteViews, eyebrow: Boolean = true) {
        val t = text()
        if (eyebrow) {
            setText(views, R.id.widget_eyebrow, t.eyebrow)
            textColor(views, R.id.widget_eyebrow, scheme.accent)
        }
        setText(views, R.id.widget_title, t.title)
        setText(views, R.id.widget_subtitle, t.subtitle)
        textColor(views, R.id.widget_title, scheme.content)
        textColor(views, R.id.widget_subtitle, scheme.contentVariant)
    }

    /** widget_part_play.xml: the accent disc with the play / pause glyph. */
    fun bindPlay(views: RemoteViews) {
        val action = playAction()
        if (action == null) {
            views.setViewVisibility(R.id.widget_play, View.GONE)
            return
        }
        val (intent, enabled) = action
        views.setViewVisibility(R.id.widget_play, View.VISIBLE)
        views.setImageViewResource(R.id.widget_play_icon, if (playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
        tint(views, R.id.widget_play_bg, if (enabled) scheme.accent else scheme.disabled)
        tint(views, R.id.widget_play_icon, scheme.onAccent)
        playClick(views, R.id.widget_play, intent, enabled)
    }

    fun playClick(views: RemoteViews, id: Int, action: String, enabled: Boolean) {
        views.setContentDescription(id, context.getString(if (playing) R.string.widget_action_pause else R.string.widget_action_play))
        views.setBoolean(id, "setEnabled", enabled)
        if (enabled) views.setOnClickPendingIntent(id, control(action))
    }

    /** Previous / next of widget_part_controls.xml (or the same ids); hidden without a track. */
    fun bindSides(views: RemoteViews, tinted: Boolean = true) {
        side(views, R.id.widget_prev, ControlReceiver.ACTION_PREVIOUS, R.string.widget_action_previous, s.capabilities.canSkipPrevious, tinted)
        side(views, R.id.widget_next, ControlReceiver.ACTION_NEXT, R.string.widget_action_next, s.capabilities.canSkipNext, tinted)
    }

    private fun side(views: RemoteViews, id: Int, action: String, label: Int, enabled: Boolean, tinted: Boolean) {
        if (!s.hasTrack) {
            views.setViewVisibility(id, View.GONE)
            return
        }
        views.setViewVisibility(id, View.VISIBLE)
        views.setContentDescription(id, context.getString(label))
        views.setBoolean(id, "setEnabled", enabled)
        if (tinted) tint(views, id, if (enabled) scheme.content else scheme.disabled)
        else views.setInt(id, "setImageAlpha", if (enabled) 255 else DISABLED_ALPHA)
        if (enabled) views.setOnClickPendingIntent(id, control(action))
    }

    /** widget_time.xml: elapsed / total; the Chronometer ticks in the launcher when [SurfaceState.clockLive]. */
    fun bindTime(views: RemoteViews) {
        val show = s.hasTrack && s.durationMs > 0
        views.setViewVisibility(R.id.widget_time, if (show) View.VISIBLE else View.GONE)
        if (!show) return
        val now = SystemClock.elapsedRealtime()
        // Some players keep counting past the end (or report a stale position): never show more than the length
        val position = s.positionAt(now).coerceIn(0L, s.durationMs)
        val live = s.clockLive && position < s.durationMs
        views.setViewVisibility(R.id.widget_time_live, if (live) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_time_static, if (live) View.GONE else View.VISIBLE)
        // A stopped Chronometer recomputes its text from its base when re-inflated, so paused is plain text
        if (live) views.setChronometer(R.id.widget_time_live, now - position, null, true)
        views.setTextViewText(R.id.widget_time_static, if (s.positionKnown) DateUtils.formatElapsedTime(position / 1000) else "")
        views.setTextViewText(R.id.widget_time_total, DateUtils.formatElapsedTime(s.durationMs / 1000))
        for (id in intArrayOf(R.id.widget_time_live, R.id.widget_time_static, R.id.widget_time_total)) {
            textColor(views, id, scheme.contentVariant)
        }
    }

    companion object {
        private const val REQUEST_OPEN_APP = 0x5917
        const val DISABLED_ALPHA = 97

        /** Draws with [art], or with the plain label when there isn't memory for a scaled copy of it. */
        inline fun <T> withArtOrPlain(art: Bitmap?, draw: (Bitmap?) -> T): T =
            try {
                draw(art)
            } catch (_: OutOfMemoryError) {
                draw(null)
            }
    }
}
