package com.spindle.vinyl.notify

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ControlReceiver
import com.spindle.vinyl.widget.SpinLayer
import com.spindle.vinyl.widget.SurfaceColors
import com.spindle.vinyl.widget.SurfaceLook
import com.spindle.vinyl.widget.SurfaceState
import com.spindle.vinyl.widget.SurfaceState.Mode
import com.spindle.vinyl.widget.VinylArt
import kotlin.math.min
import kotlin.math.roundToInt

/**
 *  Builds the custom RemoteViews of the pinned card. They have no background of their own and use
 *  the platform notification TextAppearances and day/night icon colours, so the shade's surface and
 *  contrast rules apply on light and dark shades alike.
 */
internal class NotificationViews(
    private val context: Context,
    private val surface: SurfaceState,
    private val art: Bitmap?,
    private val look: SurfaceLook,
) {
    private val accent = SurfaceColors.notificationAccent(surface.palette)
    private val now = SystemClock.elapsedRealtime()
    private val spinning = look.spin && surface.hasTrack && surface.isPlaying

    val title: String = when (surface.mode) {
        Mode.Track -> surface.title
        Mode.Idle -> context.getString(R.string.notif_idle_title)
        Mode.NoAccess -> context.getString(R.string.notif_access_title)
    }

    val text: String = when (surface.mode) {
        Mode.Track -> surface.artist.ifBlank { surface.appLabel }
        Mode.Idle -> context.getString(R.string.notif_idle_text)
        Mode.NoAccess -> context.getString(R.string.notif_access_text)
    }

    val color: Int get() = accent

    fun collapsed(): RemoteViews = RemoteViews(context.packageName, R.layout.notif_collapsed).apply {
        val size = px(44, MAX_SMALL_PX)
        setImageViewBitmap(R.id.notif_disc, VinylArt.disc(art, surface.artKey, surface.palette, look.discStyle, size, surface.angle))
        SpinLayer.apply(this, spinning, look.rpm)
        // Two lines fit the fixed 48dp row up to font scale 1.3; above that they share one line
        val oneLine = context.resources.configuration.fontScale > TWO_LINES_MAX_FONT_SCALE
        setTextViewText(R.id.notif_title, if (oneLine && text.isNotEmpty()) "$title · $text" else title)
        setTextViewText(R.id.notif_text, text)
        setViewVisibility(R.id.notif_text, if (oneLine) View.GONE else View.VISIBLE)
        playButton(this)
        sideButton(this, R.id.notif_next, ControlReceiver.ACTION_NEXT, R.string.widget_action_next, surface.capabilities.canSkipNext)
    }

    fun expanded(): RemoteViews = RemoteViews(context.packageName, R.layout.notif_expanded).apply {
        // Smaller before Android 12, where the decorated header leaves the custom view less room
        val size = min(context.resources.getDimensionPixelSize(R.dimen.notif_deck_size), MAX_DECK_PX)
        setImageViewBitmap(R.id.notif_disc, VinylArt.deck(art, surface.artKey, surface.palette, look.discStyle, size, surface.angle))
        SpinLayer.apply(this, spinning, look.rpm)
        SpinLayer.arm(this, onRecord = surface.hasTrack && surface.isPlaying, progress = surface.progressAt(now))

        val source = when {
            !surface.hasTrack -> ""
            surface.buffering -> context.getString(R.string.notif_buffering)
            else -> surface.appLabel
        }
        setTextViewText(R.id.notif_source, source)
        setViewVisibility(R.id.notif_source, if (source.isEmpty()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.notif_title, title)
        setTextViewText(R.id.notif_text, text)

        progress(this)

        playButton(this)
        sideButton(this, R.id.notif_prev, ControlReceiver.ACTION_PREVIOUS, R.string.widget_action_previous, surface.capabilities.canSkipPrevious)
        sideButton(this, R.id.notif_next, ControlReceiver.ACTION_NEXT, R.string.widget_action_next, surface.capabilities.canSkipNext)
        setViewVisibility(R.id.notif_controls, if (surface.mode == Mode.NoAccess) View.GONE else View.VISIBLE)
    }

    /**
     *  Progress bar at the current position. The elapsed time is a Chronometer the shade ticks when
     *  [SurfaceState.clockLive], else static text (it only ticks at 1x and can't wait for buffering).
     */
    private fun progress(views: RemoteViews) = with(views) {
        val show = surface.hasTrack && surface.durationMs > 0
        setViewVisibility(R.id.notif_progress_group, if (show) View.VISIBLE else View.GONE)
        if (!show) return@with
        val position = surface.positionAt(now)
        setProgressBar(R.id.notif_progress, PROGRESS_MAX, (surface.progressAt(now) * PROGRESS_MAX).roundToInt(), false)
        val live = surface.clockLive
        setViewVisibility(R.id.notif_elapsed_live, if (live) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.notif_elapsed, if (live) View.GONE else View.VISIBLE)
        // A stopped Chronometer would recompute its text from its base whenever the shade re-inflates
        // the card, so the paused time is a plain TextView instead.
        if (live) setChronometer(R.id.notif_elapsed_live, now - position, null, true)
        setTextViewText(R.id.notif_elapsed, if (surface.positionKnown) DateUtils.formatElapsedTime(position / 1000) else "")
        setTextViewText(R.id.notif_duration, DateUtils.formatElapsedTime(surface.durationMs / 1000))
    }

    /** The accent play/pause disc. Idle it sends "play", which resumes the last player via media keys. */
    private fun playButton(views: RemoteViews) = with(views) {
        if (surface.mode == Mode.NoAccess) {
            setViewVisibility(R.id.notif_play, View.GONE)
            return@with
        }
        val playing = surface.hasTrack && surface.isPlaying
        val enabled = !surface.hasTrack || surface.capabilities.canPlayPause
        val action = if (surface.hasTrack) ControlReceiver.ACTION_PLAY_PAUSE else ControlReceiver.ACTION_PLAY
        setViewVisibility(R.id.notif_play, View.VISIBLE)
        setOnClickPendingIntent(R.id.notif_play, ControlReceiver.pendingIntent(context, action))
        setBoolean(R.id.notif_play, "setEnabled", enabled)
        setContentDescription(
            R.id.notif_play, context.getString(if (playing) R.string.widget_action_pause else R.string.widget_action_play)
        )
        setImageViewResource(R.id.notif_play_icon, if (playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
        setInt(R.id.notif_play_bg, "setColorFilter", accent)
        setInt(R.id.notif_play_bg, "setImageAlpha", if (enabled) 255 else DISABLED_ALPHA)
        setInt(R.id.notif_play_icon, "setColorFilter", SurfaceColors.onColor(accent))
    }

    private fun sideButton(views: RemoteViews, id: Int, action: String, label: Int, enabled: Boolean) = with(views) {
        if (!surface.hasTrack) {
            setViewVisibility(id, View.GONE)
            return@with
        }
        setViewVisibility(id, View.VISIBLE)
        setOnClickPendingIntent(id, ControlReceiver.pendingIntent(context, action))
        setBoolean(id, "setEnabled", enabled)
        setInt(id, "setImageAlpha", if (enabled) 255 else DISABLED_ALPHA)
        setContentDescription(id, context.getString(label))
    }

    private fun px(dp: Int, max: Int) = min((dp * context.resources.displayMetrics.density).roundToInt(), max)

    private companion object {
        const val PROGRESS_MAX = 1000
        const val DISABLED_ALPHA = 97
        const val TWO_LINES_MAX_FONT_SCALE = 1.3f

        /**
         *  Bitmap caps keep the whole card well under 1 MB of bitmaps
         *  (330² + 150² px ARGB ≈ 0.53 MB) - the collapsed and expanded views are parcelled separately.
         */
        const val MAX_SMALL_PX = 150
        const val MAX_DECK_PX = 330
    }
}
