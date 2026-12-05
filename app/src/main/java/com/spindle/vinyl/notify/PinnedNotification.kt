package com.spindle.vinyl.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.spindle.vinyl.R
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.Settings
import com.spindle.vinyl.core.SettingsRepository
import com.spindle.vinyl.core.Turntable
import com.spindle.vinyl.ui.MainActivity
import com.spindle.vinyl.widget.SurfaceLook
import com.spindle.vinyl.widget.SurfaceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 *  The pinned "now playing" card: a vinyl record with the album art as its label, spinning while the
 *  music plays (see SpinLayer), in its own silent, low-importance channel.
 *
 *  Deliberately not MediaStyle: the user's player already owns the system media controls for its
 *  session, and a second MediaStyle card would duplicate them (and the system would theme it as
 *  media, not as our record). A DecoratedCustomViewStyle card keeps the system header, expand
 *  affordance and colours while showing our own collapsed and expanded views.
 *
 *  Updates are coalesced (at least [MIN_GAP_MS] apart, newest state wins) and the card is only
 *  re-posted when something visible changes - track, art, play state, capabilities, look - or the
 *  position jumps (a seek), plus every [PROGRESS_REFRESH_MS] for the progress bar while playing on
 *  an interactive screen; between those the Chronometer and the spinning layer run by themselves in
 *  System UI. Player updates that change nothing visible cost no binder calls: whether the card is
 *  still showing is only checked when [refresh] asked for it.
 *
 *  The card is pinned: swiped away, it comes back (see [onDismissed]) - unless the user swipes it
 *  away twice within [DISMISS_WINDOW_MS], which keeps it away until the track changes, playback
 *  starts again or the app is opened.
 */
object PinnedNotification {
    const val CHANNEL_ID = "now_playing"
    private const val TAG = "PinnedNotification"
    private const val NOTIFICATION_ID = 0x5D1
    private const val SETTLE_MS = 120L
    private const val MIN_GAP_MS = 400L

    /** While playing with the screen on, the progress bar is refreshed this often (the clock ticks by itself). */
    private const val PROGRESS_REFRESH_MS = 30_000L

    /** How long a fresh process waits for the media layer before replacing a card left by the previous one. */
    private const val STALE_GRACE_MS = 5_000L

    /** Two swipes this close together mean "go away". */
    private const val DISMISS_WINDOW_MS = 10_000L

    /** A swiped card comes back after this long at the earliest. */
    private const val DISMISS_REPOST_DELAY_MS = 1_500L

    private val pokes = MutableStateFlow(0)
    private var startedAt = 0L
    private val main = Handler(Looper.getMainLooper())
    private val repostAfterDismiss = Runnable(::refresh)

    /** What is on screen; touched only by the single collector, one render at a time. */
    @Volatile
    private var posted: Posted? = null

    /** The card was cancelled (pinning off) and nothing was posted since. */
    private var cleared = false

    /** The poke the last render saw; a new one is a request to check that the card is still there. */
    private var renderedPoke = -1

    /** The card couldn't be posted (notifications blocked, or posting failed) for this key; retried on a poke or a visible change. */
    private var blockedKey: Pair<SurfaceState, SurfaceLook>? = null

    /** elapsedRealtime of the last swipe; main thread. */
    private var dismissedAt = 0L

    /** Set while the user's double swipe holds; main thread. */
    private var dismissal: Dismissal? = null

    private class Posted(val key: Pair<SurfaceState, SurfaceLook>, val surface: SurfaceState, val at: Long)

    /** What was playing when the user swiped the card away twice; [playing] drops to false on a pause. */
    private class Dismissal(val trackKey: String?, var playing: Boolean)

    private data class Input(val player: PlayerState, val settings: Settings, val poke: Int, val listenerLost: Boolean)

    fun start(app: Application, scope: CoroutineScope) {
        startedAt = SystemClock.elapsedRealtime()
        // Returning to the app is when notification permission / channel settings may have changed;
        // it also brings back a card the user swiped away twice
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                dismissal = null
                refresh()
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        val inputs = combine(PlayerHub.state, SettingsRepository.get(app).settings, pokes, SurfaceState.listenerLost(), ::Input)
            .stateIn(scope, SharingStarted.Eagerly, null)
        scope.launch {
            var lastPost = 0L
            // Collecting a StateFlow is conflated: after the waits we render the newest value only
            inputs.filterNotNull().collect {
                delay(SETTLE_MS)
                val wait = MIN_GAP_MS - (SystemClock.elapsedRealtime() - lastPost)
                if (wait > 0) delay(wait)
                val input = inputs.value ?: return@collect
                if (keptAway(input.player)) return@collect
                if (withContext(Dispatchers.Default) { render(app, input) }) lastPost = SystemClock.elapsedRealtime()
            }
        }
        scope.launch {
            delay(STALE_GRACE_MS)
            refresh()
        }
        // Progress bar ticker: only while the card shows a playing track and someone can see it
        val power = app.getSystemService(PowerManager::class.java)
        scope.launch {
            while (true) {
                delay(PROGRESS_REFRESH_MS)
                if (posted?.surface?.isPlaying == true && power.isInteractive) refresh()
            }
        }
    }

    /**
     *  Re-evaluates the card: re-posts it if it is missing (swiped away once, or notifications were
     *  just allowed) and pinning is on. Safe to call from anywhere, e.g. after the permission is granted.
     */
    fun refresh() {
        pokes.update { it + 1 }
    }

    /**
     *  The user swiped the card away (main thread). It comes back after [DISMISS_REPOST_DELAY_MS];
     *  a second swipe within [DISMISS_WINDOW_MS] keeps it away, see [keptAway].
     */
    internal fun onDismissed() {
        val now = SystemClock.elapsedRealtime()
        val again = dismissedAt != 0L && now - dismissedAt <= DISMISS_WINDOW_MS
        dismissedAt = now
        main.removeCallbacks(repostAfterDismiss)
        if (again) {
            val np = PlayerHub.state.value.nowPlaying
            dismissal = Dismissal(np?.track?.key, np?.playback?.isPlaying == true)
        } else {
            main.postDelayed(repostAfterDismiss, DISMISS_REPOST_DELAY_MS)
        }
    }

    /**
     *  True while the user's double swipe holds (main thread). It ends when the track changes or
     *  playback goes from paused to playing; opening the app ends it too.
     */
    private fun keptAway(player: PlayerState): Boolean {
        val d = dismissal ?: return false
        val np = player.nowPlaying
        val playing = np?.playback?.isPlaying == true
        if (np?.track?.key != d.trackKey || (playing && !d.playing)) {
            dismissal = null
            return false
        }
        if (!playing) d.playing = false
        return true
    }

    /** Posts, updates or cancels the card for [input]; true if something was posted. */
    private fun render(context: Context, input: Input): Boolean {
        val nm = NotificationManagerCompat.from(context)
        if (!input.settings.pinNotification) {
            if (posted != null || !cleared) nm.cancel(NOTIFICATION_ID)
            posted = null
            cleared = true
            return false
        }

        val now = SystemClock.elapsedRealtime()
        val poked = input.poke != renderedPoke
        renderedPoke = input.poke
        val shown = posted
        val surface = SurfaceState.from(input.player, ListenerAccess.isGranted(context)) ?: run {
            // Not known: the listener hasn't connected (yet). Keep what this process posted - frozen
            // once the listener has been gone a while, as nobody can vouch for "playing" any more.
            // Replace a card left over by a previous process only after a grace period - it may
            // claim to be playing - and show the idle card right away if there is none.
            shown?.surface?.let { if (input.listenerLost) it.frozen(now) else it } ?: run {
                if (now - startedAt < STALE_GRACE_MS && isShowing(context)) return false
                SurfaceState(SurfaceState.Mode.Idle, angle = Turntable.angle)
            }
        }
        val look = SurfaceLook.of(input.settings)
        val key = surface.visibleKey() to look
        if (shown != null) {
            val progressStale = surface.isPlaying && now - shown.at >= PROGRESS_REFRESH_MS - MIN_GAP_MS
            val unchanged = shown.key == key && !progressStale && !surface.jumpedFrom(shown.surface, now)
            // Unchanged and nobody asked: done, without a binder call. Asked: re-post only if it is gone.
            if (unchanged && (!poked || isShowing(context))) return false
        } else if (key == blockedKey && !poked) {
            return false
        }
        if (!canPost(context, nm)) {
            posted = null
            blockedKey = key
            return false
        }
        blockedKey = null

        return try {
            try {
                post(context, nm, surface, input.player.nowPlaying?.art, look)
            } catch (_: OutOfMemoryError) {
                post(context, nm, surface, null, look) // the plain label needs no scaled copy of the art
            }
            posted = Posted(key, surface, now)
            cleared = false
            true
        } catch (e: Exception) {
            // SecurityException if the permission was revoked in between; anything RemoteViews related
            postFailed(key, e)
        } catch (e: OutOfMemoryError) {
            postFailed(key, e)
        }
    }

    private fun postFailed(key: Pair<SurfaceState, SurfaceLook>, e: Throwable): Boolean {
        Log.w(TAG, "Could not post the pinned card", e)
        posted = null
        blockedKey = key
        return false
    }

    @SuppressLint("MissingPermission") // checked in canPost()
    private fun post(context: Context, nm: NotificationManagerCompat, surface: SurfaceState, art: android.graphics.Bitmap?, look: SurfaceLook) {
        ensureChannel(context, nm)
        val views = NotificationViews(context, surface, art, look)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.notif_ic_vinyl)
            // Plain title/text too: used by accessibility and by surfaces that don't show custom views
            .setContentTitle(views.title)
            .setContentText(views.text)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views.collapsed())
            .setCustomBigContentView(views.expanded())
            .setColor(views.color)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(context))
            .setDeleteIntent(NotificationDismissReceiver.pendingIntent(context))
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    /** Notifications allowed, permission granted (13+), and our channel not blocked by the user. */
    private fun canPost(context: Context, nm: NotificationManagerCompat): Boolean {
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return nm.getNotificationChannelCompat(CHANNEL_ID)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    /** (Re-)creates the channel; repeated before each post so its name follows the current language. */
    private fun ensureChannel(context: Context, nm: NotificationManagerCompat) {
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.notif_channel_name))
                .setDescription(context.getString(R.string.notif_channel_description))
                .setShowBadge(false)
                .setVibrationEnabled(false)
                .setLightsEnabled(false)
                .setSound(null, null)
                .build()
        )
    }

    private fun isShowing(context: Context): Boolean =
        try {
            context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == NOTIFICATION_ID }
        } catch (_: Exception) {
            false
        }

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
}
